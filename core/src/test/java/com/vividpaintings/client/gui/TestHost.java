// `TestHost.java`: Remembers the widgets of a menu instead of showing them
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPlatform;
import com.vividpaintings.client.tile.AtlasTexture;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class TestHost implements MenuHost, Canvas {
    private final ClientPlatform platform;
    private final int width;
    private final int height;
    private final List<Widget> widgets = new ArrayList<>();
    private final List<String> texts = new ArrayList<>(); // Everything that was drawn last
    private Path folder; // The one where the last file dialog started, null if there was none

    /**
     * Any kind of widget
     */
    public static final class Widget implements Control {
        final int x;
        final int y;
        final int width;
        final int height;
        String label;
        boolean enabled = true;
        Runnable onClick;
        IntConsumer onSlide;
        Consumer<String> onType;
        Consumer<Boolean> onToggle;
        boolean checked;

        /**
         * Constructor
         * <br>Creates an enabled widget
         */
        private Widget(int x, int y, int width, int height, Text label) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.label = label.value();
        }

        /**
         * Enable or disable the widget
         */
        @Override
        public Control setEnabled(boolean value) {
            enabled = value;
            return this;
        }

        /**
         * Change the text
         */
        @Override
        public Control setLabel(Text value) {
            label = value.value();
            return this;
        }

        /**
         * Hints are not checked
         */
        @Override
        public Control setHint(Text hint) {
            return this;
        }

        public boolean enabled() {
            return enabled;
        }

        /**
         * Click on it
         */
        public void click() {
            if (!enabled) throw new AssertionError("The widget " + label + " is disabled");
            onClick.run();
        }

        /**
         * Move a slider
         */
        public void slide(int value) {
            if (!enabled) throw new AssertionError("The widget " + label + " is disabled");
            onSlide.accept(value);
        }

        /**
         * Click on a checkbox
         */
        public void toggle() {
            if (!enabled) throw new AssertionError("The widget " + label + " is disabled");
            checked = !checked;
            onToggle.accept(checked);
        }

        /**
         * Replace the text in a text box
         */
        public void type(String value) {
            onType.accept(value);
        }

        /**
         * Describe the widget in error messages
         */
        @Override
        public String toString() {
            return label + " at " + x + ", " + y + " with a size of " + width + "x" + height;
        }
    }

    public TestHost(ClientPlatform platform, int width, int height) {
        this.platform = platform;
        this.width = width;
        this.height = height;
    }

    public List<Widget> widgets() {
        return widgets;
    }

    /**
     * Search for a widget
     * @param label Its text without the name of the mod
     * @return      the widget if found, null if not
     */
    public Widget find(String label) {
        return widgets.stream().filter(widget -> widget.label.equals("vividpaintings.gui." + label)).findFirst().orElse(null);
    }

    /**
     * Draw the menu
     * @return all texts that are visible
     */
    public List<String> draw() {
        return draw(width / 2, height / 2);
    }

    /**
     * Draw the menu while the mouse is at a certain place
     */
    public List<String> draw(int mouseX, int mouseY) {
        texts.clear();
        platform.menu().draw(this, mouseX, mouseY);
        return texts;
    }

    /**
     * Create all widgets of the menu again
     */
    @Override
    public void rebuild() {
        widgets.clear();
        if (platform.menu() != null) {
            platform.menu().build(this, width, height);
        }
    }

    /**
     * A helper function to add a widget and remember its area
     */
    private Widget add(int x, int y, int widgetWidth, int widgetHeight, Text label) {
        Widget widget = new Widget(x, y, widgetWidth, widgetHeight, label);
        widgets.add(widget);
        return widget;
    }

    /**
     * The same height as in Minecraft 1.21.1
     */
    @Override
    public int checkboxHeight() {
        return 18;
    }

    /**
     * Add a button
     */
    @Override
    public Control button(int x, int y, int buttonWidth, Text label, Runnable onClick) {
        Widget widget = add(x, y, buttonWidth, 20, label);
        widget.onClick = onClick;
        return widget;
    }

    /**
     * Add a text box
     */
    @Override
    public Control textBox(int x, int y, int boxWidth, int boxHeight, Text placeholder, int maxLength, String value, Consumer<String> onChange) {
        Widget widget = add(x, y, boxWidth, boxHeight, placeholder);
        widget.onType = onChange;
        return widget;
    }

    /**
     * Add a slider
     */
    @Override
    public Control slider(int x, int y, int sliderWidth, int min, int max, int value, IntFunction<Text> label, IntConsumer onChange) {
        if (value < min || value > max) throw new AssertionError("The slider starts at " + value);
        Widget widget = add(x, y, sliderWidth, 20, label.apply(value));
        widget.onSlide = onChange;
        return widget;
    }

    /**
     * Add a checkbox, its text belongs to its area
     */
    @Override
    public Control checkbox(int x, int y, Text label, boolean value, Consumer<Boolean> onChange) {
        // The text needs some space as well
        Widget widget = add(x, y, 60, 17, label);
        widget.checked = value;
        widget.onToggle = onChange;
        return widget;
    }

    /**
     * Add a button that draws itself, it is drawn once to find mistakes
     */
    @Override
    public Control customButton(int x, int y, int buttonWidth, int buttonHeight, Text label, ButtonPainter painter, Runnable onClick) {
        Widget widget = add(x, y, buttonWidth, buttonHeight, label);
        widget.onClick = onClick;
        painter.draw(this, false);
        return widget;
    }

    /**
     * There is no window to choose files, only remember where it would start
     */
    @Override
    public void chooseFiles(Text title, String[] patterns, Path start, Consumer<List<String>> onChosen) {
        folder = start;
    }

    public Path folder() {
        return folder;
    }

    /**
     * Each unit of the menu is one pixel
     */
    @Override
    public double scale() {
        return 1;
    }

    /**
     * Areas are not checked
     */
    @Override
    public void fill(int x0, int y0, int x1, int y1, int color) {
    }

    /**
     * Remember the text, so the tests can check it
     */
    @Override
    public void text(Text text, int x, int y, int color) {
        texts.add(text.value());
    }

    /**
     * Remember the whole text, so the tests can check it
     */
    @Override
    public void shortText(Text text, int x, int y, int maxWidth, int color) {
        texts.add(text.value());
    }

    /**
     * Remember the text, so the tests can check it
     */
    @Override
    public void centeredText(Text text, int x, int y, int color) {
        texts.add(text.value());
    }

    /**
     * Remember the text, so the tests can check it
     */
    @Override
    public void rightText(Text text, int right, int y, int color) {
        texts.add(text.value());
    }

    /**
     * Remember all lines, so the tests can check them
     */
    @Override
    public void tooltip(List<Text> lines, int x, int y) {
        lines.forEach(line -> texts.add(line.value()));
    }

    /**
     * Blocks are not checked
     */
    @Override
    public void block(String id, int x, int y) {
    }

    /**
     * Remember the ID, so the tests can check it
     */
    @Override
    public void item(String id, int x, int y) {
        texts.add(id);
    }

    /**
     * Images are not checked
     */
    @Override
    public void image(AtlasTexture texture, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1) {
    }
}
