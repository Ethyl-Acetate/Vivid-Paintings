// `StyleMenu.java`: Changes how a painting looks, which stays visible next to the menu
package com.vividpaintings.client.gui;

import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public class StyleMenu extends Menu {
    // The menu has to fit on a screen with a height of 240, which is the smallest one of Minecraft
    static final int PANEL = 186;
    static final int MARGIN = 8;
    static final int INNER = PANEL - 2 * MARGIN;

    // Two widgets next to each other
    static final int HALF = INNER / 2 - 1;
    static final int SECOND = MARGIN + INNER - HALF;

    // Width of three buttons next to each other
    private static final int THIRD = (INNER - 4) / 3;

    private static final int ROW = 22;

    // Width of the button that locks the painting
    private static final int LOCK = 48;

    // The side length of the preview of a block
    private static final int ICON = 16;

    // The upgrades are shown next to the title, each one is as wide as its icon and some space
    private static final int UPGRADES_Y = 2;
    private static final int UPGRADE_SPACING = ICON + 2;

    // Ticks between two checks whether blocks were placed in front of the painting
    private static final int CHECK_INTERVAL = 10;

    // The color of the label of a disabled checkbox
    private static final int DISABLED = 0xFF707070;

    private final StyleEditor editor;
    private MenuHost.Control resetButton;
    private Obstruction obstruction = Obstruction.NONE;
    private int checkTimer;
    private int blocksY; // Where the buttons for frame and background are

    public StyleMenu(StyleEditor editor) {
        super(Text.of("style"), editor.painting());
        this.editor = editor;
    }

    @Override
    protected void build() {
        PaintingStyle style = editor.style();
        Artwork artwork = editor.artwork();
        obstruction = painting.obstruction();

        // 1. The size, there is only one slider if the painting has the shape of the image
        int y = 20;
        if (artwork.isBlank() || style.alignment() != PaintingStyle.Alignment.FIT) {
            host.slider(MARGIN, y, HALF, 1, PaintingStyle.MAX_SIZE, style.width(), v -> Text.of("width", v),
                    v -> apply(editor.style().withSize(v, editor.style().height())));
            host.slider(SECOND, y, HALF, 1, PaintingStyle.MAX_SIZE, style.height(), v -> Text.of("height", v),
                    v -> apply(editor.style().withSize(editor.style().width(), v)));
        } else {
            host.slider(MARGIN, y, INNER, 1, PaintingStyle.MAX_SIZE, Math.max(style.width(), style.height()), v -> {
                PaintingStyle fitted = editor.style().fittedTo(editor.artwork(), v);
                return Text.of("size", fitted.width(), fitted.height());
            }, v -> apply(editor.style().fittedTo(editor.artwork(), v)));
        }

        // 2. How the image is placed, this makes no difference without an image
        y += ROW;
        boolean crops = style.alignment() == PaintingStyle.Alignment.CROP && !artwork.isBlank();
        choice(MARGIN, y, crops ? HALF : INNER, "alignment", PaintingStyle.Alignment.values(), PaintingStyle::alignment, value -> {
            PaintingStyle changed = editor.style().withAlignment(value);
            // The painting gets the shape of the image again
            boolean fit = value == PaintingStyle.Alignment.FIT;
            return fit ? changed.fittedTo(editor.artwork(), Math.max(changed.width(), changed.height())) : changed;
        }).setEnabled(!artwork.isBlank());
        if (crops) {
            host.button(SECOND, y, HALF, Text.of("crop"), () -> open(new CropMenu(editor))).setHint(Text.of("crop_hint"));
        }
        y += ROW;
        // The angle is not shown, as it would seem to go backwards if the image is mirrored
        host.button(MARGIN, y, HALF, Text.of("rotation"), () -> {
            apply(editor.style().turned());
            // The size can be different now
            host.rebuild();
        }).setHint(Text.of("rotation_hint")).setEnabled(!artwork.isBlank());
        choice(SECOND, y, HALF, "mirror", PaintingStyle.Mirroring.values(), PaintingStyle::mirror, value -> editor.style().withMirror(value))
                .setEnabled(!artwork.isBlank());

        // 3. The position
        y += ROW;
        addArrow(0, y, "\u2190", -1, 0);
        addArrow(1, y, "\u2192", 1, 0);
        addArrow(2, y, "\u2191", 0, 1);
        addArrow(3, y, "\u2193", 0, -1);
        int resetX = MARGIN + 4 * ROW;
        resetButton = host.button(resetX, y, MARGIN + INNER - resetX, Text.of("offset", 0, 0), () -> move(-editor.stepsX(), -editor.stepsY()))
                .setHint(Text.of("offset_hint"));
        updatePosition();

        // 4. Frame and background, each with a picture of the block next to its button
        y += ROW;
        blocksY = y;
        host.button(MARGIN, y, HALF - ICON - 4, Text.of("frame"), () -> open(new BlockMenu(editor, false))).setEnabled(!style.flat());
        host.button(SECOND, y, HALF - ICON - 4, Text.of("background"), () -> open(new BlockMenu(editor, true)))
                .setHint(Text.of("background_hint")).setEnabled(!style.flat());

        // 5. Everything else
        y += ROW;
        choice(MARGIN, y, HALF, "filter", PaintingStyle.Filter.values(), PaintingStyle::filter, value -> editor.style().withFilter(value));
        host.button(SECOND, y, HALF, Text.of("coloring"), () -> open(new ColorMenu(editor))).setHint(Text.of("coloring_hint")).setEnabled(!artwork.isBlank());
        y += ROW;
        boolean canGlow = painting.state().data().has(PaintingData.Upgrade.GLOWING);
        host.checkbox(MARGIN, y, checkboxLabel("glowing", canGlow), style.glow() != PaintingStyle.Glow.OFF,
                value -> apply(editor.style().withGlow(value ? PaintingStyle.Glow.IMAGE : PaintingStyle.Glow.OFF)))
                .setHint(Text.of(canGlow ? "glowing_hint" : "glowing_locked_hint")).setEnabled(canGlow);
        host.checkbox(SECOND, y, Text.of("flat"), style.flat(), value -> {
            apply(editor.style().withFlat(value));
            // Other widgets depend on this
            host.rebuild();
        }).setHint(Text.of("flat_hint"));
        y += host.checkboxHeight() + 1;
        boolean openBack = style.hasOpenBack();
        host.checkbox(MARGIN, y, checkboxLabel("two_sided", openBack), style.twoSided(), value -> apply(editor.style().withTwoSided(value)))
                .setHint(Text.of("two_sided_hint")).setEnabled(openBack);
        host.button(MARGIN + INNER - LOCK, y, LOCK, Text.of("lock"), () -> {
            editor.lock();
            close();
        }).setHint(Text.of("lock_hint"));

        // 6. Other menus
        boolean canSlide = painting.state().data().has(PaintingData.Upgrade.SLIDESHOW);
        host.button(MARGIN, height - 24, THIRD, Text.of("gallery"), super::close);
        host.button(MARGIN + THIRD + 2, height - 24, THIRD, Text.of("slides"), () -> open(new SlideMenu(editor)))
                .setHint(Text.of(!canSlide ? "slides_locked_hint" : artwork.isBlank() ? "slides_blank_hint" : "slides_hint")).setEnabled(canSlide && !artwork.isBlank());
        host.button(MARGIN + INNER - THIRD, height - 24, THIRD, Text.of("done"), this::close);
    }

    /**
     * A helper function to get the label of a checkbox
     * <br>Disabled checkboxes of Minecraft look like all others, so their label has to show it
     */
    static Text checkboxLabel(String key, boolean enabled) {
        return enabled ? Text.of(key) : Text.of(key).colored(DISABLED);
    }

    /**
     * A helper function to add a button that goes to the next option with each click
     * @param key    The name of the button, the names of the options start with it
     * @param getter Gets the current option
     * @param change Creates the style with another option
     */
    private <E extends Enum<E>> MenuHost.Control choice(int x, int y, int width, String key, E[] options, Function<PaintingStyle, E> getter,
                                                        Function<E, PaintingStyle> change) {
        String option = key + "." + getter.apply(editor.style()).name().toLowerCase(Locale.ROOT);
        return host.button(x, y, width, Text.of(option), () -> {
            int next = (getter.apply(editor.style()).ordinal() + 1) % options.length;
            apply(change.apply(options[next]));
            host.rebuild();
        }).setHint(Text.of(key + "_hint"));
    }

    private void addArrow(int column, int y, String label, int stepsX, int stepsY) {
        host.button(MARGIN + column * ROW, y, ROW - 2, Text.literal(label), () -> move(stepsX, stepsY)).setHint(Text.of("move_hint"));
    }

    private void apply(PaintingStyle style) {
        editor.apply(style);
        updatePosition();
    }

    private void move(int x, int y) {
        editor.move(x, y);
        updatePosition();
    }

    /**
     * Helper to update the button that shows the position
     */
    private void updatePosition() {
        resetButton.setLabel(Text.of("offset", editor.stepsX(), editor.stepsY()));
        resetButton.setEnabled(editor.stepsX() != 0 || editor.stepsY() != 0);
    }

    @Override
    public void edited(Packets.PaintingEdited result) {
        if (editor.receive(result)) {
            // Show what the painting really looks like
            host.rebuild();
        } else {
            updatePosition();
        }
    }

    @Override
    public void tick() {
        super.tick();
        editor.tick();
        if (checkTimer++ >= CHECK_INTERVAL) {
            checkTimer = 0;
            obstruction = painting.obstruction();
        }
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
        editor.finish();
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
        canvas.text(title(), MARGIN, 7, Text.WHITE);

        // 1. The blocks that are used at the moment
        PaintingStyle style = editor.style();
        BlockMenu.drawOption(canvas, style.frame(), MARGIN + HALF - ICON - 1, blocksY + 2, !style.flat());
        BlockMenu.drawOption(canvas, style.background(), SECOND + HALF - ICON - 1, blocksY + 2, !style.flat());

        // 2. Blocks that were placed in front of the painting
        if (obstruction == Obstruction.FULL) {
            canvas.text(Text.of("hidden_by_blocks"), MARGIN, height - 36, Text.RED);
        } else if (obstruction == Obstruction.PARTIAL) {
            canvas.text(Text.of("covered_by_blocks"), MARGIN, height - 36, Text.GRAY);
        }

        // 3. The upgrades, this is the last step as the tooltip has to cover everything else
        drawUpgrades(canvas, mouseX, mouseY);
    }

    /**
     * A helper function to show the upgrades of the painting in the upper right corner
     */
    private void drawUpgrades(Canvas canvas, int mouseX, int mouseY) {
        // 1. Draw them next to each other, always in the same order
        PaintingData.Upgrade hovered = null;
        PaintingData.Upgrade[] upgrades = Arrays.stream(PaintingData.Upgrade.values()).filter(painting.state().data()::has)
                .toArray(PaintingData.Upgrade[]::new);
        int x = MARGIN + INNER - upgrades.length * UPGRADE_SPACING;
        for (PaintingData.Upgrade upgrade : upgrades) {
            canvas.item(material(upgrade), x, UPGRADES_Y);
            if (mouseX >= x && mouseX < x + UPGRADE_SPACING && mouseY >= UPGRADES_Y && mouseY < UPGRADES_Y + ICON) {
                hovered = upgrade;
            }
            x += UPGRADE_SPACING;
        }

        // 2. Explain the one below the mouse. Tooltips start above their position, so the mouse itself is too close to the edge of the screen
        if (hovered != null) {
            String name = hovered.name().toLowerCase(Locale.ROOT);
            canvas.tooltip(List.of(Text.of("upgrade." + name), Text.of("upgrade_hint." + name).colored(Text.GRAY)), mouseX, UPGRADES_Y + ICON);
        }
    }

    /**
     * Helper to get the item that stands for an upgrade, which is the one it is crafted with
     */
    private static String material(PaintingData.Upgrade upgrade) {
        return switch (upgrade) {
            case STURDY -> "minecraft:iron_ingot";
            case GLOWING -> "minecraft:glowstone_dust";
            case SLIDESHOW -> "minecraft:redstone_torch";
        };
    }
}
