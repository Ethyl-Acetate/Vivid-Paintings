// `PaintingLayout.java`: Where the image and the frame are placed within the blocks of a painting
package com.vividpaintings.painting;

/**
 * The visible size of a painting in blocks
 * @param width       Width of the canvas, which is everything inside the frame
 * @param height      Height of the canvas
 * @param imageWidth  Width of the whole image as it hangs on the wall, so after its rotation.
 *                    It can be larger than the canvas, then the rest is cut off
 * @param imageHeight Height of the whole image
 * @param imageX      How far the center of the image is moved to the right of the center of the canvas.
 *                    This is only possible if the image is larger than the canvas
 * @param imageY      How far it is moved up
 * @param frame       Width of the frame on each side, 0 if there is none
 */
public record PaintingLayout(double width, double height, double imageWidth, double imageHeight, double imageX, double imageY, double frame) {
    // Differences below this are only rounding errors, in blocks
    private static final double TOLERANCE = 1.0E-6;

    /**
     * Constructor
     * <br>Creates a layout where canvas and image have the same center
     */
    public PaintingLayout(double width, double height, double imageWidth, double imageHeight, double frame) {
        this(width, height, imageWidth, imageHeight, 0, 0, frame);
    }

    /**
     * Calculate the layout of a painting
     */
    public static PaintingLayout of(Artwork artwork, PaintingStyle style) {
        // 1. Get the space inside the frame
        double frame = style.hasFrame() ? PaintingStyle.FRAME_WIDTH : 0;
        double width = style.width() - 2 * frame;
        double height = style.height() - 2 * frame;
        // Blank paintings have no shape of their own
        if (artwork.isBlank()) return new PaintingLayout(width, height, width, height, frame);

        // 2. Fit the image into it
        PaintingLayout full = new PaintingLayout(width, height, width, height, frame).withImage(artwork, style);
        PaintingStyle.Alignment alignment = style.alignment();
        boolean shrinks = alignment == PaintingStyle.Alignment.FIT || alignment == PaintingStyle.Alignment.FILL && !hasVisibleSpace(style);
        return shrinks ? new PaintingLayout(full.imageWidth, full.imageHeight, full.imageWidth, full.imageHeight, frame) : full;
    }

    /**
     * Show another image on the same canvas. It never changes the size of the painting, so nothing around it can be in the way
     * <br>If the new image has another shape, there is some empty space or a part of it is cut off, depending on its alignment
     */
    public PaintingLayout withImage(Artwork artwork, PaintingStyle style) {
        if (artwork.isBlank() || style.alignment() == PaintingStyle.Alignment.STRETCH) {
            return new PaintingLayout(width, height, width, height, frame);
        }

        // 1. Get the shape of the image
        double pixelsWide = style.isSideways() ? artwork.height() : artwork.width();
        double pixelsHigh = style.isSideways() ? artwork.width() : artwork.height();

        // 2. Make it as big as possible, or as small as possible without any empty space
        double inside = Math.min(width / pixelsWide, height / pixelsHigh);
        double outside = Math.max(width / pixelsWide, height / pixelsHigh);
        if (style.alignment() != PaintingStyle.Alignment.CROP) {
            return new PaintingLayout(width, height, pixelsWide * inside, pixelsHigh * inside, frame);
        }

        // 3. Show the part that the player chose
        CropWindow window = style.window();
        double scale = outside * window.zoom() / CropWindow.MIN_ZOOM;
        double[] center = style.toWall((double) window.x() / CropWindow.EDGE, (double) window.y() / CropWindow.EDGE);
        return new PaintingLayout(width, height, pixelsWide * scale, pixelsHigh * scale, frame)
                .moved((0.5 - center[0]) * pixelsWide * scale, (center[1] - 0.5) * pixelsHigh * scale);
    }

    /**
     * Move the image on the canvas, but never so far that there would be an empty space next to it
     * @param x How far it is moved to the right
     * @param y How far it is moved up
     */
    public PaintingLayout moved(double x, double y) {
        double maxX = Math.max(0, (imageWidth - width) / 2);
        double maxY = Math.max(0, (imageHeight - height) / 2);
        return new PaintingLayout(width, height, imageWidth, imageHeight,
                Math.clamp(imageX + x, -maxX, maxX), Math.clamp(imageY + y, -maxY, maxY), frame);
    }

    /**
     * Get the window that shows the same part of the image as this layout
     * @param style The style that the layout was made for
     */
    public CropWindow windowOf(PaintingStyle style) {
        double[] center = style.fromWall(0.5 - imageX / imageWidth, 0.5 + imageY / imageHeight);
        return style.window().withCenter(center[0], center[1]);
    }

    /**
     * Helper to check whether the space around an image shows anything, otherwise it does not belong to the painting
     */
    private static boolean hasVisibleSpace(PaintingStyle style) {
        return style.hasFrame() || !style.hasOpenBack();
    }

    /**
     * Get the width including the frame
     */
    public double outerWidth() {
        return width + 2 * frame;
    }

    /**
     * Get the height including the frame
     */
    public double outerHeight() {
        return height + 2 * frame;
    }

    /**
     * Check whether the image leaves no space on the canvas
     */
    public boolean isCovered() {
        return imageWidth >= width - TOLERANCE && imageHeight >= height - TOLERANCE;
    }
}
