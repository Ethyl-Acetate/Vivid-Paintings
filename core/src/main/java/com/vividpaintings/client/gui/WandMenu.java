// `WandMenu.java`: Chooses what the painting wand does
package com.vividpaintings.client.gui;

import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.painting.Wand;

import java.util.Locale;
import java.util.function.Consumer;

public class WandMenu extends Menu {
    // The space between two buttons
    private static final int GAP = 4;

    // Height of a button and the space below it
    private static final int ROW = 24;

    // The height of everything above the buttons
    private static final int HEADER = 40;

    private final Wand.Mode current;
    private final Consumer<Wand.Mode> choose;

    /**
     * Constructor
     * @param current The mode of the wand
     * @param choose  Changes the mode of the wand
     */
    public WandMenu(Wand.Mode current, Consumer<Wand.Mode> choose) {
        super(Text.wand("menu"), null);
        this.current = current;
        this.choose = choose;
    }

    /**
     * Helper to get the width of a button
     */
    private int buttonWidth() {
        int columns = Wand.Group.values().length;
        return (Math.min(width - 20, 360) - (columns - 1) * GAP) / columns;
    }

    /**
     * Helper to get the left side of a column
     */
    private int columnX(Wand.Group group) {
        int step = buttonWidth() + GAP;
        return (width - Wand.Group.values().length * step + GAP) / 2 + group.ordinal() * step;
    }

    /**
     * Helper to get the top of the first row, the menu is a bit above the center of a large screen
     */
    private int top() {
        return HEADER + Math.max(0, height - 240) / 4;
    }

    /**
     * Add a button for each mode, each group has its own column
     */
    @Override
    protected void build() {
        int[] rows = new int[Wand.Group.values().length];
        for (Wand.Mode mode : Wand.Mode.values()) {
            Wand.Group group = mode.group();
            int y = top() + rows[group.ordinal()]++ * ROW;
            Text name = nameOf(mode);
            host.button(columnX(group), y, buttonWidth(), mode == current ? Text.wand("current", name).colored(Text.GREEN) : name, () -> {
                if (mode != current) {
                    choose.accept(mode);
                }
                close();
            }).setHint(Text.wand(mode.name().toLowerCase(Locale.ROOT) + "_hint"));
        }
        host.button(width / 2 - 50, height - 26, 100, Text.of("cancel"), this::close);
    }

    /**
     * Get the name of a mode
     */
    public static Text nameOf(Wand.Mode mode) {
        return Text.wand(mode.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Go back to the game, this menu does not belong to a painting
     */
    @Override
    public void close() {
        PaintingClient.platform().open(null);
    }

    /**
     * Draw the names of the groups, and how to change the mode in a faster way
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, top() - 30, Text.WHITE);
        for (Wand.Group group : Wand.Group.values()) {
            Text name = Text.wand("group." + group.name().toLowerCase(Locale.ROOT));
            canvas.centeredText(name, columnX(group) + buttonWidth() / 2, top() - 13, Text.GRAY);
        }
        canvas.centeredText(Text.wand("scroll_hint"), width / 2, height - 42, Text.GRAY);
    }
}
