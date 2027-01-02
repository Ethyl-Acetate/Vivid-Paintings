// `Tile.java`: One tile that is loading or already in video memory
package com.vividpaintings.client.tile;

import com.vividpaintings.image.Pyramid;

public final class Tile {
    enum State {
        WAITING, // Wanted, but not started yet
        LOADING,
        READY,
        FAILED
    }

    final ClientImage image;
    final int level;
    final int tx;
    final int ty;

    State state = State.WAITING;
    long lastUsed; // The last frame it was needed
    double priority; // Lower values are loaded first

    AtlasPage page;
    int slot;

    Tile(ClientImage image, int level, int tx, int ty) {
        this.image = image;
        this.level = level;
        this.tx = tx;
        this.ty = ty;
    }

    /**
     * Combine the position of a tile into a single number
     */
    static long key(int level, int tx, int ty) {
        return (long) level << 48 | (long) tx << 24 | ty;
    }

    public boolean isReady() {
        return state == State.READY;
    }

    /**
     * Check whether the tile will never be visible, because its file is damaged
     */
    public boolean isFailed() {
        return state == State.FAILED;
    }

    public AtlasTexture texture() {
        return page.texture;
    }

    /**
     * Get the number of the texture, tiles with the same number can be drawn together
     */
    public int textureIndex() {
        return page.index;
    }

    /**
     * Get the texture coordinate of a position in the image
     * @param x Position in pixels of level 0
     */
    public float u(double x) {
        return coordinate(x, tx, slot % AtlasPage.SLOTS);
    }

    /**
     * Get the texture coordinate of a position in the image
     * @param y Position in pixels of level 0
     */
    public float v(double y) {
        return coordinate(y, ty, slot / AtlasPage.SLOTS);
    }

    private float coordinate(double position, int tile, int index) {
        double inTile = position / (1L << level) - (double) tile * Pyramid.TILE;
        return (float) ((index * Pyramid.PADDED + Pyramid.BORDER + inTile) / AtlasPage.SIZE);
    }
}
