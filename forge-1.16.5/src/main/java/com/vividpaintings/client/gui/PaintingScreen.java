// `PaintingScreen.java`: Shared parts of all menus of a painting
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.gui.widget.Widget;
import net.minecraft.util.text.Color;
import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

public abstract class PaintingScreen extends Screen {
    protected static final int WHITE = 0xFFFFFFFF;
    protected static final int GRAY = 0xFFAAAAAA;
    protected static final int RED = 0xFFFF6060;

    // Longer texts are split into several lines
    private static final int TOOLTIP_WIDTH = 170;

    protected final PaintingEntity painting;

    // Widgets have no tooltips in this Minecraft version, so we draw them ourselves
    private final Map<Widget, ITextComponent> tooltips = new IdentityHashMap<>();

    protected PaintingScreen(ITextComponent title, PaintingEntity painting) {
        super(title);
        this.painting = painting;
    }

    /**
     * Helper to create a translated text of this mod
     */
    protected static IFormattableTextComponent text(String key, Object... arguments) {
        return new TranslationTextComponent("vividpaintings.gui." + key, arguments);
    }

    /**
     * Helper to change the color of a text
     */
    protected static ITextComponent colored(IFormattableTextComponent text, int color) {
        return text.withStyle(style -> style.withColor(Color.fromRgb(color & 0xFFFFFF)));
    }

    protected void setTooltip(Widget widget, ITextComponent text) {
        tooltips.put(widget, text);
    }

    /**
     * Draw the tooltip of the widget below the mouse, has to be called last so nothing covers it
     */
    protected void renderTooltips(MatrixStack poses, int mouseX, int mouseY) {
        for (Widget widget : buttons) {
            ITextComponent text = tooltips.get(widget);
            boolean hovered = mouseX >= widget.x && mouseY >= widget.y &&
                              mouseX < widget.x + widget.getWidth() && mouseY < widget.y + widget.getHeight();
            if (text != null && hovered) {
                renderTooltip(poses, font.split(text, TOOLTIP_WIDTH), mouseX, mouseY);
            }
        }
    }

    /**
     * Create all widgets again, as most of them depend on things that can change
     */
    protected void rebuildWidgets() {
        tooltips.clear();
        init(minecraft, width, height);
    }

    /**
     * Keep holding down a key working in text boxes, Minecraft turns it off by default
     */
    @Override
    protected void init() {
        minecraft.keyboardHandler.setSendRepeatsToGui(true);
    }

    @Override
    public void removed() {
        minecraft.keyboardHandler.setSendRepeatsToGui(false);
    }

    /**
     * Close the menu if someone else removed the painting
     */
    @Override
    public void tick() {
        // Let the cursors blink
        for (Widget widget : buttons) {
            if (widget instanceof TextFieldWidget box) {
                box.tick();
            }
        }
        if (painting.removed) {
            onClose();
        }
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        renderBackground(poses);
        super.render(poses, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Show a picture of the gallery on the painting, in the size suggested by its owner
     */
    protected void use(GalleryEntry entry) {
        PaintingStyle style = painting.getStyle().withSize(entry.width(), entry.height());
        Platform.get().sendToServer(new Payloads.EditPainting(painting.getId(), Optional.of(entry.id()), style));
        minecraft.setScreen(new StyleScreen(painting, entry.artwork(), style));
    }
}
