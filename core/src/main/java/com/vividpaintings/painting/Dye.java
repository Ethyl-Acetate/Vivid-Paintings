// `Dye.java`: The colors of Minecraft's dyes, offered as tints for an image
package com.vividpaintings.painting;

import java.util.Locale;

/**
 * White is missing, as it would change nearly nothing
 */
public enum Dye {
    LIGHT_GRAY(0x9D9D97),
    GRAY(0x474F52),
    BLACK(0x1D1D21),
    BROWN(0x835432),
    RED(0xB02E26),
    ORANGE(0xF9801D),
    YELLOW(0xFED83D),
    LIME(0x80C71F),
    GREEN(0x5E7C16),
    CYAN(0x169C9C),
    LIGHT_BLUE(0x3AB3DA),
    BLUE(0x3C44AA),
    PURPLE(0x8932B8),
    MAGENTA(0xC74EBD),
    PINK(0xF38BAA);

    private final int color;

    Dye(int color) {
        this.color = color;
    }

    /**
     * Get the color as `0xRRGGBB`
     */
    public int color() {
        return color;
    }

    /**
     * Get the name that Minecraft uses in its IDs
     */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
