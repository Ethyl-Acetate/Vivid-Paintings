// `PaintingLayout.java`: Where the image and the frame are placed within the blocks of a painting
package com.vividpaintings.painting;

/**
 * The visible size of a painting in blocks. Canvas and image always have the same center
 * @param width       Width of the canvas, which is everything inside the frame
 * @param height      Height of the canvas
 * @param imageWidth  Width of the whole image as it hangs on the wall, so after its rotation.
 *                    It can be larger than the canvas, then the rest is cut off
 * @param imageHeight Height of the whole image
 * @param frame       Width of the frame on each side, 0 if there is none
 */
public record PaintingLayout(double width, double height, double imageWidth, double imageHeight, double frame) {
    // Differences below this are only rounding errors, in blocks
    private static final double TOLERANCE = 1.0E-6;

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

        // 2. Get the shape of the image
        double pixelsWide = style.isSideways() ? artwork.height() : artwork.width();
        double pixelsHigh = style.isSideways() ? artwork.width() : artwork.height();
        double inside = Math.min(width / pixelsWide, height / pixelsHigh);
        double outside = Math.max(width / pixelsWide, height / pixelsHigh);

        // 3. Fit it into the space
        PaintingStyle.Alignment alignment = style.alignment();
        if (alignment == PaintingStyle.Alignment.STRETCH) return new PaintingLayout(width, height, width, height, frame);
        if (alignment == PaintingStyle.Alignment.CROP) {
            return new PaintingLayout(width, height, pixelsWide * outside, pixelsHigh * outside, frame);
        }
        if (alignment == PaintingStyle.Alignment.FILL && hasVisibleSpace(style)) {
            return new PaintingLayout(width, height, pixelsWide * inside, pixelsHigh * inside, frame);
        }
        return new PaintingLayout(pixelsWide * inside, pixelsHigh * inside, pixelsWide * inside, pixelsHigh * inside, frame);
    }

    /**
     * Helper to check whether the space around an image shows anything, otherwise it does not belong to the painting
     */
    private static boolean hasVisibleSpace(PaintingStyle style) {
        return !style.flat() && (style.hasFrame() || !style.background().equals(PaintingStyle.TRANSPARENT));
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
