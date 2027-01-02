// `PaintingTooltip.java`: The part of an item's tooltip that shows the image of a painting
package com.vividpaintings.client.gui;

import com.vividpaintings.client.MuteList;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.Slide;

public final class PaintingTooltip {
    // The longest side of the image
    private static final int SIZE = 72;

    // Space below the image, so it does not touch the next line of text
    private static final int SPACE = 3;

    private PaintingTooltip() {
    }

    /**
     * Check whether there is an image to show. Muted images are not even downloaded, as nothing ever asks for them
     */
    public static boolean isVisible(PaintingData data) {
        return !data.artwork().isBlank() && !MuteList.get().isMuted(data.slide(0));
    }

    /**
     * Helper to get the scale where the longer side fits
     */
    private static double scale(PaintingData data) {
        return Math.min(1, (double) SIZE / Math.max(data.artwork().width(), data.artwork().height()));
    }

    /**
     * Get the width of the image
     */
    public static int width(PaintingData data) {
        return Math.max(1, (int) Math.round(data.artwork().width() * scale(data)));
    }

    /**
     * Get the height of the image including the space below it
     */
    public static int height(PaintingData data) {
        return Math.max(1, (int) Math.round(data.artwork().height() * scale(data))) + SPACE;
    }

    /**
     * Draw the first image of the painting
     */
    public static void draw(Canvas canvas, PaintingData data, int x, int y) {
        Slide slide = data.slide(0);
        ImageView.drawSlide(canvas, slide, x, y, width(data), height(data) - SPACE);
    }
}
