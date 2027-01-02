// `GameCanvas.java`: Draws the things of a menu that are not widgets
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.vividpaintings.Config;
import com.vividpaintings.client.BlockLook;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.List;

public record GameCanvas(GuiGraphics graphics) implements Canvas {
    // Put behind a text that was shortened
    private static final String ELLIPSIS = "...";

    // Longer lines in a tooltip are split
    private static final int TOOLTIP_WIDTH = 220;

    /**
     * Translate a text
     */
    public static Component translate(Text text) {
        Object[] arguments = text.arguments().stream().map(argument -> argument instanceof Text other ? translate(other) : argument).toArray();
        MutableComponent component = text.translated() ? Component.translatable(text.value(), arguments) : Component.literal(text.value());
        // White is the default everywhere, and disabled buttons can only turn gray if there is no color
        return text.color() == Text.WHITE ? component : component.withColor(text.color() & 0xFFFFFF);
    }

    private static Font font() {
        return Minecraft.getInstance().font;
    }

    @Override
    public double scale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0, y0, x1, y1, color);
    }

    @Override
    public void text(Text text, int x, int y, int color) {
        graphics.drawString(font(), translate(text), x, y, color);
    }

    /**
     * Draw a text, the end is replaced with dots if there is not enough space
     */
    @Override
    public void shortText(Text text, int x, int y, int maxWidth, int color) {
        Component translated = translate(text);
        if (font().width(translated) <= maxWidth) {
            graphics.drawString(font(), translated, x, y, color);
            return;
        }
        String shortened = font().plainSubstrByWidth(translated.getString(), maxWidth - font().width(ELLIPSIS));
        graphics.drawString(font(), shortened + ELLIPSIS, x, y, color);
    }

    @Override
    public void centeredText(Text text, int x, int y, int color) {
        graphics.drawCenteredString(font(), translate(text), x, y, color);
    }

    /**
     * Draw a text that ends at a certain position
     */
    @Override
    public void rightText(Text text, int right, int y, int color) {
        Component translated = translate(text);
        graphics.drawString(font(), translated, right - font().width(translated), y, color);
    }

    @Override
    public void tooltip(List<Text> lines, int x, int y) {
        graphics.renderTooltip(font(), lines.stream().flatMap(line -> font().split(translate(line), TOOLTIP_WIDTH).stream()).toList(), x, y);
    }

    @Override
    public void block(String id, int x, int y) {
        BlockLook look = BlockLook.of(id);
        int color = look.color();
        graphics.blit(x, y, 0, 16, 16, look.sprite(), (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
    }

    /**
     * Draw an item, an ID that does not exist becomes air
     */
    @Override
    public void item(String id, int x, int y) {
        graphics.renderFakeItem(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))), x, y);
    }

    @Override
    public void image(AtlasTexture texture, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        // Everything before this has to be drawn first
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        PageTexture page = (PageTexture) texture;
        page.setSmooth(Config.client().smoothCloseUp);
        RenderSystem.setShaderTexture(0, page.location(false));
        Matrix4f pose = graphics.pose().last().pose();
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(pose, (float) x0, (float) y0, 0).setUv(u0, v0);
        builder.addVertex(pose, (float) x0, (float) y1, 0).setUv(u0, v1);
        builder.addVertex(pose, (float) x1, (float) y1, 0).setUv(u1, v1);
        builder.addVertex(pose, (float) x1, (float) y0, 0).setUv(u1, v0);
        BufferUploader.drawWithShader(builder.buildOrThrow());
        RenderSystem.disableBlend();
    }
}
