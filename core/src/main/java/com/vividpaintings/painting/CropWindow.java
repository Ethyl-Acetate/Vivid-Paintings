// `CropWindow.java`: Which part of an image is visible if it is larger than the painting
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

/**
 * Only used by `PaintingStyle.Alignment.CROP`. Everything is relative to the size of the image,
 * so all images of a slideshow can share the same window.
 * <br>A window that would leave the image is moved back when it is used, see `PaintingLayout`
 * @param x    The center of the window from the left to the right edge of the image, before its rotation
 * @param y    The same from the upper to the lower edge
 * @param zoom How much larger the image is than necessary to cover the painting, in percent
 */
public record CropWindow(int x, int y, int zoom) {
    // The position of the right and of the lower edge
    public static final int EDGE = 10000;

    // The largest part of the image
    public static final int MIN_ZOOM = 100;

    // The smallest part of the image
    public static final int MAX_ZOOM = 1000;

    // The center of the image, as large as possible
    public static final CropWindow DEFAULT = new CropWindow(EDGE / 2, EDGE / 2, MIN_ZOOM);

    public static final Schema<CropWindow> SCHEMA = Schema.<CropWindow>builder()
            .add("X", Type.integer(0, EDGE), DEFAULT.x, CropWindow::x)
            .add("Y", Type.integer(0, EDGE), DEFAULT.y, CropWindow::y)
            .add("Zoom", Type.integer(MIN_ZOOM, MAX_ZOOM), DEFAULT.zoom, CropWindow::zoom)
            .build(v -> new CropWindow(v.next(), v.next(), v.next()));

    /**
     * Create a window with another center
     * @param newX From 0 to 1, positions outside of the image are corrected
     */
    public CropWindow withCenter(double newX, double newY) {
        return new CropWindow(toPosition(newX), toPosition(newY), zoom);
    }

    /**
     * Helper to convert a part of the image to the number that is saved
     */
    private static int toPosition(double value) {
        return Math.clamp(Math.round(value * EDGE), 0, EDGE);
    }

    /**
     * Create a window with another size and the same center, sizes that are not allowed are corrected
     */
    public CropWindow withZoom(int value) {
        return new CropWindow(x, y, Math.clamp(value, MIN_ZOOM, MAX_ZOOM));
    }
}
