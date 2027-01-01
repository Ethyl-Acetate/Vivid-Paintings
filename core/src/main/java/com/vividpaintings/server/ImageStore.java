// `ImageStore.java`: The image files of a world, each file is named after its hash
package com.vividpaintings.server;

import com.vividpaintings.Artwork;
import com.vividpaintings.VividPaintings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public final class ImageStore implements AutoCloseable {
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
                if (!Files.isDirectory(temporary)) return;

                List<Path> leftovers;
                try (Stream<Path> files = Files.list(temporary)) {
                    leftovers = files.toList();
                }
                for (Path file : leftovers) {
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
     * Get the path of an image
     * @param full Whether to get the original instead of the preview
     */
    public Path path(String hash, boolean full) {
        // A hash comes from players, so never build a path from something else
        if (!Artwork.isHash(hash)) throw new IllegalArgumentException("Not a hash");

        // Spread the files over 256 folders
        return directory.resolve(hash.substring(0, 2)).resolve(full ? hash : hash + ".preview");
    }

    public Path createTemporary() throws IOException {
        Files.createDirectories(temporary);
        return Files.createTempFile(temporary, "upload", ".tmp");
    }

    /**
     * Move a finished file to its final place, must be called on the disk thread
     */
    public void commit(Path file, String hash, boolean full) throws IOException {
        Path target = path(hash, full);
        Files.createDirectories(target.getParent());
        Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
    }

    public void delete(String hash) {
        disk.execute(() -> {
            try {
                Files.deleteIfExists(path(hash, true));
                Files.deleteIfExists(path(hash, false));
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Could not delete image {}", hash, e);
            }
        });
    }

    /**
     * Find out how large a file is
     * @return the size in bytes, -1 if it does not exist
     */
    public CompletableFuture<Long> size(String hash, boolean full) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Path path = path(hash, full);
                return Files.exists(path) ? Files.size(path) : -1L;
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not access image {}", hash, e);
                return -1L;
            }
        }, disk);
    }

    /**
     * Read a part of a file
     * @return the data, null if it could not be read
     */
    public CompletableFuture<byte[]> read(String hash, boolean full, long position, int length) {
        return CompletableFuture.supplyAsync(() -> {
            try (FileChannel channel = FileChannel.open(path(hash, full), StandardOpenOption.READ)) {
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

    @Override
    public void close() {
        disk.shutdown();
        try {
            // Give running deletions and writes a moment to finish
            if (!disk.awaitTermination(5, TimeUnit.SECONDS)) {
                VividPaintings.LOGGER.warn("The disk thread did not finish in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
