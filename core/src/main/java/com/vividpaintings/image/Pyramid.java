// `Pyramid.java`: Shared math of the image pyramid,
// level 0 is the original and every further level has half the size
package com.vividpaintings.image;

public final class Pyramid {
    // The side length of the image area covered by one tile
    public static final int TILE = 256;

    // Extra pixels around each tile, needed so that filtering never reads a neighboring tile of the atlas
    public static final int BORDER = 2;

    // The side length of a stored tile including its border
    public static final int PADDED = TILE + 2 * BORDER;

    // The largest side length of the preview, which is always a pyramid level itself
    public static final int PREVIEW = 1024;

    private Pyramid() {
    }

    /**
     * Get the side length at a level, rounded up like `PixelBuffer.half`
     */
    public static int sizeAt(int size, int level) {
        return (int) ((size + (1L << level) - 1) >> level);
    }

    /**
     * Get the number of tiles needed to cover a side length at a level
     */
    public static int tilesAt(int size, int level) {
        return (sizeAt(size, level) + TILE - 1) / TILE;
    }

    /**
     * Get the coarsest level, where the whole image fits into a single tile
     */
    public static int topLevel(int width, int height) {
        return levelFor(width, height, TILE);
    }

    /**
     * Get the level that is used as the preview
     * @return 0 if the original is small enough to be its own preview
     */
    public static int previewLevel(int width, int height) {
        return levelFor(width, height, PREVIEW);
    }

    /**
     * Helper to find the finest level that fits into the given side length
     */
    private static int levelFor(int width, int height, int max) {
        int level = 0;
        while (sizeAt(Math.max(width, height), level) > max) {
            level++;
        }
        return level;
    }
}
