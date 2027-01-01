// `AtlasTexture.java`: A texture in video memory, created by each Minecraft version in its own way
package com.vividpaintings.client.tile;

import java.nio.IntBuffer;

public interface AtlasTexture {
    /**
     * Replace a part of the texture
     * @param level  0 for the full size, 1 for the second level with half the size
     * @param pixels Starts at the current position, in the byte order of OpenGL (RGBA)
     */
    void upload(int level, int x, int y, int width, int height, IntBuffer pixels);

    void delete();
}
