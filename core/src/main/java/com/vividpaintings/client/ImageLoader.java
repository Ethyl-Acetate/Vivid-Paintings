// `ImageLoader.java`: Reads an image from the disk or the internet and prepares it for the upload
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.ImageFiles;
import com.vividpaintings.data.Names;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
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

public final class ImageLoader {
    // The longest time without any data, in milliseconds
    private static final int TIMEOUT = 15000;

    // The longest time for a whole download in seconds, a server could send single bytes forever
    private static final int TOTAL_TIMEOUT = 60;

    private static final int MEGABYTE = 1024 * 1024;

    /**
     * An image that is ready to be uploaded, it is already in the disk cache and can be shown
     */
    public record Prepared(Artwork artwork, String name, byte[] file, byte[] preview) {
        int total() {
            return file.length + preview.length;
        }
    }

    /**
     * A problem that is shown to the player
     */
    static final class UserException extends Exception {
        final transient Text text;

        private UserException(String key, Object... arguments) {
            super(key);
            this.text = Text.error(key, arguments);
        }
    }

    private ImageLoader() {
    }

    /**
     * Load an image, this takes a while and must not be called on the main thread
     * @param source A file path or a URL
     * @param limits What the server accepts
     * @param files  The disk cache
     * @throws UserException if it did not work and the player can do something about it
     */
    static Prepared load(String source, ImageLimits limits, ImageFiles files) throws IOException, UserException {
        try {
            return prepare(read(source, limits.maxFileSize()), nameOf(source), limits, files);
        } catch (ImageLimits.NotEnoughMemoryException | OutOfMemoryError e) {
            VividPaintings.LOGGER.error("Not enough memory to load {}", describe(source));
            throw new UserException("memory");
        }
    }

    /**
     * Describe the source of an image for the log
     * <br>The path of a URL can contain passwords or other secrets, so only the name of the server is written
     */
    static String describe(String source) {
        if (!isUrl(source)) return source;
        try {
            return "an image from " + URI.create(source).getHost();
        } catch (IllegalArgumentException e) {
            return "an image from an invalid URL";
        }
    }

    static boolean isUrl(String source) {
        String lower = source.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static Prepared prepare(byte[] data, String name, ImageLimits limits, ImageFiles files) throws IOException, UserException {
        // 1. Remove everything that is not needed to show the image, such as private data
        ImageFile file = null;
        PixelBuffer pixels = null;
        try {
            if (ImageFile.canStore(data)) {
                file = ImageFile.clean(data);
                limits.check(file.info().width(), file.info().height());
                // The server would reject a file that is much bigger than its pixels
                if (file.data().length > file.info().maxFileSize()) {
                    pixels = ImageCodec.decode(file);
                    file = null;
                }
            } else {
                // Convert everything else that Java can read, such as BMP
                pixels = ImageCodec.decodeOther(data, limits);
                if (pixels == null) throw new UserException("unknown_format");
            }
        } catch (ImageLimits.TooLargeException e) {
            throw new UserException("too_large", limits.maxSide(), limits.maxPixels() / 1_000_000);
        }
        if (file == null) {
            // PNG is lossless, so nothing gets worse
            file = ImageFile.clean(ImageCodec.encodePng(pixels));
        }
        if (file.data().length > limits.maxFileSize()) throw tooLarge(limits.maxFileSize());
        if (pixels == null) {
            pixels = ImageCodec.decode(file);
        }

        // 2. Create the preview
        int width = pixels.width();
        int height = pixels.height();
        boolean alpha = file.info().alpha() && pixels.hasAlpha();
        PixelBuffer small = pixels;
        for (int level = Pyramid.previewLevel(width, height); level > 0; level--) {
            small = small.half();
        }
        byte[] preview = small == pixels ? new byte[0] : ImageCodec.encodePng(small);

        // 3. Cut it into tiles, so it can be shown without downloading our own upload again
        Artwork artwork = new Artwork(Hash.of(file.data()), preview.length == 0 ? "" : Hash.of(preview), width, height, alpha);
        files.save(artwork, true, pixels);
        if (artwork.hasPreview()) {
            files.save(artwork, false, small);
        }
        return new Prepared(artwork, name, file.data(), preview);
    }

    private static UserException tooLarge(int maxFileSize) {
        return new UserException("file_too_large", maxFileSize / MEGABYTE);
    }

    /**
     * Helper to read a file or a URL
     */
    private static byte[] read(String source, int maxSize) throws IOException, UserException {
        if (isUrl(source)) {
            byte[] data = download(source, maxSize);
            if (data.length > maxSize) throw tooLarge(maxSize);
            return data;
        }

        Path path;
        try {
            // Paths copied from the Windows Explorer have quotation marks
            path = Path.of(source.replace("\"", ""));
        } catch (InvalidPathException e) {
            throw new UserException("not_found");
        }
        if (!Files.isRegularFile(path)) throw new UserException("not_found");
        // Removing private data can still make the file smaller, but not by that much
        if (Files.size(path) > maxSize * 2L) throw tooLarge(maxSize);
        return Files.readAllBytes(path);
    }

    /**
     * Helper to download a file
     * @return the content, a bit more than `maxSize` if it is too large
     */
    private static byte[] download(String url, int maxSize) throws IOException, UserException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TOTAL_TIMEOUT);
        FutureTask<byte[]> task = new FutureTask<>(() -> {
            URLConnection connection = URI.create(url).toURL().openConnection();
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
            VividPaintings.LOGGER.error("Could not load {}: {}", describe(url), e.getCause().getClass().getSimpleName());
            throw new UserException("download_failed");
        }
    }

    /**
     * Helper to get a name from a path or URL, without folders and extension
     */
    private static String nameOf(String source) {
        String name = source.replace("\"", "");
        if (isUrl(name)) {
            name = name.replaceAll("[?#].*$", "");
        }
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return Names.clean(name, GalleryEntry.MAX_NAME);
    }
}
