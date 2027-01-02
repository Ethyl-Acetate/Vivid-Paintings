// `Coloring.java`: Changes the colors of an image without touching its file
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

/**
 * Only has an effect on the image, not on the frame or the background.
 * <br>All three values together are a single color that every pixel is multiplied with, so no shader is needed
 * @param brightness From 0 for black to 100 for the original brightness
 * @param tint       The color of the glass in front of the image as `0xRRGGBB`, white changes nothing
 * @param opacity    How much of the background is hidden, 100 hides everything
 */
public record Coloring(int brightness, int tint, int opacity) {
    // The original brightness, it can not get any brighter
    public static final int MAX_BRIGHTNESS = 100;

    // An image that can not be seen at all would only be confusing
    public static final int MIN_OPACITY = 10;

    public static final int MAX_OPACITY = 100;

    // The color that changes nothing
    public static final int NO_TINT = 0xFFFFFF;

    // The image looks like its file
    public static final Coloring DEFAULT = new Coloring(MAX_BRIGHTNESS, NO_TINT, MAX_OPACITY);

    public static final Schema<Coloring> SCHEMA = Schema.<Coloring>builder()
            .add("Brightness", Type.integer(0, MAX_BRIGHTNESS), DEFAULT.brightness, Coloring::brightness)
            .add("Tint", Type.integer(0, 0xFFFFFF), DEFAULT.tint, Coloring::tint)
            .add("Opacity", Type.integer(MIN_OPACITY, MAX_OPACITY), DEFAULT.opacity, Coloring::opacity)
            .build(v -> new Coloring(v.next(), v.next(), v.next()));

    public Coloring withBrightness(int value) {
        return new Coloring(value, tint, opacity);
    }

    public Coloring withTint(int value) {
        return new Coloring(brightness, value, opacity);
    }

    public Coloring withOpacity(int value) {
        return new Coloring(brightness, tint, value);
    }

    /**
     * Check whether something behind the image shines through
     */
    public boolean isTranslucent() {
        return opacity < MAX_OPACITY;
    }

    /**
     * Get the color that every pixel of the image has to be multiplied with
     * @return the color as `0xAARRGGBB`
     */
    public int color() {
        int alpha = Math.round(opacity * 255 / (float) MAX_OPACITY);
        return alpha << 24 | scaled(tint >> 16 & 0xFF) << 16 | scaled(tint >> 8 & 0xFF) << 8 | scaled(tint & 0xFF);
    }

    /**
     * Helper to apply the brightness to one of the three parts of the color
     */
    private int scaled(int value) {
        return Math.round(value * brightness / (float) MAX_BRIGHTNESS);
    }

    /**
     * Read a color that was typed by a player
     * @param text The color as `#RRGGBB`, the first character can be missing
     * @return     the color, -1 if it is not valid
     */
    public static int parseTint(String text) {
        String digits = text.trim();
        if (digits.startsWith("#")) {
            digits = digits.substring(1);
        }
        return digits.matches("[0-9a-fA-F]{6}") ? Integer.parseInt(digits, 16) : -1;
    }

    /**
     * Write a color the same way as `parseTint` reads it
     */
    public static String formatTint(int color) {
        return String.format("#%06X", color);
    }
}
