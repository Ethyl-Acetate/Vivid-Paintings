// `GameCanvas.java`: Draws the things of a menu that are not widgets
package com.vividpaintings.client.gui;

import com.vividpaintings.client.BlockLook;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.IIcon;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

public record GameCanvas(MenuScreen screen) implements Canvas {
    /**
     * Translate a text, colors are not supported by the prototype yet
     */
    public static String translate(Text text) {
        // Each line of a language file is its own text, so new lines are written like in Java
        return text.translated() ? I18n.format(text.value(), text.arguments().toArray()).replace("\\n", "\n") : text.value();
    }

    private static FontRenderer font() {
        return Minecraft.getMinecraft().fontRenderer;
    }

    @Override
    public double scale() {
        Minecraft minecraft = Minecraft.getMinecraft();
        return new ScaledResolution(minecraft, minecraft.displayWidth, minecraft.displayHeight).getScaleFactor();
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int color) {
        Gui.drawRect(x0, y0, x1, y1, color);
    }

    @Override
    public void text(Text text, int x, int y, int color) {
        font().drawStringWithShadow(translate(text), x, y, color);
    }

    @Override
    public void centeredText(Text text, int x, int y, int color) {
        String translated = translate(text);
        font().drawStringWithShadow(translated, x - font().getStringWidth(translated) / 2, y, color);
    }

    @Override
    public void tooltip(List<Text> lines, int x, int y) {
        List<String> translated = new ArrayList<>();
        lines.forEach(line -> translated.add(translate(line)));
        screen.drawHint(translated, x, y);
    }

    @Override
    public void block(String id, int x, int y) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        BlockLook look = BlockLook.of(id);
        IIcon icon = look.icon();
        quad(look.color(), x, y, x + 16, y + 16, icon.getMinU(), icon.getMinV(), icon.getMaxU(), icon.getMaxV());
    }

    @Override
    public void image(AtlasTexture texture, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        ((PageTexture) texture).bind(true);
        quad(0xFFFFFF, x0, y0, x1, y1, u0, v0, u1, v1);
    }

    private static void quad(int color, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
        // Other code leaves these settings in any state
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.setColorOpaque_I(color);
        tessellator.addVertexWithUV(x0, y1, 0, u0, v1);
        tessellator.addVertexWithUV(x1, y1, 0, u1, v1);
        tessellator.addVertexWithUV(x1, y0, 0, u1, v0);
        tessellator.addVertexWithUV(x0, y0, 0, u0, v0);
        tessellator.draw();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1, 1, 1, 1);
    }
}
