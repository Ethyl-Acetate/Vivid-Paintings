// `MenuHost.java`: Creates the widgets of a menu, each Minecraft version uses its own vanilla widgets
package com.vividpaintings.client.gui;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public interface MenuHost {
    /**
     * A widget that was added to the menu
     */
    interface Control {
        Control setEnabled(boolean enabled);

        Control setLabel(Text label);

        /**
         * Set the text that is shown while the mouse is over the widget
         */
        Control setHint(Text hint);
    }

    /**
     * Draws a button that does not look like the ones of Minecraft
     */
    interface ButtonPainter {
        void draw(Canvas canvas, boolean hovered);
    }

    /**
     * Get the height of a checkbox including some space around it, as it is not the same in each Minecraft version
     */
    int checkboxHeight();

    /**
     * Add a button, all buttons have a height of 20
     */
    Control button(int x, int y, int width, Text label, Runnable onClick);

    /**
     * Add a box for a single line of text
     * @param placeholder Shown while it is empty
     */
    Control textBox(int x, int y, int width, int height, Text placeholder, int maxLength, String value, Consumer<String> onChange);

    /**
     * Add a slider for whole numbers, it has the same height as a button
     * @param label    Creates the text for a number
     * @param onChange Only called when the number really changes
     */
    Control slider(int x, int y, int width, int min, int max, int value, IntFunction<Text> label, IntConsumer onChange);

    Control checkbox(int x, int y, Text label, boolean value, Consumer<Boolean> onChange);

    Control customButton(int x, int y, int width, int height, Text label, ButtonPainter painter, Runnable onClick);

    /**
     * Create all widgets again, as most of them depend on things that can change.
     * If the player is typing, this must not interrupt them
     */
    void rebuild();

    /**
     * Open the file dialog of the operating system
     * @param patterns The files to show, such as `*.png`
     * @param folder   The folder that is opened first, null if the operating system decides
     * @param onChosen Called on the main thread with the paths of one or more files, but not if nothing was selected
     */
    void chooseFiles(Text title, String[] patterns, Path folder, Consumer<List<String>> onChosen);
}
