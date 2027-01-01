// `ClientImages.java`: Manages all images in use, gets them from the disk cache or from the server
package com.vividpaintings.client.tile;

import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.Artwork;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.image.TileFile;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Must only be used on the render thread
 */
public final class ClientImages {
    // Previews that are requested from the server at the same time
    private static final int MAX_PREVIEW_DOWNLOADS = 8;

    // Images are closed after not being seen for this many frames
    private static final int CLOSE_AFTER_FRAMES = 1800;

    // How often to look for images that can be closed
    private static final int CLEANUP_INTERVAL = 300;

    // Received bytes are confirmed in steps of this size
    private static final int ACK_STEP = Payloads.WINDOW / 8;

    // The largest file we accept
    private static final int MAX_DOWNLOAD = 1024 * 1024 * 1024;

    private static ClientImages instance;

    private final Map<String, ClientImage> images = new HashMap<>();
    private final Map<String, Download> downloads = new HashMap<>();
    private final TileCache tiles = new TileCache();
    private final ImageFiles files = new ImageFiles(Minecraft.getInstance().gameDirectory.toPath().resolve(VividPaintings.MOD_ID + "_cache"));

    // Decoding a big image needs a lot of memory, so only do one at a time.
    // The priority is only slightly lower, as Windows almost stops threads with the lowest one
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY - 1).name("Vivid Paintings images").factory());

    // Images from this computer that are not on the server yet, so there is no need to ask for them
    private final Set<String> local = new HashSet<>();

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
        worker.execute(files::trim);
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

    public ImageFiles files() {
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
        scheduleEndOfFrame();
        ClientImage image = images.computeIfAbsent(artwork.hash(), hash -> {
            ClientImage created = new ClientImage(artwork);
            created.checked = local.contains(hash);
            return created;
        });
        image.lastUsed = frame;
        return image;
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
     * <br>Minecraft runs recorded render calls when a frame is finished, this way we need no event of the mod loader
     */
    private void scheduleEndOfFrame() {
        if (frameScheduled) return;

        frameScheduled = true;
        RenderSystem.recordRenderCall(() -> {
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
        for (ClientImage image : images.values()) {
            if (image.lastUsed != frame) continue;

            // Small images have no preview
            boolean full = !image.artwork.hasPreview();
            if (state(image, full) != ClientImage.State.NONE) continue;
            if (downloads.size() >= MAX_PREVIEW_DOWNLOADS) break;
            load(image, full);
        }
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
        setState(image, full, ClientImage.State.LOADING);
        // Reserve a place, so the limit also counts files that are still being looked for
        Download download = new Download(image, full);
        downloads.put(key(image.artwork.hash(), full), download);

        worker.execute(() -> {
            TileFile file = files.open(image.artwork, full);
            Minecraft.getInstance().execute(() -> {
                if (image.closed) {
                    closeFile(file);
                    return;
                }
                if (file != null) {
                    downloads.remove(key(image.artwork.hash(), full), download);
                    ready(image, full, file);
                    // The image could have been deleted since it was cached
                    if (!image.checked) {
                        image.checked = true;
                        Platform.get().sendToServer(new Payloads.ImageRequest(image.artwork.hash(), full, true));
                    }
                } else {
                    image.checked = true;
                    Platform.get().sendToServer(new Payloads.ImageRequest(image.artwork.hash(), full, false));
                }
            });
        });
    }

    private static String key(String hash, boolean full) {
        return full ? hash + "+" : hash;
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
    public void receive(Payloads.ImageChunk chunk) {
        // 1. Confirm it, also if we do not need it anymore, otherwise the server would stop sending
        unconfirmed += chunk.data().length;
        boolean last = chunk.offset() + chunk.data().length >= chunk.total();
        if (unconfirmed >= ACK_STEP || last) {
            Platform.get().sendToServer(new Payloads.DownloadAck(unconfirmed));
            unconfirmed = 0;
        }

        // 2. Find the download
        String key = key(chunk.hash(), chunk.full());
        Download download = downloads.get(key);
        if (download == null) return;

        if (download.data == null && chunk.offset() == 0 && chunk.total() > 0 && chunk.total() <= MAX_DOWNLOAD) {
            download.data = new byte[chunk.total()];
        }
        // This belongs to an earlier download that was cancelled
        if (download.data == null || chunk.offset() != download.received || chunk.data().length > download.data.length - download.received) return;

        // 3. Store the data
        System.arraycopy(chunk.data(), 0, download.data, download.received, chunk.data().length);
        download.received += chunk.data().length;
        if (download.received == download.data.length) {
            downloads.remove(key);
            process(download);
        }
    }

    /**
     * A helper function to cut a downloaded file into tiles
     */
    private void process(Download download) {
        ClientImage image = download.image;
        worker.execute(() -> {
            if (image.closed) return;

            TileFile file = null;
            try {
                // The hash belongs to the original, so previews can not be checked
                if (download.full && !hash(download.data).equals(image.artwork.hash())) {
                    throw new IOException("The hash does not match");
                }
                files.save(image.artwork, download.full, download.data);
                file = files.open(image.artwork, download.full);
                files.trim();
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not load image {}: {}", image.artwork.hash(), e.getMessage());
            } catch (OutOfMemoryError e) {
                // Keep showing the preview instead of crashing the game
                VividPaintings.LOGGER.error("Not enough memory to load image {}", image.artwork.hash());
            }

            TileFile result = file;
            Minecraft.getInstance().execute(() -> {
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
     * Calculate the hash of a file
     */
    public static String hash(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            // Normally this line is unreachable, every Java version has SHA-256
            throw new IllegalStateException(e);
        }
    }

    /**
     * Handle that an image was deleted on the server
     */
    public void gone(String hash) {
        downloads.remove(key(hash, false));
        downloads.remove(key(hash, true));

        local.remove(hash);
        ClientImage image = images.get(hash);
        if (image != null) {
            close(image);
            // Remember it, so it is not requested again in each frame
            ClientImage missing = new ClientImage(image.artwork);
            missing.previewState = ClientImage.State.MISSING;
            missing.originalState = ClientImage.State.MISSING;
            missing.lastUsed = frame;
            images.put(hash, missing);
        }
        if (Artwork.isHash(hash)) {
            worker.execute(() -> files.delete(hash));
        }
    }

    /**
     * Tell that an image was just prepared on this computer and is in the disk cache now
     */
    public void addLocal(String hash) {
        local.add(hash);
        // It might have been deleted before
        ClientImage image = images.get(hash);
        if (image != null && image.isMissing()) {
            close(image);
            images.remove(hash);
        }
    }

    /**
     * A helper function to close images that were not seen for a while
     */
    private void closeUnused() {
        List<ClientImage> unused = new ArrayList<>();
        for (ClientImage image : images.values()) {
            boolean loading = image.previewState == ClientImage.State.LOADING || image.originalState == ClientImage.State.LOADING;
            if (!loading && image.lastUsed < frame - CLOSE_AFTER_FRAMES) {
                unused.add(image);
            }
        }
        for (ClientImage image : unused) {
            close(image);
            images.remove(image.artwork.hash());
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
    }
}
