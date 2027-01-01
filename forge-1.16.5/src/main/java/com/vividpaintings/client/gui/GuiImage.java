// `GuiImage.java`: Draws images in menus, uses the same tiles as the paintings in the world
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.Artwork;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.image.Pyramid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.vector.Matrix4f;
import org.lwjgl.opengl.GL11;

public final class GuiImage {
    private GuiImage() {
    }

    /**
     * Draw an image as big as possible in the center of an area, without changing its shape
     */
    public static void draw(MatrixStack poses, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        ClientImages images = ClientImages.get();
        ClientImage image = images.use(artwork);
        double scale = Math.min((double) areaWidth / artwork.width(), (double) areaHeight / artwork.height());
        double x = areaX + (areaWidth - artwork.width() * scale) / 2;
        double y = areaY + (areaHeight - artwork.height() * scale) / 2;

        if (image.finestLevel() < 0) {
            // Still loading, show an empty area
            AbstractGui.fill(poses, (int) x, (int) y, (int) (x + artwork.width() * scale), (int) (y + artwork.height() * scale), 0x40FFFFFF);
            return;
        }

        // Find the coarsest level that still has one texel per screen pixel
        double pixelsPerTexel = scale * Minecraft.getInstance().getWindow().getGuiScale();
        int top = Pyramid.topLevel(artwork.width(), artwork.height());
        int level = Math.clamp((int) Math.floor(-Math.log(pixelsPerTexel) / Math.log(2)), 0, top);
        if (level < image.finestLevel()) {
            images.needOriginal(image, 0);
            level = image.finestLevel();
        }

        // Always load the coarsest tile first, so there is something to show
        images.tiles().want(image, top, 0, 0, -2000, images.frame());

        // Other code leaves these settings in any state
        RenderSystem.enableTexture();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.color4f(1, 1, 1, 1);
        long span = (long) Pyramid.TILE << level;
        for (int ty = 0; ty < Pyramid.tilesAt(artwork.height(), level); ty++) {
            for (int tx = 0; tx < Pyramid.tilesAt(artwork.width(), level); tx++) {
                Tile tile = images.tiles().get(image, level, tx, ty, -1500, images.frame());
                if (tile == null) continue;

                double px0 = tx * span;
                double py0 = ty * span;
                double px1 = Math.min(artwork.width(), px0 + span);
                double py1 = Math.min(artwork.height(), py0 + span);
                quad(poses, tile, x + px0 * scale, y + py0 * scale, x + px1 * scale, y + py1 * scale,
                        tile.u(px0), tile.v(py0), tile.u(px1), tile.v(py1));
            }
        }
        RenderSystem.disableBlend();
    }

    private static void quad(MatrixStack poses, Tile tile, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        Minecraft.getInstance().getTextureManager().bind(tile.texture());
        Matrix4f pose = poses.last().pose();
        BufferBuilder builder = Tessellator.getInstance().getBuilder();
        builder.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        builder.vertex(pose, (float) x0, (float) y0, 0).uv(u0, v0).endVertex();
        builder.vertex(pose, (float) x0, (float) y1, 0).uv(u0, v1).endVertex();
        builder.vertex(pose, (float) x1, (float) y1, 0).uv(u1, v1).endVertex();
        builder.vertex(pose, (float) x1, (float) y0, 0).uv(u1, v0).endVertex();
        Tessellator.getInstance().end();
    }
}
