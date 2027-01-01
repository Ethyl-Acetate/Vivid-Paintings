// `ImageFiles.java`: The disk cache of this computer, holds images that are already cut into tiles
package com.vividpaintings.client.tile;

import com.vividpaintings.Artwork;
import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.image.TileFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public final class ImageFiles {
    // Bytes per pixel while decoding, the decoder and we both need a copy
    private static final int DECODE_BYTES = 8;

    private final Path directory;

    public ImageFiles(Path directory) {
        this.directory = directory;
    }

    private Path path(String hash, boolean full) {
        if (!Artwork.isHash(hash)) throw new IllegalArgumentException("Not a hash");
        return directory.resolve(hash.substring(0, 2)).resolve(hash + (full ? ".full" : ".preview"));
    }

    /**
     * Open an image from the cache
     * @return the file, null if it is not cached
     */
    public TileFile open(Artwork artwork, boolean full) {
        Path path = path(artwork.hash(), full);
        if (!Files.exists(path)) return null;

        try {
            // Remember when it was used, so the oldest files can be removed first
            Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
            return TileFile.open(path);
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Ignoring a damaged file in the image cache: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Decode a downloaded file and save it as tiles
     * @throws IOException if the file is damaged, or not the expected image
     */
    public void save(Artwork artwork, boolean full, byte[] file) throws IOException {
        int width = artwork.width();
        int height = artwork.height();
        int level = full ? 0 : Pyramid.previewLevel(width, height);

        // Check the size before decoding, a tiny file could claim to be gigantic
        ImageCodec.Size size = ImageCodec.readSize(file);
        if (size.width() != Pyramid.sizeAt(width, level) || size.height() != Pyramid.sizeAt(height, level)) {
            throw new IOException("The image does not have the announced size");
        }
        checkMemory(size.width(), size.height());
        save(artwork, full, ImageCodec.decode(file));
    }

    /**
     * Save decoded pixels as tiles
     */
    public void save(Artwork artwork, boolean full, PixelBuffer pixels) throws IOException {
        int width = artwork.width();
        int height = artwork.height();
        int previewLevel = Pyramid.previewLevel(width, height);
        int first = full ? 0 : previewLevel;
        // The original only needs the levels that the preview does not have
        int last = full && previewLevel > 0 ? previewLevel - 1 : Pyramid.topLevel(width, height);
        TileFile.write(path(artwork.hash(), full), pixels, width, height, first, last);
    }

    /**
     * Check whether there is enough memory to decode an image
     * @throws IOException if not, this is much better than crashing the game
     */
    public static void checkMemory(int width, int height) throws IOException {
        Runtime runtime = Runtime.getRuntime();
        long needed = (long) width * height * DECODE_BYTES;
        if (free(runtime) < needed) {
            // Most of the used memory is usually garbage
            System.gc();
        }
        if (free(runtime) < needed) {
            throw new IOException("Not enough memory for an image with " + width + "x" + height + " pixels");
        }
    }

    private static long free(Runtime runtime) {
        return runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
    }

    public void delete(String hash) {
        try {
            Files.deleteIfExists(path(hash, true));
            Files.deleteIfExists(path(hash, false));
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not delete a cached image", e);
        }
    }

    /**
     * Remove the files that were not used for the longest time until the cache is small enough
     */
    public void trim() {
        if (!Files.isDirectory(directory)) return;

        record Entry(Path path, long size, long used) {
        }

        try {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(directory)) {
                files = walk.filter(Files::isRegularFile).toList();
            }

            long total = 0;
            List<Entry> entries = new ArrayList<>();
            for (Path file : files) {
                Entry entry = new Entry(file, Files.size(file), Files.getLastModifiedTime(file).toMillis());
                entries.add(entry);
                total += entry.size;
            }

            entries.sort(Comparator.comparingLong(Entry::used));
            long limit = Config.client().diskCacheMegabytes * 1024L * 1024L;
            for (Entry entry : entries) {
                if (total <= limit) break;
                try {
                    Files.deleteIfExists(entry.path);
                    total -= entry.size;
                } catch (IOException e) {
                    // Windows does not delete files that are in use, just go on with the next one
                    VividPaintings.LOGGER.debug("Skipping {} as it is in use", entry.path);
                }
            }
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not clean up the image cache", e);
        }
    }
}
