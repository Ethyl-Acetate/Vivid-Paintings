// `AtlasPage.java`: A big texture in video memory that holds many tiles
package com.vividpaintings.client.tile;

import com.mojang.blaze3d.platform.GlStateManager;
import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.image.Pyramid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

/**
 * Tiles share a few big textures instead of having their own, so many of them can be drawn at once.
 * <br>There is a second level with half the size, which avoids flickering when looking at an image from the side
 */
final class AtlasPage extends AbstractTexture {
    // Tiles per row and column
    static final int SLOTS = 8;

    // The side length of the texture
    static final int SIZE = SLOTS * Pyramid.PADDED;

    // Video memory of one page, including the second level
    static final long BYTES = SIZE * SIZE * 4L * 5 / 4;

    private final ResourceLocation location;

    AtlasPage(int index) {
        this.location = VividPaintings.id("atlas/" + index);

        bind();
        // Without these limits the texture would count as incomplete, as smaller levels are missing
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 1);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        // Up close every original pixel is shown exactly as it is, unless the player prefers smooth pixels
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, Config.client().smoothCloseUp ? GL11.GL_LINEAR : GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        for (int level = 0; level <= 1; level++) {
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA8, SIZE >> level, SIZE >> level, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
        }
        Minecraft.getInstance().getTextureManager().register(location, this);
    }

    ResourceLocation location() {
        return location;
    }

    /**
     * Copy a tile into the texture
     * @param slot Index of the slot
     * @param data The pixels in the byte order of OpenGL, directly followed by the pixels of the second level
     */
    void upload(int slot, int width, int height, IntBuffer data) {
        int x = slot % SLOTS * Pyramid.PADDED;
        int y = slot / SLOTS * Pyramid.PADDED;

        bind();
        // Other code leaves these settings in any state
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        long address = MemoryUtil.memAddress(data);
        GlStateManager._texSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, address);
        GlStateManager._texSubImage2D(GL11.GL_TEXTURE_2D, 1, x / 2, y / 2, (width + 1) / 2, (height + 1) / 2,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, address + 4L * width * height);
    }

    /**
     * Minecraft sets the filter before each draw call, but ours never changes
     */
    @Override
    public void setFilter(boolean blur, boolean mipmap) {
    }

    /**
     * Called when resource packs are reloaded, our pixels do not come from a resource pack
     */
    @Override
    public void load(ResourceManager resourceManager) {
    }

    void delete() {
        Minecraft.getInstance().getTextureManager().release(location);
    }
}
