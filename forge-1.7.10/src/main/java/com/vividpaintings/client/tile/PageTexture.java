// `PageTexture.java`: A texture with two levels that can be changed in parts
package com.vividpaintings.client.tile;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

public final class PageTexture implements AtlasTexture {
    private final int id = GL11.glGenTextures();
    private boolean smooth; // The current filter

    /**
     * Constructor
     * <br>Creates an empty texture, see `ClientPlatform.createTexture`
     */
    public PageTexture(int size) {
        bind();
        // Without these limits the texture would count as incomplete, as smaller levels are missing
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 1);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        for (int level = 0; level <= 1; level++) {
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA8, size >> level, size >> level, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        }
    }

    private void bind() {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
    }

    /**
     * Use the texture for everything that is drawn next
     * @param newSmooth Whether pixels are blended when they are bigger than the ones of the screen
     */
    public void bind(boolean newSmooth) {
        bind();
        if (smooth != newSmooth) {
            smooth = newSmooth;
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, smooth ? GL11.GL_LINEAR : GL11.GL_NEAREST);
        }
    }

    @Override
    public void upload(int level, int x, int y, int width, int height, IntBuffer pixels) {
        bind();
        // Other code leaves these settings in any state
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, level, x, y, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
    }

    @Override
    public void delete() {
        GL11.glDeleteTextures(id);
    }
}
