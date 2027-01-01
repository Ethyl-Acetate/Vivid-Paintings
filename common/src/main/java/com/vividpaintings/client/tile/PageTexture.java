// `PageTexture.java`: A texture with two levels that can be changed in parts
package com.vividpaintings.client.tile;

import com.mojang.blaze3d.platform.GlStateManager;
import com.vividpaintings.Content;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

public final class PageTexture extends AbstractTexture implements AtlasTexture {
    private final ResourceLocation location;

    /**
     * Constructor
     * <br>Creates an empty texture, see `ClientPlatform.createTexture`
     */
    public PageTexture(int index, int size, boolean smooth) {
        this.location = Content.id("atlas/" + index);

        bind();
        // Without these limits the texture would count as incomplete, as smaller levels are missing
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 1);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, smooth ? GL11.GL_LINEAR : GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        for (int level = 0; level <= 1; level++) {
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA8, size >> level, size >> level, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
        }
        Minecraft.getInstance().getTextureManager().register(location, this);
    }

    public ResourceLocation location() {
        return location;
    }

    @Override
    public void upload(int level, int x, int y, int width, int height, IntBuffer pixels) {
        bind();
        // Other code leaves these settings in any state
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        GlStateManager._texSubImage2D(GL11.GL_TEXTURE_2D, level, x, y, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, MemoryUtil.memAddress(pixels));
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

    @Override
    public void delete() {
        Minecraft.getInstance().getTextureManager().release(location);
    }
}
