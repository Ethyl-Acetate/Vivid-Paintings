// `ImageSource.java`: Where an image for the upload comes from: the disk, the internet or the clipboard
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.painting.GalleryEntry;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Describes an image that was not loaded yet
 * @param name     The name for the gallery, the player can change it
 * @param location A file path or a URL, empty if it comes from the clipboard
 * @param data     The content of the file, null if it still has to be read
 */
public record ImageSource(String name, String location, byte[] data) {
    // The longest time without any data, in milliseconds
    private static final int TIMEOUT = 15000;

    // The longest time for a whole download in seconds, a server could send single bytes forever
    private static final int TOTAL_TIMEOUT = 60;

    /**
     * Create a source from the input of a player
     * @param location A file path or a URL
     */
    public static ImageSource of(String location) {
        // Paths copied from the Windows Explorer have quotation marks
        String cleaned = location.replace("\"", "").trim();
        return new ImageSource(nameOf(cleaned), cleaned, null);
    }

    /**
     * Create a source from a file that is already in memory
     */
    static ImageSource of(String name, byte[] data) {
        return new ImageSource(name, "", data);
    }

    /**
     * Get the same source, but with its content
     */
    ImageSource withData(byte[] value) {
        return new ImageSource(name, location, value);
    }

    /**
     * Check whether the image has to be downloaded
     */
    boolean isUrl() {
        return isUrl(location);
    }

    /**
     * Helper to check whether a text is the address of a website
     */
    private static boolean isUrl(String location) {
        String lower = location.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /**
     * Check whether this really leads to something. Any text can be in the clipboard, not only paths and URLs
     */
    public boolean exists() {
        return data != null || isUrl() || isFile(location);
    }

    /**
     * Helper to check whether a text is the path of a file
     */
    static boolean isFile(String path) {
        try {
            return Files.isRegularFile(Path.of(path));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /**
     * Describe the source for the log
     * <br>The path of a URL can contain passwords or other secrets, so only the name of the server is written
     */
    String description() {
        if (location.isEmpty()) return "an image from the clipboard";
        if (!isUrl()) return location;
        try {
            return "an image from " + URI.create(location).getHost();
        } catch (IllegalArgumentException e) {
            return "an image from an invalid URL";
        }
    }

    /**
     * Get the content of the file, this can take a while
     * @param maxSize The largest file the server accepts
     */
    byte[] read(int maxSize, Compression compression) throws IOException, UserException {
        // Removing private data can still make the file smaller, but not by that much
        long maxOriginal = maxSize * (compression.isOff() ? 2L : 4L);
        if (data != null) {
            if (data.length > maxOriginal) throw ImageLoader.tooLarge(maxSize);
            return data;
        }
        if (isUrl()) {
            byte[] downloaded = download(maxOriginal);
            if (downloaded.length > maxOriginal) throw ImageLoader.tooLarge(maxSize);
            return downloaded;
        }

        if (!isFile(location)) throw new UserException("not_found");
        Path path = Path.of(location);
        if (Files.size(path) > Math.min(maxOriginal, Integer.MAX_VALUE - 8)) throw ImageLoader.tooLarge(maxSize);
        return Files.readAllBytes(path);
    }

    /**
     * Helper to download a file
     * @return the content, a bit more than `maxSize` if it is too large
     */
    private byte[] download(long maxSize) throws IOException, UserException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TOTAL_TIMEOUT);
        FutureTask<byte[]> task = new FutureTask<>(() -> {
            URLConnection connection = URI.create(location).toURL().openConnection();
            connection.setRequestProperty("User-Agent", VividPaintings.MOD_NAME);
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[1 << 16];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > maxSize || System.nanoTime() > end) break;
                }
            }
            return out.toByteArray();
        });

        // Connecting can take forever as well, so do it in a thread that we can give up on
        Thread.ofPlatform().daemon().name("Vivid Paintings download").start(task);
        try {
            byte[] data = task.get(TOTAL_TIMEOUT, TimeUnit.SECONDS);
            if (System.nanoTime() > end) throw new UserException("download_timeout");
            return data;
        } catch (TimeoutException e) {
            throw new UserException("download_timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } catch (ExecutionException e) {
            // The message and the cause often contain the whole URL, so neither must reach the log
            VividPaintings.LOGGER.error("Could not load {}: {}", description(), e.getCause().getClass().getSimpleName());
            throw new UserException("download_failed");
        }
    }

    /**
     * Helper to get a name from a path or URL, without folders and extension
     */
    private static String nameOf(String location) {
        String name = isUrl(location) ? location.replaceAll("[?#].*$", "") : location;
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return Names.clean(name, GalleryEntry.MAX_NAME);
    }
}
