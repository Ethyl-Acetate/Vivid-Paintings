// `AtlasPage.java`: A big texture in video memory that holds many tiles
package com.vividpaintings.client.tile;

import com.vividpaintings.Config;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.image.Pyramid;

import java.nio.IntBuffer;

/**
 * Tiles share a few big textures instead of having their own, so many of them can be drawn at once.
 * <br>There is a second level with half the size, which avoids flickering when looking at an image from the side
 */
final class AtlasPage {
    // Tiles per row and column
    static final int SLOTS = 8;

    // The side length of the texture
    static final int SIZE = SLOTS * Pyramid.PADDED;

    // Video memory of one page, including the second level
    static final long BYTES = SIZE * SIZE * 4L * 5 / 4;

    final int index;
    final AtlasTexture texture;

    AtlasPage(int index) {
        this.index = index;
        // Up close every original pixel is shown exactly as it is, unless the player prefers smooth pixels
        this.texture = PaintingClient.platform().createTexture(index, SIZE, Config.client().smoothCloseUp);
    }

    /**
     * Copy a tile into the texture
     * @param slot Index of the slot
     * @param data The pixels in the byte order of OpenGL, directly followed by the pixels of the second level
     */
    void upload(int slot, int width, int height, IntBuffer data) {
        int x = slot % SLOTS * Pyramid.PADDED;
        int y = slot / SLOTS * Pyramid.PADDED;
        data.position(0);
        texture.upload(0, x, y, width, height, data);
        data.position(width * height);
        texture.upload(1, x / 2, y / 2, (width + 1) / 2, (height + 1) / 2, data);
    }
}
