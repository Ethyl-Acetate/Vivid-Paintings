// `Uploader.java`: Sends images of the player to the server
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.ImageFiles;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

public final class Uploader {
    // The upload in progress
    private static ImageLoader.Prepared current;
    private static Listener listener;
    private static int id;
    private static int sent;
    private static int confirmed;
    private static boolean cancelled; // Whether we wait for the last answer of the server

    /**
     * Gets told how an upload ends
     */
    public interface Listener {
        void uploaded(GalleryEntry entry);

        /**
         * @param error The name of the error, see `Text.error`
         */
        void failed(String error);
    }

    private Uploader() {
    }

    /**
     * Load an image in the background and prepare it for the upload
     * @param limits    What the server accepts
     * @param onSuccess Called on the main thread with the result
     * @param onError   Called on the main thread with the reason
     */
    public static void prepare(ImageSource source, Compression compression, ImageLimits limits,
                               Consumer<ImageLoader.Prepared> onSuccess, Consumer<Text> onError) {
        ClientPlatform platform = PaintingClient.platform();
        ClientImages images = ClientImages.get();
        ImageFiles files = images.files();
        images.worker().execute(() -> {
            try {
                ImageLoader.Prepared prepared = ImageLoader.load(source, compression, limits, files);
                platform.execute(() -> {
                    images.addLocal(prepared.artwork());
                    onSuccess.accept(prepared);
                });
            } catch (UserException e) {
                platform.execute(() -> onError.accept(e.text));
            } catch (IOException | RuntimeException e) {
                VividPaintings.LOGGER.error("Could not load {}", source.description(), e);
                platform.execute(() -> onError.accept(Text.error("unreadable")));
            }
        });
    }

    /**
     * Start to send an image to the server
     * @param width The suggested width in blocks
     */
    public static void upload(ImageLoader.Prepared prepared, String name, boolean hidden, int width, int height, List<String> tags,
                              Listener newListener) {
        current = prepared;
        listener = newListener;
        // Always a positive number
        id = id + 1 & Integer.MAX_VALUE;
        sent = 0;
        confirmed = 0;
        cancelled = false;
        PaintingClient.send(new Packets.UploadStart(id, prepared.artwork(), name, hidden, width, height, tags,
                prepared.file().length, prepared.preview().length));
    }

    /**
     * Ask the server to stop the upload
     * <br>The listener still gets told how it ends, as the server could have finished it just before
     */
    static void cancel() {
        if (current == null || cancelled) return;

        cancelled = true;
        PaintingClient.send(new Packets.UploadCancel());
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
    static void onProgress(Packets.UploadProgress progress) {
        // An answer to an earlier upload can still arrive after the next one was started
        if (current == null || cancelled || progress.id() != id) return;

        confirmed = Math.max(confirmed, progress.received());
        // The server already has the start of the data
        sent = Math.max(sent, confirmed);
        while (sent < current.total() && sent - confirmed < Packets.WINDOW) {
            // The preview follows directly behind the file
            int fileSize = current.file().length;
            boolean inFile = sent < fileSize;
            byte[] source = inFile ? current.file() : current.preview();
            int offset = inFile ? sent : sent - fileSize;
            byte[] data = Arrays.copyOfRange(source, offset, Math.min(offset + Packets.CHUNK, source.length));
            PaintingClient.send(new Packets.UploadChunk(data));
            sent += data.length;
        }
    }

    static void onResult(Packets.UploadResult result) {
        if (current == null || result.id() != id) return;

        Listener previous = listener;
        reset();
        if (result.entry().isPresent()) {
            previous.uploaded(result.entry().get());
        } else {
            previous.failed(result.error());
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
