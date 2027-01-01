// `ImagePlacement.java`: Converts between pixels of an image and positions on the painting
package com.vividpaintings.client.render;

import com.vividpaintings.client.tile.TileSelector;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingLayout;
import com.vividpaintings.painting.PaintingStyle;

/**
 * Positions on the painting start at its center, `a` goes to the right and `b` up, both in blocks.
 * <br>The edges of the image are always parallel to the ones of the painting,
 * so one of `columnA` and `columnB` is 0, and the same is true for the rows
 * @param width   Width of the image in pixels
 * @param height  Height of the image in pixels
 * @param originA Position of the upper left corner of the image
 * @param originB The same in the other direction
 * @param columnA How far `a` changes from the left to the right edge of the image
 * @param columnB How far `b` changes from the left to the right edge of the image
 * @param rowA    How far `a` changes from the upper to the lower edge of the image
 * @param rowB    How far `b` changes from the upper to the lower edge of the image
 */
record ImagePlacement(int width, int height, double originA, double originB, double columnA, double columnB, double rowA, double rowB) {
    /**
     * Calculate where the image of a painting is
     */
    static ImagePlacement of(Artwork artwork, PaintingStyle style, PaintingLayout layout) {
        double[] origin = corner(style, layout, 0, 0);
        double[] right = corner(style, layout, 1, 0);
        double[] below = corner(style, layout, 0, 1);
        return new ImagePlacement(artwork.width(), artwork.height(), origin[0], origin[1],
                right[0] - origin[0], right[1] - origin[1], below[0] - origin[0], below[1] - origin[1]);
    }

    /**
     * A helper function to find a corner of the image on the painting
     * @param u 0 for the left edge of the image, 1 for the right one
     * @param v 0 for the upper edge of the image, 1 for the lower one
     */
    private static double[] corner(PaintingStyle style, PaintingLayout layout, double u, double v) {
        // 1. Rotate it clockwise, each time the left edge moves to the top
        for (int i = 0; i < style.rotation(); i++) {
            double previous = u;
            u = 1 - v;
            v = previous;
        }

        // 2. Mirror the result
        if (style.mirror() == PaintingStyle.Mirroring.HORIZONTAL) {
            u = 1 - u;
        } else if (style.mirror() == PaintingStyle.Mirroring.VERTICAL) {
            v = 1 - v;
        }

        // 3. Move it to the center of the painting
        return new double[]{(u - 0.5) * layout.imageWidth(), (0.5 - v) * layout.imageHeight()};
    }

    /**
     * Get the horizontal position on the painting of a pixel
     */
    double a(double x, double y) {
        return originA + columnA * x / width + rowA * y / height;
    }

    /**
     * Get the vertical position on the painting of a pixel
     */
    double b(double x, double y) {
        return originB + columnB * x / width + rowB * y / height;
    }

    /**
     * Get the horizontal position in the image of a point on the painting, in pixels
     */
    double x(double a, double b) {
        return ((a - originA) * columnA + (b - originB) * columnB) / (columnA * columnA + columnB * columnB) * width;
    }

    /**
     * Get the vertical position in the image of a point on the painting, in pixels
     */
    double y(double a, double b) {
        return ((a - originA) * rowA + (b - originB) * rowB) / (rowA * rowA + rowB * rowB) * height;
    }

    /**
     * Get the part of the image that is not cut off by the edges of the canvas
     */
    TileSelector.Area visibleArea(PaintingLayout layout) {
        double a = layout.width() / 2;
        double b = layout.height() / 2;
        // After a rotation, the upper left corner of the canvas can show any corner of the image
        double x0 = x(-a, b);
        double y0 = y(-a, b);
        double x1 = x(a, -b);
        double y1 = y(a, -b);
        return new TileSelector.Area(width, height, Math.abs(columnA + columnB), Math.abs(rowA + rowB),
                Math.max(0, Math.min(x0, x1)), Math.max(0, Math.min(y0, y1)), Math.min(width, Math.max(x0, x1)), Math.min(height, Math.max(y0, y1)));
    }
}
