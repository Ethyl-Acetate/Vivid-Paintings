// `ImageStore.java`: The image files of a world, each file is named after its own hash
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.image.Hash;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

public final class ImageStore implements AutoCloseable {
    // Previews were named like this in the first versions of this mod
    private static final String OLD_PREVIEW = ".preview";

    private final Path directory;
    private final Path temporary;

    // All disk access happens here, a single thread also keeps the writes of an upload in order
    private final ExecutorService disk = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("Vivid Paintings disk").factory());

    /**
     * Constructor
     * <br>Also removes uploads that were interrupted when the server stopped
     */
    public ImageStore(Path directory) {
        this.directory = directory;
        this.temporary = directory.resolve("uploading");
        disk.execute(() -> {
            try {
                for (Path file : list(temporary)) {
                    Files.deleteIfExists(file);
                }
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Could not remove interrupted uploads", e);
            }
        });
    }

    public ExecutorService disk() {
        return disk;
    }

    /**
     * Get the path of a file
     */
    public Path path(String hash) {
        // A hash comes from players, so never build a path from something else
        if (!Hash.isValid(hash)) throw new IllegalArgumentException("The text is not a hash.");

        // Spread the files over 256 folders
        return directory.resolve(hash.substring(0, 2)).resolve(hash);
    }

    public Path createTemporary() throws IOException {
        Files.createDirectories(temporary);
        return Files.createTempFile(temporary, "upload", ".tmp");
    }

    /**
     * Move a finished file to its final place, must be called on the disk thread
     */
    public void commit(Path file, String hash) throws IOException {
        Path target = path(hash);
        Files.createDirectories(target.getParent());
        Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Store a file whose content is already in memory, must be called on the disk thread
     */
    void write(byte[] data, String hash) throws IOException {
        Path file = createTemporary();
        Files.write(file, data);
        commit(file, hash);
    }

    public void delete(String hash) {
        disk.execute(() -> {
            try {
                Files.deleteIfExists(path(hash));
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Could not delete image {}", hash, e);
            }
        });
    }

    /**
     * Delete all images that are not needed anymore
     * <br>Normally there are none, but the server could have crashed at a bad moment
     * @param needed The hashes of all files that must be kept
     * @param done   Gets the number of deleted files, called on the disk thread
     */
    public void deleteUnused(Set<String> needed, IntConsumer done) {
        disk.execute(() -> {
            int count = 0;
            try {
                for (Path folder : list(directory)) {
                    if (folder.getFileName().toString().length() != 2) continue;
                    for (Path file : list(folder)) {
                        // Never touch files that are not ours
                        String name = file.getFileName().toString();
                        String hash = name.endsWith(OLD_PREVIEW) ? name.substring(0, name.length() - OLD_PREVIEW.length()) : name;
                        if (Hash.isValid(hash) && !needed.contains(name)) {
                            Files.deleteIfExists(file);
                            count++;
                        }
                    }
                }
                if (count > 0) {
                    VividPaintings.LOGGER.info("Deleted {} images that were not used anymore", count);
                }
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Could not delete unused images", e);
            }
            done.accept(count);
        });
    }

    /**
     * Helper to list the content of a folder, which is empty if the folder does not exist
     */
    private static List<Path> list(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();

        try (Stream<Path> files = Files.list(folder)) {
            return files.toList();
        }
    }

    /**
     * Read a part of a file
     * @return the data, null if it could not be read
     */
    public CompletableFuture<byte[]> read(String hash, long position, int length) {
        return CompletableFuture.supplyAsync(() -> {
            try (FileChannel channel = FileChannel.open(path(hash), StandardOpenOption.READ)) {
                ByteBuffer buffer = ByteBuffer.allocate(length);
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer, position + buffer.position()) < 0) return null;
                }
                return buffer.array();
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not read image {}", hash, e);
                return null;
            }
        }, disk);
    }

    /**
     * Read a whole file
     * @return the data, null if it could not be read
     */
    CompletableFuture<byte[]> read(String hash) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return Files.readAllBytes(path(hash));
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not read image {}", hash, e);
                return null;
            }
        }, disk);
    }

    @Override
    public void close() {
        disk.shutdown();
        try {
            // Give running deletions and writes a moment to finish
            if (!disk.awaitTermination(10, TimeUnit.SECONDS)) {
                VividPaintings.LOGGER.warn("The disk thread did not finish in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
