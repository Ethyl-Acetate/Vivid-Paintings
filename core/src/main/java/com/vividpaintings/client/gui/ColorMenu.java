// `ColorMenu.java`: Changes the brightness, the tint and the opacity of an image
package com.vividpaintings.client.gui;

import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.Dye;

public class ColorMenu extends StylePage {
    private static final int COLUMNS = 8;

    // Distance between two colors, there is a gap of two pixels
    private static final int CELL = (StyleMenu.INNER + 2) / COLUMNS;

    // The size of a color including its border
    private static final int SIZE = CELL - 2;

    // Where the colors start
    private static final int TOP = 78;

    // Where the text box for other colors is
    private static final int BOX_Y = TOP + 2 * CELL + 3;

    // The longest text that describes a color
    private static final int MAX_TINT = 7;

    public ColorMenu(StyleEditor editor) {
        super(Text.of("coloring"), editor);
    }

    /**
     * Add the sliders, the colors of the dyes and the text box for any other color
     */
    @Override
    protected void build() {
        Coloring coloring = editor.style().coloring();
        // 1. Everything that is a number
        host.slider(StyleMenu.MARGIN, 20, StyleMenu.INNER, 0, Coloring.MAX_BRIGHTNESS, coloring.brightness(),
                value -> Text.of("brightness", value), value -> change(coloring().withBrightness(value))).setHint(Text.of("brightness_hint"));
        host.slider(StyleMenu.MARGIN, 42, StyleMenu.INNER, Coloring.MIN_OPACITY, Coloring.MAX_OPACITY, coloring.opacity(),
                value -> Text.of("opacity", value), value -> change(coloring().withOpacity(value))).setHint(Text.of("opacity_hint"));

        // 2. The tint, the first place is for no tint at all
        addTint(0, Coloring.NO_TINT, Text.of("no_tint"));
        for (Dye dye : Dye.values()) {
            addTint(dye.ordinal() + 1, dye.color(), Text.vanilla("color.minecraft." + dye.id()));
        }
        host.textBox(StyleMenu.MARGIN + 1, BOX_Y, StyleMenu.INNER - 2, 18, Text.literal("#RRGGBB"), MAX_TINT, Coloring.formatTint(coloring.tint()), value -> {
            int tint = Coloring.parseTint(value);
            // The player could still be typing
            if (tint >= 0 && tint != coloring().tint()) {
                change(coloring().withTint(tint));
            }
        });

        // 3. Other menus
        host.button(StyleMenu.MARGIN, height - 46, StyleMenu.INNER, Text.of("coloring_reset"), () -> {
            change(Coloring.DEFAULT);
            host.rebuild();
        });
        addExits();
    }

    private Coloring coloring() {
        return editor.style().coloring();
    }

    private void change(Coloring coloring) {
        editor.apply(editor.style().withColoring(coloring));
    }

    /**
     * A helper function to add a button that shows a color
     */
    private void addTint(int index, int tint, Text name) {
        int x = StyleMenu.MARGIN + index % COLUMNS * CELL;
        int y = TOP + index / COLUMNS * CELL;
        host.customButton(x, y, SIZE, SIZE, name, (canvas, hovered) -> {
            boolean selected = tint == coloring().tint();
            canvas.fill(x, y, x + SIZE, y + SIZE, selected ? 0xFFFFFFFF : hovered ? 0xFFAAAAAA : 0xFF303030);
            canvas.fill(x + 1, y + 1, x + SIZE - 1, y + SIZE - 1, 0xFF000000 | tint);
            if (tint == Coloring.NO_TINT) {
                canvas.centeredText(Text.literal("x"), x + SIZE / 2, y + SIZE / 2 - 4, 0xFF404040);
            }
        }, () -> {
            change(coloring().withTint(tint));
            host.rebuild();
        }).setHint(name);
    }

    /**
     * Draw the title above the colors
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        super.draw(canvas, mouseX, mouseY);
        canvas.text(Text.of("tint"), StyleMenu.MARGIN, TOP - 11, Text.GRAY);
    }
}
