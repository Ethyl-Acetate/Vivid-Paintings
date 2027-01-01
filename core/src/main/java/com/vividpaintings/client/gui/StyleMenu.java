// `StyleMenu.java`: Changes size and frame of a painting, which stays visible next to the menu
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class StyleMenu extends Menu {
    private static final int PANEL = 170;
    private static final int MARGIN = 8;

    // Size and distance of the frame buttons
    private static final int CELL = 19;
    private static final int COLUMNS = 8;

    // Ticks between two changes that are sent, a slider creates many more while it is moved
    private static final int SEND_INTERVAL = 2;

    private final Artwork artwork;
    private PaintingStyle style;
    private int frameLabelY;
    private boolean unsent;
    private int sendTimer;

    /**
     * Constructor
     * <br>Image and style are passed separately, as the changes of the server have not arrived at the painting yet
     */
    public StyleMenu(ClientPainting painting, Artwork artwork, PaintingStyle style) {
        super(Text.of("style"), painting);
        this.artwork = artwork;
        this.style = style;
    }

    @Override
    protected void build() {
        int inner = PANEL - 2 * MARGIN;
        int y = 24;

        // 1. The size, images keep their shape so they only have one slider
        if (artwork.isBlank()) {
            host.slider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.width(), v -> Text.of("width", v), v -> apply(style.withSize(v, style.height())));
            y += 24;
            host.slider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, style.height(), v -> Text.of("height", v), v -> apply(style.withSize(style.width(), v)));
        } else {
            host.slider(MARGIN, y, inner, 1, PaintingStyle.MAX_SIZE, Math.max(style.width(), style.height()), v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                return Text.of("size", blocks[0], blocks[1]);
            }, v -> {
                int[] blocks = PaintingStyle.fitBlocks(artwork.width(), artwork.height(), v);
                apply(style.withSize(blocks[0], blocks[1]));
            });
        }
        y += 24;

        // 2. Switches
        host.checkbox(MARGIN, y, Text.of("glowing"), style.glow() != PaintingStyle.Glow.OFF,
                value -> apply(style.withGlow(value ? PaintingStyle.Glow.IMAGE : PaintingStyle.Glow.OFF))).setHint(Text.of("glowing_hint"));
        y += host.checkboxHeight() + 2;
        host.checkbox(MARGIN, y, Text.of("flat"), style.flat(), value -> {
            apply(style.withFlat(value));
            // The frame buttons depend on this
            host.rebuild();
        }).setHint(Text.of("flat_hint"));
        frameLabelY = y + 26;
        y += 38;

        // 3. The frames, the first one is no frame at all
        List<String> frames = new ArrayList<>(List.of(""));
        for (String frame : PaintingStyle.FRAMES) {
            if (PaintingClient.platform().hasBlock(frame)) {
                frames.add(frame);
            }
        }
        for (int i = 0; i < frames.size(); i++) {
            addFrameButton(MARGIN + i % COLUMNS * CELL, y + i / COLUMNS * CELL, frames.get(i));
        }

        host.button(MARGIN, height - 28, inner / 2 - 2, Text.of("gallery"), super::close);
        host.button(MARGIN + inner / 2 + 2, height - 28, inner / 2 - 2, Text.of("done"), this::close);
    }

    /**
     * A helper function to add a button that shows the block a frame is made of
     * @param frame The ID of the block, empty for no frame
     */
    private void addFrameButton(int x, int y, String frame) {
        int size = CELL - 1;
        Text name = frame.isEmpty() ? Text.of("no_frame") : PaintingClient.platform().blockName(frame);
        host.customButton(x, y, size, size, name, (canvas, hovered) -> {
            boolean selected = frame.equals(style.frame());
            canvas.fill(x, y, x + size, y + size, selected ? 0xFFFFFFFF : hovered ? 0xFFAAAAAA : 0xFF303030);
            if (frame.isEmpty()) {
                canvas.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF101010);
                canvas.centeredText(Text.literal("x"), x + size / 2, y + 5, Text.GRAY);
            } else {
                canvas.block(frame, x + 1, y + 1);
            }
            if (style.flat()) {
                canvas.fill(x, y, x + size, y + size, 0xA0101010);
            }
        }, () -> apply(style.withFrame(frame))).setHint(name).setEnabled(!style.flat());
    }

    private void apply(PaintingStyle newStyle) {
        style = newStyle;
        unsent = true;
        send();
    }

    /**
     * A helper function to send the newest style, unless the last one was sent just before
     */
    private void send() {
        if (!unsent || sendTimer > 0) return;

        unsent = false;
        sendTimer = SEND_INTERVAL;
        PaintingClient.send(new Packets.EditPainting(painting.entityId(), Optional.empty(), style));
    }

    @Override
    public void tick() {
        super.tick();
        if (sendTimer > 0) {
            sendTimer--;
        }
        send();
    }

    /**
     * Goes back to the game, as the painting is already visible
     */
    @Override
    public void close() {
        open(null);
    }

    @Override
    public void closed() {
        // Do not lose the last change
        sendTimer = 0;
        send();
    }

    /**
     * Only darken the area of the menu, so the painting stays visible
     */
    @Override
    public int panelWidth() {
        return PANEL;
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.text(title(), MARGIN, 10, Text.WHITE);
        canvas.text(Text.of("frame"), MARGIN, frameLabelY, style.flat() ? Text.GRAY : Text.WHITE);
    }
}
