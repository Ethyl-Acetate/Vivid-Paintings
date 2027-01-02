// `TileCache.java`: Loads tiles from the disk into video memory and removes the ones that are not needed anymore
package com.vividpaintings.client.tile;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.image.TileFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Everything except the decoding itself happens on the render thread
 */
public final class TileCache {
    // Tiles that are decoded at the same time, this also limits the memory used for them
    private static final int MAX_LOADING = 16;

    private static final int THREADS = 2;

    // Space for the pixels of a tile and its second level, in bytes
    private static final int BUFFER_SIZE = Pyramid.PADDED * Pyramid.PADDED * 5;

    // A tile stays at least this many frames, as the previous frame could still need it
    private static final int KEEP_FRAMES = 3;

    // The lowest level of detail, only reached with very little video memory
    private static final double MIN_DETAIL = 0.05;

    private final ExecutorService decoders = Executors.newFixedThreadPool(THREADS,
            Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY - 1).name("Vivid Paintings tiles ", 0).factory());
    private final Queue<Decoded> decoded = new ConcurrentLinkedQueue<>();

    // Memory that OpenGL can read directly. It is used again, as Java is slow to give it free
    private final Queue<IntBuffer> buffers = new ConcurrentLinkedQueue<>();

    private final List<AtlasPage> pages = new ArrayList<>();
    private final Deque<Tile> freeSlots = new ArrayDeque<>(); // Only `page` and `slot` of these are used
    private final List<Tile> resident = new ArrayList<>();
    private List<Tile> wanted = new ArrayList<>();
    private int loading;
    private int generation; // Changes when everything is cleared, so late results can be recognized
    private long uploadedTiles;
    private int used; // Tiles that were needed in the current frame
    private double detail = 1;

    /**
     * The result of decoding a tile, `data` is null if it failed
     */
    private record Decoded(Tile tile, int generation, int width, int height, IntBuffer data) {
    }

    /**
     * Get a tile for drawing and load it if needed
     * @param priority Lower values are loaded first
     * @param frame    The current frame
     * @return         the tile, or a coarser one that covers the same area, null if there is none yet
     */
    public Tile get(ClientImage image, int level, int tx, int ty, double priority, long frame) {
        Tile tile = want(image, level, tx, ty, priority, frame);
        if (tile.state == Tile.State.READY) return tile;

        // Go up until something is available
        int top = Pyramid.topLevel(image.artwork.width(), image.artwork.height());
        for (int l = level + 1; l <= top; l++) {
            tx >>= 1;
            ty >>= 1;
            Tile parent = image.tiles.get(Tile.key(l, tx, ty));
            if (parent != null && parent.state == Tile.State.READY) {
                parent.lastUsed = frame;
                return parent;
            }
        }
        return null;
    }

    /**
     * Mark a tile as needed without drawing it
     */
    public Tile want(ClientImage image, int level, int tx, int ty, double priority, long frame) {
        Tile tile = image.tiles.computeIfAbsent(Tile.key(level, tx, ty), key -> new Tile(image, level, tx, ty));
        if (tile.state == Tile.State.WAITING) {
            // Several paintings can show the same image, only add it once per frame
            if (tile.lastUsed != frame) {
                tile.priority = priority;
                wanted.add(tile);
            } else {
                tile.priority = Math.min(tile.priority, priority);
            }
        }
        if (tile.lastUsed != frame) {
            tile.lastUsed = frame;
            used++;
        }
        return tile;
    }

    /**
     * Has to be called once after each frame
     */
    public void endFrame(long frame) {
        // The player could have changed the setting
        while (pages.size() > maxPages()) {
            removePage();
        }

        // 1. Move decoded tiles into video memory, but only a few per frame, so it never stutters
        int uploads = Config.client().tileUploadsPerFrame;
        while (uploads > 0 && !decoded.isEmpty()) {
            if (upload(decoded.remove(), frame)) {
                uploads--;
            }
        }

        // 2. Start decoding the most important missing tiles
        List<Tile> candidates = wanted;
        wanted = new ArrayList<>();
        candidates.sort(Comparator.comparingDouble(tile -> tile.priority));
        for (Tile tile : candidates) {
            if (loading >= MAX_LOADING) break;
            start(tile);
        }

        // 3. Lower the detail if the tiles do not fit into the video memory, otherwise they would replace each other forever
        int capacity = maxPages() * AtlasPage.SLOTS * AtlasPage.SLOTS;
        if (used > capacity * 0.95) {
            detail = Math.max(MIN_DETAIL, detail * 0.95);
        } else if (used < capacity * 0.7) {
            detail = Math.min(1, detail * 1.01);
        }
        used = 0;
    }

    private static int maxPages() {
        return Math.max(1, (int) (Config.client().videoMemoryMegabytes * 1024L * 1024L / AtlasPage.BYTES));
    }

    /**
     * Get the current level of detail
     * @return 1 for full detail, which is the normal case, less if there is not enough video memory
     */
    public double detail() {
        return detail;
    }

    /**
     * A helper function to decode a tile in the background
     */
    private void start(Tile tile) {
        TileFile file = tile.image.fileFor(tile.level);
        // Not downloaded yet
        if (file == null) return;

        tile.state = Tile.State.LOADING;
        loading++;
        int currentGeneration = generation;
        decoders.execute(() -> {
            IntBuffer data = null;
            int width = 0;
            int height = 0;
            try {
                if (!tile.image.closed) {
                    PixelBuffer pixels = file.read(tile.level, tile.tx, tile.ty);
                    width = pixels.width();
                    height = pixels.height();
                    data = pack(pixels);
                }
            } catch (IOException | RuntimeException e) {
                // The file is closed when the image is not needed anymore, that is no problem
                if (!tile.image.closed) {
                    VividPaintings.LOGGER.error("Could not load a tile of image {}", tile.image.artwork.hash(), e);
                }
            }
            decoded.add(new Decoded(tile, currentGeneration, width, height, data));
        });
    }

    /**
     * Helper to convert a tile and its second level to the byte order of OpenGL
     */
    private IntBuffer pack(PixelBuffer pixels) {
        PixelBuffer half = pixels.half();
        IntBuffer data = buffers.poll();
        if (data == null) {
            data = ByteBuffer.allocateDirect(BUFFER_SIZE).order(ByteOrder.nativeOrder()).asIntBuffer();
        }
        data.clear();
        for (PixelBuffer level : new PixelBuffer[]{pixels, half}) {
            for (int color : level.pixels()) {
                // Swap red and blue
                data.put(color & 0xFF00FF00 | color >> 16 & 255 | (color & 255) << 16);
            }
        }
        data.flip();
        return data;
    }

    /**
     * A helper function to move a decoded tile into video memory
     * @return true if data was copied, false if there was nothing to do
     */
    private boolean upload(Decoded result, long frame) {
        Tile tile = result.tile;
        // The cache was cleared in the meantime
        if (result.generation != generation) {
            free(result);
            return false;
        }

        loading--;
        if (result.data == null) {
            tile.state = Tile.State.FAILED;
            return false;
        }

        // The image might be gone, or the player already looks at something else
        boolean needed = !tile.image.closed && tile.lastUsed >= frame - KEEP_FRAMES;
        if (!needed || !allocate(tile, frame)) {
            tile.state = Tile.State.WAITING;
            free(result);
            return false;
        }

        tile.page.upload(tile.slot, result.width, result.height, result.data);
        tile.state = Tile.State.READY;
        resident.add(tile);
        uploadedTiles++;
        free(result);
        return true;
    }

    private void free(Decoded result) {
        if (result.data != null) {
            buffers.add(result.data);
        }
    }

    /**
     * A helper function to find space for a tile
     * @return false if all space is needed for the current frame
     */
    private boolean allocate(Tile tile, long frame) {
        if (freeSlots.isEmpty()) {
            if (pages.size() < maxPages()) {
                addPage();
            } else {
                // Remove the tile that was not needed for the longest time
                Tile oldest = null;
                for (Tile candidate : resident) {
                    if (oldest == null || candidate.lastUsed < oldest.lastUsed) {
                        oldest = candidate;
                    }
                }
                if (oldest == null || oldest.lastUsed >= frame - KEEP_FRAMES) return false;
                resident.remove(oldest);
                remove(oldest);
            }
        }

        Tile slot = freeSlots.remove();
        tile.page = slot.page;
        tile.slot = slot.slot;
        return true;
    }

    private void addPage() {
        AtlasPage page = new AtlasPage(pages.size());
        pages.add(page);
        for (int i = 0; i < AtlasPage.SLOTS * AtlasPage.SLOTS; i++) {
            addFreeSlot(page, i);
        }
    }

    /**
     * A helper function to remove the last page together with all of its tiles, they are loaded again if they are needed
     */
    private void removePage() {
        AtlasPage page = pages.remove(pages.size() - 1);
        resident.removeIf(tile -> {
            if (tile.page != page) return false;
            remove(tile);
            return true;
        });
        freeSlots.removeIf(slot -> slot.page == page);
        page.texture.delete();
    }

    private void addFreeSlot(AtlasPage page, int index) {
        Tile slot = new Tile(null, 0, 0, 0);
        slot.page = page;
        slot.slot = index;
        freeSlots.add(slot);
    }

    /**
     * Helper to give the space of a tile free and forget the tile, it has to be removed from `resident` before
     */
    private void remove(Tile tile) {
        addFreeSlot(tile.page, tile.slot);
        tile.image.tiles.remove(Tile.key(tile.level, tile.tx, tile.ty));
    }

    /**
     * Remove all tiles of an image
     */
    public void removeAll(ClientImage image) {
        resident.removeIf(tile -> {
            if (tile.image != image) return false;
            remove(tile);
            return true;
        });
        image.tiles.clear();
    }

    /**
     * Remove everything and give the video memory free
     */
    public void clear() {
        generation++;
        loading = 0;
        wanted.clear();
        resident.clear();
        freeSlots.clear();
        pages.forEach(page -> page.texture.delete());
        pages.clear();
    }

    /**
     * Get the used video memory in bytes
     */
    public long videoMemory() {
        return pages.size() * AtlasPage.BYTES;
    }

    /**
     * Get the number of tiles in video memory
     */
    public int residentTiles() {
        return resident.size();
    }

    /**
     * Get the number of tiles that were uploaded since the game started
     */
    public long uploadedTiles() {
        return uploadedTiles;
    }

    /**
     * Check whether tiles are still being loaded
     */
    public boolean isLoading() {
        return loading > 0;
    }
}
