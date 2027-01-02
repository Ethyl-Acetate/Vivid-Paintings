// `ClientImages.java`: Manages all images in use, gets them from the disk cache or from the server
package com.vividpaintings.client.tile;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.image.TileFile;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongConsumer;

/**
 * Must only be used on the render thread
 */
public final class ClientImages {
    // Previews that are requested from the server at the same time
    private static final int MAX_PREVIEW_DOWNLOADS = 8;

    // Files of images that are not visible yet only load if less than this many files are on their way
    private static final int MAX_PRELOADS = 2;

    // Images are closed after not being seen for this many frames
    private static final int CLOSE_AFTER_FRAMES = 1800;

    // How often to look for images that can be closed
    private static final int CLEANUP_INTERVAL = 300;

    // Received bytes are confirmed in steps of this size
    private static final int ACK_STEP = Packets.WINDOW / 8;

    // How long to wait before asking again for an image the server did not want to give us, in milliseconds.
    // It could have thought for a moment that we are too far away to see it
    private static final long RETRY_DELAY = 30_000;

    private static ClientImages instance;

    private final Map<Artwork, ClientImage> images = new HashMap<>();
    private final Map<String, Download> downloads = new HashMap<>(); // The key is the hash of the file
    private final TileCache tiles = new TileCache();
    private ImageFiles files; // The cache for the current server, null if nothing was needed yet

