// `Text.java`: A text that is shown to the player, each Minecraft version translates it in its own way
package com.vividpaintings.client.gui;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.painting.GalleryEntry;

import java.util.List;

/**
 * Describes a text
 * @param value      A translation key, or the text itself
 * @param translated Whether `value` is a translation key
 * @param arguments  Inserted into the translated text, they can also be a `Text`
 * @param color      The color as `0xAARRGGBB`, only used where a widget or a tooltip chooses no color
 */
public record Text(String value, boolean translated, List<Object> arguments, int color) {
    public static final int WHITE = 0xFFFFFFFF;
    public static final int GRAY = 0xFFAAAAAA;
    public static final int RED = 0xFFFF6060;
    public static final int YELLOW = 0xFFFFE060;

    // For everything that worked
    public static final int GREEN = 0xFF60D060;

    /**
     * Create a text of our menus
     */
    public static Text of(String key, Object... arguments) {
        return new Text(VividPaintings.MOD_ID + ".gui." + key, true, List.of(arguments), WHITE);
    }

    /**
     * Create a text about the painting wand
     */
    public static Text wand(String key, Object... arguments) {
        return new Text(VividPaintings.MOD_ID + ".wand." + key, true, List.of(arguments), WHITE);
    }

    /**
     * Create the name or the description of a setting
     */
    static Text config(String key) {
        return new Text(VividPaintings.MOD_ID + ".config." + key, true, List.of(), WHITE);
    }

    /**
     * Create the description of an error
     */
    public static Text error(String key, Object... arguments) {
        return new Text(VividPaintings.MOD_ID + ".error." + key, true, List.of(arguments), RED);
    }

    /**
     * Create a text that Minecraft already contains
     */
    public static Text vanilla(String key) {
        return new Text(key, true, List.of(), WHITE);
    }

    public static Text literal(String value) {
        return new Text(value, false, List.of(), WHITE);
    }

    /**
     * Get who uploaded a picture, this can also be the server itself
     */
    static Object uploaderOf(GalleryEntry entry) {
        return entry.isPreset() ? of("server") : entry.ownerName();
    }

    Text colored(int newColor) {
        return new Text(value, translated, arguments, newColor);
    }
}
