// `TileSelector.java`: Decides which tiles of an image are needed to look sharp from the current position
package com.vividpaintings.client.tile;

import com.vividpaintings.image.Pyramid;
import org.joml.Vector3d;

/**
 * Walks through the pyramid from coarse to fine
 * <br>A tile is used as soon as it has at least one texel per screen pixel, otherwise it is split into four finer ones.
 * So the number of tiles only depends on the screen, not on the size of the image
 */
public final class TileSelector {
    // Never treat anything as closer than this, in blocks
    private static final double MIN_DEPTH = 0.05;

    // Added to the field of view, as the camera shakes a bit while walking
    private static final double ANGLE_MARGIN = Math.toRadians(3);

    // How many more texels than needed a stretched image can have in one direction
    private static final double MAX_STRETCH = 4;

    /**
     * Receives the chosen tiles
     */
    public interface Output {
        void tile(int level, int tx, int ty);
    }

    /**
     * How the image is shown
     * @param width      Width of the image in pixels
     * @param height     Height of the image in pixels
     * @param blocksWide Width of the image in blocks
     * @param blocksHigh Height of the image in blocks, its pixels do not have to be squares
     * @param x0         Left edge of the visible part in pixels, like the following three
     */
    public record Area(int width, int height, double blocksWide, double blocksHigh, double x0, double y0, double x1, double y1) {
        /**
         * Create an area where the whole image is visible
         */
        public static Area whole(int width, int height, double blocksWide, double blocksHigh) {
            return new Area(width, height, blocksWide, blocksHigh, 0, 0, width, height);
        }
    }

    /**
     * Where the image is seen from
     * <br>All vectors are in blocks, starting at the top left corner of the image: X to the right, Y down and Z away from the wall
     * @param position    Position of the camera
     * @param right       Right side of the screen, a unit vector like the following two
     * @param down        Lower side of the screen
     * @param forward     The viewing direction
     * @param halfWidth   Angle between the viewing direction and the left or right edge of the screen
     * @param halfHeight  Angle between the viewing direction and the upper or lower edge of the screen
     * @param pixelsAtOne Screen pixels that a length of one block covers at a distance of one block
     */
    public record View(Vector3d position, Vector3d right, Vector3d down, Vector3d forward, double halfWidth, double halfHeight, double pixelsAtOne) {
    }

    private final Area area;
    private final double blocksPerPixelX;
    private final double blocksPerPixelY;
    private final double texelsPerBlock; // Used to choose the level
    private final int finestLevel;
    private final View view;
    private final Output output;
    private final double minCos; // Cosine of the angle between the viewing direction and the corners of the screen
    private boolean satisfied = true;

    private TileSelector(Area area, int finestLevel, View view, Output output) {
        this.area = area;
        this.blocksPerPixelX = area.blocksWide / area.width;
        this.blocksPerPixelY = area.blocksHigh / area.height;
        // A stretched image has more texels in one direction, it has to be sharp in the other one too.
        // But if it is stretched very far, this would make it flicker
        double fewest = 1 / Math.max(blocksPerPixelX, blocksPerPixelY);
        double most = 1 / Math.min(blocksPerPixelX, blocksPerPixelY);
        this.texelsPerBlock = Math.max(fewest, most / MAX_STRETCH);
        this.finestLevel = finestLevel;
        this.view = view;
        this.output = output;
        this.minCos = 1 / Math.sqrt(1 + square(Math.tan(view.halfWidth)) + square(Math.tan(view.halfHeight)));
    }

    /**
     * Select the tiles
     * @param finestLevel The finest level that can be used
     * @return            true if it looks sharp, false if finer levels than `finestLevel` are needed
     */
    public static boolean select(Area area, int finestLevel, View view, Output output) {
        // Nothing can be seen from behind
        if (view.position.z <= 0) return true;

        TileSelector selector = new TileSelector(area, finestLevel, view, output);
        selector.visit(Pyramid.topLevel(area.width, area.height), 0, 0);
        return selector.satisfied;
    }

    /**
     * A helper function to use a tile or to split it
     */
    private void visit(int level, int tx, int ty) {
        // 1. Get the visible area of the tile in blocks
        long span = (long) Pyramid.TILE << level;
        double x0 = Math.max(area.x0, tx * span) * blocksPerPixelX;
        double y0 = Math.max(area.y0, ty * span) * blocksPerPixelY;
        double x1 = Math.min(area.x1, (tx + 1) * span) * blocksPerPixelX;
        double y1 = Math.min(area.y1, (ty + 1) * span) * blocksPerPixelY;
        // This tile is completely outside of the image, or it was cut off
        if (x0 >= x1 || y0 >= y1) return;

        // 2. Skip it if it is not on the screen
        if (!isVisible(x0, y0, x1, y1)) return;

        // 3. Find out how many screen pixels one block covers at the closest point
        double distance = view.position.distance(Math.clamp(view.position.x, x0, x1), Math.clamp(view.position.y, y0, y1), 0);
        // The size on the screen depends on the depth and not on the distance, the smallest depth is always at a corner
        double depth = Math.min(Math.min(depth(x0, y0), depth(x1, y0)), Math.min(depth(x0, y1), depth(x1, y1)));
        // But a corner can be outside of the screen, the depth of visible points has a lower limit
        depth = Math.max(MIN_DEPTH, Math.max(depth, distance * minCos));
        boolean sharp = texelsPerBlock / (1L << level) >= view.pixelsAtOne / depth;

        // 4. Use it or go on with its four parts
        if (sharp || level <= finestLevel) {
            // Level 0 is the original, there is nothing better
            if (!sharp && level > 0) {
                satisfied = false;
            }
            output.tile(level, tx, ty);
            return;
        }
        for (int i = 0; i < 4; i++) {
            visit(level - 1, tx * 2 + (i & 1), ty * 2 + (i >> 1));
        }
    }

    /**
     * Helper to get the depth of a point on the image, which is its distance in the viewing direction
     */
    private double depth(double x, double y) {
        return (x - view.position.x) * view.forward.x + (y - view.position.y) * view.forward.y - view.position.z * view.forward.z;
    }

    private static double square(double value) {
        return value * value;
    }

    /**
     * Helper to check whether a rectangle can be on the screen, treats it as a sphere
     */
    private boolean isVisible(double x0, double y0, double x1, double y1) {
        Vector3d center = new Vector3d((x0 + x1) / 2, (y0 + y1) / 2, 0).sub(view.position);
        double radius = Math.hypot(x1 - x0, y1 - y0) / 2;
        double depth = center.dot(view.forward);
        return isInside(Math.abs(center.dot(view.right)), depth, view.halfWidth, radius)
                && isInside(Math.abs(center.dot(view.down)), depth, view.halfHeight, radius);
    }

    /**
     * Helper to check whether a sphere reaches over an edge of the screen
     */
    private static boolean isInside(double offset, double depth, double halfAngle, double radius) {
        double angle = halfAngle + ANGLE_MARGIN;
        return offset * Math.cos(angle) - depth * Math.sin(angle) <= radius;
    }
}