    // Decoding a big image needs a lot of memory, so only do one at a time.
    // The priority is only slightly lower, as Windows almost stops threads with the lowest one
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY - 1).name("Vivid Paintings images").factory());

    // Images from this computer that are not on the server yet, so there is no need to ask for them
    private final Set<Artwork> local = new HashSet<>();

    private long frame = 1;
    private boolean frameScheduled;
    private int unconfirmed;

    /**
     * A file that is arriving, `data` is created with the first part
     */
    private static final class Download {
        private final ClientImage image;
        private final boolean full;
        private byte[] data;
        private int received;

        private Download(ClientImage image, boolean full) {
            this.image = image;
            this.full = full;
        }
    }

    private ClientImages() {
    }

    public static ClientImages get() {
        if (instance == null) {
            instance = new ClientImages();
        }
        return instance;
    }

    public TileCache tiles() {
        return tiles;
    }

    /**
     * Get the disk cache for the current server
     */
    public ImageFiles files() {
        if (files == null) {
            files = new ImageFiles(PaintingClient.platform().gameDirectory().resolve(VividPaintings.MOD_ID + "_cache"),
                    PaintingClient.platform().serverAddress());
            worker.execute(files::trim);
        }
        return files;
    }

    /**
     * Get the thread for slow work with images
     */
    public ExecutorService worker() {
        return worker;
    }

    public long frame() {
        return frame;
    }

    /**
     * Get an image for drawing, starts to load it if needed
     */
    public ClientImage use(Artwork artwork) {
        ClientImage image = find(artwork);
        image.lastUsed = frame;
        return image;
    }

    /**
     * Get an image that is not visible yet, but probably soon. Its preview is loaded as soon as nothing more important is missing
     */
    public ClientImage preload(Artwork artwork) {
        ClientImage image = find(artwork);
        image.lastPreloaded = frame;
        return image;
    }

    /**
     * A helper function to get an image, or to create it if it was not needed before
     */
    private ClientImage find(Artwork artwork) {
        scheduleEndOfFrame();
        return images.computeIfAbsent(artwork, key -> {
            ClientImage created = new ClientImage(key);
            created.checked = local.contains(key);
            return created;
        });
    }

    /**
     * Tell that an image needs the original to look sharp
     * @param distance Distance to the player, closer images are loaded first
     */
    public void needOriginal(ClientImage image, double distance) {
        image.distance = Math.min(image.distance, distance);
    }

    /**
     * Helper to run our code after the current frame
     */
    private void scheduleEndOfFrame() {
        if (frameScheduled) return;

        frameScheduled = true;
        PaintingClient.platform().afterFrame(() -> {
            frameScheduled = false;
            endFrame();
        });
    }

    private void endFrame() {
        tiles.endFrame(frame);
        loadPreviews();
        loadNearestOriginal();
        if (frame % CLEANUP_INTERVAL == 0) {
            closeUnused();
        }
        frame++;
    }

    /**
     * A helper function to load what is needed to show anything at all
     */
    private void loadPreviews() {
        // 1. Everything that is visible
        boolean complete = true;
        for (ClientImage image : images.values()) {
            if (image.lastUsed == frame) {
                complete &= loadPreview(image, MAX_PREVIEW_DOWNLOADS);
            }
        }
        if (!complete) return;

        // 2. Only then images that will be visible later, this way a slideshow never delays another painting
        for (ClientImage image : images.values()) {
            if (image.lastUsed != frame && image.lastPreloaded == frame) {
                loadPreview(image, MAX_PRELOADS);
            }
        }
    }

    /**
     * A helper function to load the preview of an image, unless it is already there
     * @param maxDownloads Nothing happens if this many files are already on their way
     * @return             false if we still have to wait for the preview
     */
    private boolean loadPreview(ClientImage image, int maxDownloads) {
        if (image.retryAt < System.currentTimeMillis()) {
            image.retryAt = Long.MAX_VALUE;
            image.previewState = ClientImage.State.NONE;
            image.originalState = ClientImage.State.NONE;
        }

        // Small images have no preview
        boolean full = !image.artwork.hasPreview();
        if (state(image, full) == ClientImage.State.NONE && downloads.size() < maxDownloads) {
            load(image, full);
        }
        ClientImage.State state = state(image, full);
        return state == ClientImage.State.READY || state == ClientImage.State.MISSING;
    }

    /**
     * A helper function to load the original of the closest image that needs it, one after another
     */
    private void loadNearestOriginal() {
        ClientImage nearest = null;
        boolean busy = false;
        for (ClientImage image : images.values()) {
            if (!image.artwork.hasPreview()) continue;

            busy |= image.originalState == ClientImage.State.LOADING;
            boolean needed = image.lastUsed == frame && image.distance < Double.MAX_VALUE && image.originalState == ClientImage.State.NONE;
            if (needed && (nearest == null || image.distance < nearest.distance)) {
                nearest = image;
            }
        }
        if (nearest != null && !busy) {
            load(nearest, true);
        }
        images.values().forEach(image -> image.distance = Double.MAX_VALUE);
    }

    private static ClientImage.State state(ClientImage image, boolean full) {
        return full ? image.originalState : image.previewState;
    }

    private static void setState(ClientImage image, boolean full, ClientImage.State state) {
        if (full) {
            image.originalState = state;
        } else {
            image.previewState = state;
        }
    }

    /**
     * A helper function to open an image from the disk, or to download it if it is not there
     */
    private void load(ClientImage image, boolean full) {
        String hash = image.artwork.file(full);
        // Another image with the same file is already loading it, then it will be on the disk soon
        if (downloads.containsKey(hash)) return;

        setState(image, full, ClientImage.State.LOADING);
        // Reserve a place, so the limit also counts files that are still being looked for
        Download download = new Download(image, full);
        downloads.put(hash, download);

        ImageFiles cache = files();
        worker.execute(() -> {
            TileFile file = cache.open(image.artwork, full);
            PaintingClient.platform().execute(() -> {
                if (image.closed) {
                    closeFile(file);
                    return;
                }
                if (file != null) {
                    downloads.remove(hash, download);
                    ready(image, full, file);
                }
                // The image could have been deleted since it was cached
                if (file == null || !image.checked) {
                    image.checked = true;
                    PaintingClient.send(new Packets.FileRequest(hash, file != null));
                }
            });
        });
    }

    private static void ready(ClientImage image, boolean full, TileFile file) {
        setState(image, full, ClientImage.State.READY);
        if (full) {
            image.original = file;
        } else {
            image.preview = file;
        }
    }

    /**
     * Handle a part of a file from the server
     */
    public void receive(Packets.FileChunk chunk) {
        // 1. Confirm it, also if we do not need it anymore, otherwise the server would stop sending
        unconfirmed += chunk.data().length;
        boolean last = chunk.offset() + chunk.data().length >= chunk.total();
        if (unconfirmed >= ACK_STEP || last) {
            PaintingClient.send(new Packets.DownloadAck(unconfirmed));
            unconfirmed = 0;
        }

        // 2. Find the download
        Download download = downloads.get(chunk.file());
        if (download == null) return;

        if (download.data == null && chunk.offset() == 0 && !prepare(download, chunk.total())) {
            downloads.remove(chunk.file());
            setState(download.image, download.full, ClientImage.State.MISSING);
            return;
        }
        // This belongs to an earlier download that was cancelled
        if (download.data == null || chunk.offset() != download.received || chunk.data().length > download.data.length - download.received) return;

        // 3. Store the data
        System.arraycopy(chunk.data(), 0, download.data, download.received, chunk.data().length);
        download.received += chunk.data().length;
        if (download.received == download.data.length) {
            downloads.remove(chunk.file());
            process(download);
        }
    }

    /**
     * A helper function to reserve memory for a file
     * @param size The size that was announced by the server
     * @return     false if it is too large
     */
    private static boolean prepare(Download download, int size) {
        Artwork artwork = download.image.artwork;
        int level = download.full ? 0 : Pyramid.previewLevel(artwork.width(), artwork.height());
        try {
            if (size < 1 || size > ImageLimits.maxFileSize(Pyramid.sizeAt(artwork.width(), level), Pyramid.sizeAt(artwork.height(), level))) {
                throw new IOException("The file is too large");
            }
            ImageLimits.checkMemory(size);
            download.data = new byte[size];
            return true;
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not load image {}: {}", artwork.hash(), e.getMessage());
            return false;
        }
    }

    /**
     * A helper function to cut a downloaded file into tiles
     */
    private void process(Download download) {
        ClientImage image = download.image;
        ImageFiles cache = files();
        worker.execute(() -> {
            if (image.closed) return;

            TileFile file = null;
            try {
                cache.save(image.artwork, download.full, download.data);
                file = cache.open(image.artwork, download.full);
                cache.trim();
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not load image {}: {}", image.artwork.hash(), e.getMessage());
            } catch (OutOfMemoryError e) {
                // Keep showing the preview instead of crashing the game
                VividPaintings.LOGGER.error("Not enough memory to load image {}", image.artwork.hash());
            }

            TileFile result = file;
            PaintingClient.platform().execute(() -> {
                if (image.closed) {
                    closeFile(result);
                } else if (result != null) {
                    ready(image, download.full, result);
                } else {
                    setState(image, download.full, ClientImage.State.MISSING);
                }
            });
        });
    }

    /**
     * Handle that a file was deleted on the server, or that we are not allowed to see it
     */
    public void gone(String file) {
        downloads.remove(file);
        local.removeIf(artwork -> artwork.uses(file));
        for (ClientImage image : List.copyOf(images.values())) {
            if (!image.artwork.uses(file)) continue;

            close(image);
            downloads.values().removeIf(download -> download.image == image);
            // Remember it, so it is not requested again in each frame
            ClientImage missing = new ClientImage(image.artwork);
            missing.previewState = ClientImage.State.MISSING;
            missing.originalState = ClientImage.State.MISSING;
            missing.lastUsed = frame;
            missing.retryAt = System.currentTimeMillis() + RETRY_DELAY;
            images.put(image.artwork, missing);
        }
        ImageFiles cache = files();
        worker.execute(() -> cache.delete(file));
    }

    /**
     * Handle that we are allowed to see a file from now on
     */
    public void available(String file) {
        for (ClientImage image : List.copyOf(images.values())) {
            if (image.artwork.uses(file)) {
                forgetMissing(image);
            }
        }
    }

    /**
     * Tell that an image was just prepared on this computer and is in the disk cache now
     */
    public void addLocal(Artwork artwork) {
        local.add(artwork);
        // It might have been deleted before
        ClientImage image = images.get(artwork);
        if (image != null) {
            forgetMissing(image);
        }
    }

    /**
     * A helper function to try again to load an image, but only if it is missing
     */
    private void forgetMissing(ClientImage image) {
        if (image.isMissing()) {
            close(image);
            images.remove(image.artwork);
        }
    }

    /**
     * Delete all images on the disk, also the ones of other servers. Everything that is still needed is downloaded again
     * @param done Gets the number of bytes that are free now
     */
    public void clearCache(LongConsumer done) {
        // Files that are in use can not be deleted. Images that are just arriving are left alone, as the server would not send them twice
        for (ClientImage image : List.copyOf(images.values())) {
            if (downloads.values().stream().noneMatch(download -> download.image == image)) {
                close(image);
                images.remove(image.artwork);
            }
        }
        local.clear();
        ImageFiles cache = files();
        worker.execute(() -> {
            long bytes = cache.clear();
            PaintingClient.platform().execute(() -> done.accept(bytes));
        });
    }

    /**
     * Has to be called after the settings changed
     */
    public void configChanged() {
        if (files != null) {
            worker.execute(files::trim);
        }
    }

    /**
     * A helper function to close images that were not seen for a while
     */
    private void closeUnused() {
        List<ClientImage> unused = new ArrayList<>();
        for (ClientImage image : images.values()) {
            boolean loading = image.previewState == ClientImage.State.LOADING || image.originalState == ClientImage.State.LOADING;
            if (!loading && Math.max(image.lastUsed, image.lastPreloaded) < frame - CLOSE_AFTER_FRAMES) {
                unused.add(image);
            }
        }
        for (ClientImage image : unused) {
            close(image);
            images.remove(image.artwork);
        }
    }

    private void close(ClientImage image) {
        image.closed = true;
        tiles.removeAll(image);
        closeFile(image.preview);
        closeFile(image.original);
    }

    private static void closeFile(TileFile file) {
        if (file == null) return;

        try {
            file.close();
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not close an image", e);
        }
    }

    /**
     * Forget everything, has to be called when leaving a world
     */
    public void clear() {
        images.values().forEach(this::close);
        images.clear();
        downloads.clear();
        local.clear();
        tiles.clear();
        unconfirmed = 0;
        // The next server has its own cache
        files = null;
    }
}
