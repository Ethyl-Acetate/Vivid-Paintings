// `Uploader.java`: Prepares images of the player and sends them to the server
package com.vividpaintings.client;

import com.vividpaintings.Artwork;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.ImageFiles;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFormat;
import com.vividpaintings.image.MetadataStripper;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

public final class Uploader {
    private static final int TIMEOUT = 15000; // In milliseconds

    // The upload in progress
    private static Prepared current;
    private static Listener listener;
    private static int sent;
    private static int confirmed;

    /**
     * An image that is ready to be uploaded, it is already in the disk cache and can be shown
     */
    public record Prepared(Artwork artwork, String name, byte[] file, byte[] preview) {
        int total() {
            return file.length + preview.length;
        }
    }

    /**
     * Gets told how an upload ends
     */
    public interface Listener {
        void uploaded(GalleryEntry entry);

        void failed(ITextComponent reason);
    }

    /**
     * A problem that is shown to the player
     */
    private static final class UserException extends Exception {
        private final transient ITextComponent text;

        private UserException(String key, Object... arguments) {
            super(key);
            this.text = new TranslationTextComponent("vividpaintings.error." + key, arguments);
        }
    }

    private Uploader() {
    }

    /**
     * Load an image in the background and prepare it for the upload
     * @param source      A file path or a URL
     * @param maxSide     The largest side length the server accepts
     * @param maxFileSize The largest file the server accepts
     * @param onSuccess   Called on the main thread with the result
     * @param onError     Called on the main thread with the reason
     */
    public static void prepare(String source, int maxSide, int maxFileSize, Consumer<Prepared> onSuccess, Consumer<ITextComponent> onError) {
        ClientImages images = ClientImages.get();
        images.worker().execute(() -> {
            try {
                Prepared prepared = prepare(source.strip(), maxSide, maxFileSize, images.files());
                Minecraft.getInstance().execute(() -> {
                    images.addLocal(prepared.artwork.hash());
                    onSuccess.accept(prepared);
                });
            } catch (UserException e) {
                Minecraft.getInstance().execute(() -> onError.accept(e.text));
            } catch (IOException | RuntimeException e) {
                VividPaintings.LOGGER.error("Could not load {}", source, e);
                Minecraft.getInstance().execute(() -> onError.accept(new TranslationTextComponent("vividpaintings.error.unreadable")));
            } catch (OutOfMemoryError e) {
                VividPaintings.LOGGER.error("Not enough memory to load {}", source);
                Minecraft.getInstance().execute(() -> onError.accept(new TranslationTextComponent("vividpaintings.error.memory")));
            }
        });
    }

    private static Prepared prepare(String source, int maxSide, int maxFileSize, ImageFiles files) throws IOException, UserException {
        // 1. Read the file
        byte[] file = read(source, maxFileSize);
        ImageFormat format = ImageFormat.detect(file);
        if (format == null) {
            // Convert everything else that Java can read, such as BMP, to a lossless PNG
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(file));
            if (image == null) throw new UserException("unknown_format");
            file = ImageCodec.encodePng(ImageCodec.toPixels(image));
            format = ImageFormat.PNG;
        }

        // 2. Remove private data, the pixels stay untouched
        file = MetadataStripper.strip(file, format);
        if (file.length > maxFileSize) throw new UserException("file_too_large", maxFileSize / 1024 / 1024);

        // 3. Check the size before decoding it
        ImageCodec.Size size = ImageCodec.readSize(file);
        if (size.width() > maxSide || size.height() > maxSide) throw new UserException("too_large", maxSide);
        ImageFiles.checkMemory(size.width(), size.height());

        // 4. Cut it into tiles, so it can be shown without downloading our own upload again
        PixelBuffer pixels = ImageCodec.decode(file);
        Artwork artwork = new Artwork(ClientImages.hash(file), pixels.width(), pixels.height(), pixels.hasAlpha());
        files.save(artwork, true, pixels);

        // 5. Create the preview
        byte[] preview = new byte[0];
        if (artwork.hasPreview()) {
            for (int level = Pyramid.previewLevel(artwork.width(), artwork.height()); level > 0; level--) {
                pixels = pixels.half();
            }
            files.save(artwork, false, pixels);
            preview = ImageCodec.encodePng(pixels);
        }
        return new Prepared(artwork, nameOf(source), file, preview);
    }

    /**
     * Helper to read a file or a URL
     */
    private static byte[] read(String source, int maxSize) throws IOException, UserException {
        String lower = source.toLowerCase(Locale.ROOT);
        byte[] data;
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            URLConnection connection = URI.create(source).toURL().openConnection();
            connection.setRequestProperty("User-Agent", VividPaintings.MOD_NAME);
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            try (InputStream in = connection.getInputStream()) {
                // Read one byte more to notice files that are too large
                data = in.readNBytes(maxSize + 1);
            }
            if (data.length > maxSize) throw new UserException("file_too_large", maxSize / 1024 / 1024);
        } else {
            Path path;
            try {
                // Paths copied from the Windows Explorer have quotation marks
                path = Path.of(source.replace("\"", ""));
            } catch (InvalidPathException e) {
                throw new UserException("not_found");
            }
            if (!Files.isRegularFile(path)) throw new UserException("not_found");
            // Metadata can still make the file smaller, but not by that much
            if (Files.size(path) > maxSize * 2L) throw new UserException("file_too_large", maxSize / 1024 / 1024);
            data = Files.readAllBytes(path);
        }
        return data;
    }

    /**
     * Helper to get a name from a path or URL, without folders and extension
     */
    private static String nameOf(String source) {
        String name = source.replace("\"", "").replaceAll("[?#].*$", "").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.length() > GalleryEntry.MAX_NAME ? name.substring(0, GalleryEntry.MAX_NAME) : name;
    }

    /**
     * Start to send an image to the server
     */
    public static void upload(Prepared prepared, String name, boolean hidden, int width, int height, Listener newListener) {
        current = prepared;
        listener = newListener;
        sent = 0;
        confirmed = 0;
        Platform.get().sendToServer(new Payloads.UploadStart(prepared.artwork, name, hidden, width, height, prepared.file.length, prepared.preview.length));
    }

    /**
     * Get the progress of the upload
     * @return a number from 0 to 1
     */
    public static float progress() {
        return current == null ? 0 : (float) confirmed / current.total();
    }

    /**
     * The server got some data, so send more
     */
    static void onProgress(int received) {
        if (current == null) return;

        confirmed = Math.max(confirmed, received);
        while (sent < current.total() && sent - confirmed < Payloads.WINDOW) {
            // The preview follows directly behind the file
            boolean inFile = sent < current.file.length;
            byte[] source = inFile ? current.file : current.preview;
            int offset = inFile ? sent : sent - current.file.length;
            byte[] data = Arrays.copyOfRange(source, offset, Math.min(offset + Payloads.CHUNK, source.length));
            Platform.get().sendToServer(new Payloads.UploadChunk(data));
            sent += data.length;
        }
    }

    static void onResult(Payloads.UploadResult result) {
        Listener previous = listener;
        reset();
        if (previous == null) return;

        if (result.entry().isPresent()) {
            previous.uploaded(result.entry().get());
        } else {
            previous.failed(new TranslationTextComponent(result.error()));
        }
    }

    /**
     * Forget the current upload, has to be called when leaving a world
     */
    static void reset() {
        current = null;
        listener = null;
    }
}
