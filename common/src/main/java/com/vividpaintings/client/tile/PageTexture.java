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
    private final ResourceLocation smoothLocation;
    private boolean smooth;

    /**
     * The same texture with another name. Minecraft collects everything that is drawn with a texture and draws it at once,
     * so paintings with smooth and with sharp pixels need different names
     */
    private final class SmoothView extends AbstractTexture {
        @Override
        public int getId() {
            return PageTexture.this.getId();
        }

        /**
         * The texture belongs to the outer class
         */
        @Override
        public void releaseId() {
        }

        @Override
        public void setFilter(boolean blur, boolean mipmap) {
            setSmooth(true);
        }

        @Override
        public void load(ResourceManager resourceManager) {
        }
    }

    /**
     * Constructor
     * <br>Creates an empty texture, see `ClientPlatform.createTexture`
     */
    public PageTexture(int index, int size) {
        this.location = Content.id("atlas/" + index);
        this.smoothLocation = Content.id("atlas/" + index + "/smooth");

        bind();
        // Without these limits the texture would count as incomplete, as smaller levels are missing
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 1);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        for (int level = 0; level <= 1; level++) {
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA8, size >> level, size >> level, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
        }
        Minecraft.getInstance().getTextureManager().register(location, this);
        Minecraft.getInstance().getTextureManager().register(smoothLocation, new SmoothView());
    }

    /**
     * Get the name of the texture
     * @param smooth Whether pixels are blended when they are bigger than the ones of the screen
     */
    public ResourceLocation location(boolean smooth) {
        return smooth ? smoothLocation : location;
    }

    /**
     * Choose how big pixels look for everything that is drawn from now on
     */
    public void setSmooth(boolean value) {
        if (smooth == value) return;

        smooth = value;
        bind();
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, value ? GL11.GL_LINEAR : GL11.GL_NEAREST);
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
     * Minecraft calls this before each draw call, but its values do not know our settings
     */
    @Override
    public void setFilter(boolean blur, boolean mipmap) {
        setSmooth(false);
    }

    /**
     * Called when resource packs are reloaded, our pixels do not come from a resource pack
     */
    @Override
    public void load(ResourceManager resourceManager) {
    }

    @Override
    public void delete() {
        Minecraft.getInstance().getTextureManager().release(smoothLocation);
        Minecraft.getInstance().getTextureManager().release(location);
    }
}
