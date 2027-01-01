// `StyleScreen.java`: Changes size and frame of a painting, which stays visible next to the menu
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.Artwork;
import com.vividpaintings.Platform;
import com.vividpaintings.client.render.PaintingRenderer;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.block.Block;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.registry.Registry;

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
        super.init();

        int inner = PANEL - 2 * MARGIN;
        int y = 24;

        // 1. The size, images keep their shape so they only have one slider
        if (artwork.isBlank()) {
            addButton(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.width(), v -> text("width", v), v -> resize(v, style.height())));
            y += 24;
            addButton(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.height(), v -> text("height", v), v -> resize(style.width(), v)));
        } else {
            addButton(new StepSlider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, Math.max(style.width(), style.height()), v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                return text("size", blocks[0], blocks[1]);
            }, v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                resize(blocks[0], blocks[1]);
            }));
        }
        y += 24;

        // 2. Switches
        Toggle glowing = addButton(new Toggle(MARGIN, y, font, text("glowing"), style.glowing(),
                value -> apply(new PaintingStyle(style.width(), style.height(), style.frame(), value, style.flat()))));
        setTooltip(glowing, text("glowing_hint"));
        y += 22;
        Toggle flat = addButton(new Toggle(MARGIN, y, font, text("flat"), style.flat(), value -> {
            apply(new PaintingStyle(style.width(), style.height(), style.frame(), style.glowing(), value));
            rebuildWidgets();
        }));
        setTooltip(flat, text("flat_hint"));
        frameLabelY = y + 26;
        y += 38;

        // 3. The frames, the first one is no frame at all
        for (int i = 0; i <= PaintingStyle.FRAMES.size(); i++) {
            String frame = i == 0 ? "" : PaintingStyle.FRAMES.get(i - 1);
            Button button = addButton(new FrameButton(MARGIN + i % COLUMNS * CELL, y + i / COLUMNS * CELL, frame));
            button.active = !style.flat();
            setTooltip(button, button.getMessage());
        }

        addButton(new Button(MARGIN, height - 28, inner / 2 - 2, 20, text("gallery"), button -> minecraft.setScreen(new GalleryScreen(painting))));
        addButton(new Button(MARGIN + inner / 2 + 2, height - 28, inner / 2 - 2, 20, text("done"), button -> onClose()));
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
    public void renderBackground(MatrixStack poses) {
        fill(poses, 0, 0, PANEL, height, 0xC0101010);
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        super.render(poses, mouseX, mouseY, partialTick);
        drawString(poses, font, title, MARGIN, 10, WHITE);
        drawString(poses, font, text("frame"), MARGIN, frameLabelY, style.flat() ? GRAY : WHITE);
        renderTooltips(poses, mouseX, mouseY);
    }

    /**
     * A button that shows the block a frame is made of
     */
    private final class FrameButton extends Button {
        private final String frame;

        private FrameButton(int x, int y, String frame) {
            super(x, y, CELL - 1, CELL - 1, text("no_frame"), button -> apply(new PaintingStyle(style.width(), style.height(), frame, style.glowing(), style.flat())));
            this.frame = frame;
            if (!frame.isEmpty()) {
                setMessage(block().getName());
            }
        }

        private Block block() {
            return Registry.BLOCK.get(new ResourceLocation(frame));
        }

        @Override
        public void renderButton(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
            boolean selected = frame.equals(style.frame());
            fill(poses, x, y, x + width, y + height, selected ? 0xFFFFFFFF : isHovered() ? 0xFFAAAAAA : 0xFF303030);
            if (frame.isEmpty()) {
                fill(poses, x + 1, y + 1, x + width - 1, y + height - 1, 0xFF101010);
                drawCenteredString(poses, font, "x", x + width / 2, y + 5, GRAY);
            } else {
                minecraft.getTextureManager().bind(PlayerContainer.BLOCK_ATLAS);
                RenderSystem.color4f(1, 1, 1, 1);
                blit(poses, x + 1, y + 1, 0, 16, 16, PaintingRenderer.sprite(block()));
            }
            if (!active) {
                fill(poses, x, y, x + width, y + height, 0xA0101010);
            }
        }
    }
}
