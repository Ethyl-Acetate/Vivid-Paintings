// `GameCanvas.java`: Draws the things of a menu that are not widgets
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.util.math.vector.Matrix4f;
import net.minecraft.util.text.Color;
import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.stream.Collectors;

record GameCanvas(Screen screen, MatrixStack poses) implements Canvas {
    /**
     * Translate a text
     */
    static ITextComponent translate(Text text) {
        IFormattableTextComponent component = text.translated() ? new TranslationTextComponent(text.value(), text.arguments().toArray()) :
                new StringTextComponent(text.value());
        // White is the default everywhere, and disabled buttons can only turn gray if there is no color
        return text.color() == Text.WHITE ? component : component.withStyle(style -> style.withColor(Color.fromRgb(text.color() & 0xFFFFFF)));
    }

    private static FontRenderer font() {
        return Minecraft.getInstance().font;
    }

    @Override
    public double scale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int color) {
        AbstractGui.fill(poses, x0, y0, x1, y1, color);
    }

    @Override
    public void text(Text text, int x, int y, int color) {
        AbstractGui.drawString(poses, font(), translate(text), x, y, color);
    }

    @Override
    public void centeredText(Text text, int x, int y, int color) {
        AbstractGui.drawCenteredString(poses, font(), translate(text), x, y, color);
    }

    @Override
    public void tooltip(List<Text> lines, int x, int y) {
        screen.renderComponentTooltip(poses, lines.stream().map(GameCanvas::translate).collect(Collectors.toList()), x, y);
    }

    @Override
    public void block(String id, int x, int y) {
        Minecraft.getInstance().getTextureManager().bind(PlayerContainer.BLOCK_ATLAS);
        RenderSystem.color4f(1, 1, 1, 1);
        AbstractGui.blit(poses, x, y, 0, 16, 16, GameClient.sprite(id));
    }

    @Override
    public void image(AtlasTexture texture, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        // Other code leaves these settings in any state
        RenderSystem.enableTexture();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.color4f(1, 1, 1, 1);
        Minecraft.getInstance().getTextureManager().bind(((PageTexture) texture).location());
        Matrix4f pose = poses.last().pose();
        BufferBuilder builder = Tessellator.getInstance().getBuilder();
        builder.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        builder.vertex(pose, (float) x0, (float) y0, 0).uv(u0, v0).endVertex();
        builder.vertex(pose, (float) x0, (float) y1, 0).uv(u0, v1).endVertex();
        builder.vertex(pose, (float) x1, (float) y1, 0).uv(u1, v1).endVertex();
        builder.vertex(pose, (float) x1, (float) y0, 0).uv(u1, v0).endVertex();
        Tessellator.getInstance().end();
        RenderSystem.disableBlend();
    }
}
