// `StyleScreen.java`: Changes size and frame of a painting, which stays visible next to the menu
package com.vividpaintings.client.gui;

import com.vividpaintings.Artwork;
import com.vividpaintings.Platform;
import com.vividpaintings.client.render.PaintingRenderer;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

public class StyleScreen extends PaintingScreen {
    private static final int PANEL = 170;
    private static final int MARGIN = 8;

    // Size and distance of the frame buttons
    private static final int CELL = 19;
    private static final int COLUMNS = 8;

    private final Artwork artwork;
    private PaintingStyle style;
    private int frameLabelY;

    /**
     * Constructor
     * <br>Image and style are passed separately, as the changes of the server have not arrived at the painting yet
     */
    public StyleScreen(PaintingEntity painting, Artwork artwork, PaintingStyle style) {
        super(text("style"), painting);
        this.artwork = artwork;
        this.style = style;
    }

    @Override
    protected void init() {
        int inner = PANEL - 2 * MARGIN;
        int y = 24;

        // 1. The size, images keep their shape so they only have one slider
        if (artwork.isBlank()) {
            addRenderableWidget(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.width(), v -> text("width", v), v -> resize(v, style.height())));
            y += 24;
            addRenderableWidget(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.height(), v -> text("height", v), v -> resize(style.width(), v)));
        } else {
            addRenderableWidget(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, Math.max(style.width(), style.height()), v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                return text("size", blocks[0], blocks[1]);
            }, v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                resize(blocks[0], blocks[1]);
            }));
        }
        y += 24;

        // 2. Switches
        addRenderableWidget(Checkbox.builder(text("glowing"), font).pos(MARGIN, y).selected(style.glowing())
                .tooltip(Tooltip.create(text("glowing_hint")))
                .onValueChange((box, value) -> apply(new PaintingStyle(style.width(), style.height(), style.frame(), value, style.flat()))).build());
        y += 20;
        addRenderableWidget(Checkbox.builder(text("flat"), font).pos(MARGIN, y).selected(style.flat())
                .tooltip(Tooltip.create(text("flat_hint")))
                .onValueChange((box, value) -> {
                    apply(new PaintingStyle(style.width(), style.height(), style.frame(), style.glowing(), value));
                    rebuildWidgets();
                }).build());
        frameLabelY = y + 26;
        y += 38;

        // 3. The frames, the first one is no frame at all
        for (int i = 0; i <= PaintingStyle.FRAMES.size(); i++) {
            String frame = i == 0 ? "" : PaintingStyle.FRAMES.get(i - 1);
            Button button = addRenderableWidget(new FrameButton(MARGIN + i % COLUMNS * CELL, y + i / COLUMNS * CELL, frame));
            button.active = !style.flat();
        }

        addRenderableWidget(Button.builder(text("gallery"), button -> minecraft.setScreen(new GalleryScreen(painting)))
                .bounds(MARGIN, height - 28, inner / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(text("done"), button -> onClose()).bounds(MARGIN + inner / 2 + 2, height - 28, inner / 2 - 2, 20).build());
    }

    private void resize(int width, int height) {
        apply(style.withSize(width, height));
    }

    private void apply(PaintingStyle newStyle) {
        style = newStyle;
        Platform.get().sendToServer(new Payloads.EditPainting(painting.getId(), Optional.empty(), newStyle));
    }

    /**
     * Only darken the area of the menu, so the painting stays visible
     */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, PANEL, height, 0xC0101010);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, MARGIN, 10, WHITE);
        graphics.drawString(font, text("frame"), MARGIN, frameLabelY, style.flat() ? GRAY : WHITE);
    }

    /**
     * A button that shows the block a frame is made of
     */
    private final class FrameButton extends Button {
        private final String frame;

        private FrameButton(int x, int y, String frame) {
            super(x, y, CELL - 1, CELL - 1, text("no_frame"), button -> apply(new PaintingStyle(style.width(), style.height(), frame, style.glowing(), style.flat())), DEFAULT_NARRATION);
            this.frame = frame;
            if (!frame.isEmpty()) {
                setMessage(BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(frame)).getName());
            }
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean selected = frame.equals(style.frame());
            graphics.fill(getX(), getY(), getX() + width, getY() + height, selected ? 0xFFFFFFFF : isHovered() ? 0xFFAAAAAA : 0xFF303030);
            if (frame.isEmpty()) {
                graphics.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, 0xFF101010);
                graphics.drawCenteredString(font, "x", getX() + width / 2, getY() + 5, GRAY);
            } else {
                graphics.blit(getX() + 1, getY() + 1, 0, 16, 16,
                        PaintingRenderer.sprite(BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(frame))));
            }
            if (!active) {
                graphics.fill(getX(), getY(), getX() + width, getY() + height, 0xA0101010);
            }
        }
    }
}
