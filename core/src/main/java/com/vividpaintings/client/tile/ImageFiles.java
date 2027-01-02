// `ImageFiles.java`: The disk cache of this computer, holds images that are already cut into tiles
package com.vividpaintings.client.tile;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.image.TileFile;
import com.vividpaintings.painting.Artwork;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Every server has its own folder. Otherwise a server could find out what the player saw on another one,
 * by checking which images do not have to be downloaded
 */
public final class ImageFiles {
    private final Path root;
    private final Path directory;

    /**
     * Constructor
     * @param root   The folder for all servers
     * @param server Something that is different for each server
     */
    public ImageFiles(Path root, String server) {
        this.root = root;
        // Addresses can contain characters that are not allowed in file names, half of the hash is enough to be unique
        this.directory = root.resolve(Hash.of(server.getBytes(StandardCharsets.UTF_8)).substring(0, Hash.LENGTH / 2));
    }

    private Path path(String hash) {
        if (!Hash.isValid(hash)) throw new IllegalArgumentException("The text is not a hash.");
        return directory.resolve(hash.substring(0, 2)).resolve(hash);
    }

    /**
     * Open an image from the cache
     * @param full Whether to open the original instead of the preview
     * @return     the file, null if it is not cached
     */
    public TileFile open(Artwork artwork, boolean full) {
        Path path = path(artwork.file(full));
        if (!Files.exists(path)) return null;

        try {
            // Remember when it was used, so the oldest files can be removed first
            Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
            TileFile file = TileFile.open(path);
            // The server could claim a different size for the same image
            if (file.matches(artwork.width(), artwork.height()) && file.firstLevel() == firstLevel(artwork, full)) return file;

            file.close();
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Ignoring a damaged file in the image cache: {}", e.getMessage());
        }
        return null;
    }

    /**
     * Get the finest level of a file, the original only has the levels that the preview does not have
     */
    private static int firstLevel(Artwork artwork, boolean full) {
        return full ? 0 : Pyramid.previewLevel(artwork.width(), artwork.height());
    }

    /**
     * Decode a downloaded file and save it as tiles
     * @throws IOException if the file is damaged, or not the expected image
     */
    public void save(Artwork artwork, boolean full, byte[] data) throws IOException {
        if (!Hash.of(data).equals(artwork.file(full))) throw new IOException("The hash does not match");

        // Check everything before decoding, a tiny file could claim to be gigantic
        ImageFile file = ImageFile.check(data);
        int level = firstLevel(artwork, full);
        if (file.info().width() != Pyramid.sizeAt(artwork.width(), level) || file.info().height() != Pyramid.sizeAt(artwork.height(), level)) {
            throw new IOException("The image does not have the announced size");
        }
        save(artwork, full, ImageCodec.decode(file));
    }

    /**
     * Save decoded pixels as tiles
     */
    public void save(Artwork artwork, boolean full, PixelBuffer pixels) throws IOException {
        int width = artwork.width();
        int height = artwork.height();
        int previewLevel = Pyramid.previewLevel(width, height);
        int last = full && previewLevel > 0 ? previewLevel - 1 : Pyramid.topLevel(width, height);
        TileFile.write(path(artwork.file(full)), pixels, width, height, firstLevel(artwork, full), last);
    }

    public void delete(String hash) {
        try {
            Files.deleteIfExists(path(hash));
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not delete a cached image", e);
        }
    }

    /**
     * Remove the files that were not used for the longest time until the cache of all servers is small enough
     */
    public void trim() {
        trim(Config.client().diskCacheMegabytes * 1024L * 1024L);
    }

    /**
     * Remove the files of all servers
     * @return the number of bytes that are free now
     */
    public long clear() {
        return trim(0);
    }

    /**
     * A helper function to remove the oldest files until the rest is small enough
     * @param limit The maximum size of all files together in bytes
     * @return      the size of everything that was removed
     */
    private long trim(long limit) {
        long removed = 0;
        if (!Files.isDirectory(root)) return removed;

        record Entry(Path path, long size, long used) {
        }

        try {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(root)) {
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
            for (Entry entry : entries) {
                if (total <= limit) break;
                try {
                    Files.deleteIfExists(entry.path);
                    total -= entry.size;
                    removed += entry.size;
                } catch (IOException e) {
                    // Windows does not delete files that are in use, just go on with the next one
                }
            }
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not clean up the image cache", e);
        }
        return removed;
    }
}
