// `GuiImage.java`: Draws images in menus, uses the same tiles as the paintings in the world
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.vividpaintings.Artwork;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.image.Pyramid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

public final class GuiImage {
    private GuiImage() {
    }

    /**
     * Draw an image as big as possible in the center of an area, without changing its shape
     */
    public static void draw(GuiGraphics graphics, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        ClientImages images = ClientImages.get();
        ClientImage image = images.use(artwork);
        double scale = Math.min((double) areaWidth / artwork.width(), (double) areaHeight / artwork.height());
        double x = areaX + (areaWidth - artwork.width() * scale) / 2;
        double y = areaY + (areaHeight - artwork.height() * scale) / 2;

        if (image.finestLevel() < 0) {
            // Still loading, show an empty area
            graphics.fill((int) x, (int) y, (int) (x + artwork.width() * scale), (int) (y + artwork.height() * scale), 0x40FFFFFF);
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

        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        long span = (long) Pyramid.TILE << level;
        for (int ty = 0; ty < Pyramid.tilesAt(artwork.height(), level); ty++) {
            for (int tx = 0; tx < Pyramid.tilesAt(artwork.width(), level); tx++) {
                Tile tile = images.tiles().get(image, level, tx, ty, -1500, images.frame());
                if (tile == null) continue;

                double px0 = tx * span;
                double py0 = ty * span;
                double px1 = Math.min(artwork.width(), px0 + span);
                double py1 = Math.min(artwork.height(), py0 + span);
                quad(graphics, tile, x + px0 * scale, y + py0 * scale, x + px1 * scale, y + py1 * scale,
                        tile.u(px0), tile.v(py0), tile.u(px1), tile.v(py1));
            }
        }
        RenderSystem.disableBlend();
    }

    private static void quad(GuiGraphics graphics, Tile tile, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        RenderSystem.setShaderTexture(0, tile.texture());
        Matrix4f pose = graphics.pose().last().pose();
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(pose, (float) x0, (float) y0, 0).setUv(u0, v0);
        builder.addVertex(pose, (float) x0, (float) y1, 0).setUv(u0, v1);
        builder.addVertex(pose, (float) x1, (float) y1, 0).setUv(u1, v1);
        builder.addVertex(pose, (float) x1, (float) y0, 0).setUv(u1, v0);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }
}
