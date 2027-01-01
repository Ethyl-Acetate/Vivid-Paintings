// `PaintingShape.java`: The place a painting takes up in the world
package com.vividpaintings.painting;

import org.joml.Vector3d;

/**
 * A box in the world
 * @param center The center, also the position of the entity
 * @param half   Distance from the center to each side
 */
public record PaintingShape(Vector3d center, Vector3d half) {
    // Thickness of the canvas in blocks
    public static final double THICKNESS = 1 / 16.0;

    /**
     * Calculate the place of a painting
     * @param x Position of the block in front of the wall, like the following two
     */
    public static PaintingShape of(PaintingState state, int x, int y, int z) {
        int width = state.style().width();
        int height = state.style().height();
        Vector3d normal = state.facing().vector();
        Vector3d top = state.top().vector();
        Vector3d right = state.right().vector();

        // Paintings with an even size are moved by half a block, so they always line up with the blocks
        Vector3d center = new Vector3d(x + 0.5, y + 0.5, z + 0.5)
                .fma(-0.5 + THICKNESS / 2, normal)
                .fma(width % 2 == 0 ? 0.5 : 0, right)
                .fma(height % 2 == 0 ? 0.5 : 0, top);
        Vector3d half = new Vector3d().fma(width / 2.0, right).fma(height / 2.0, top).fma(THICKNESS / 2, normal);
        return new PaintingShape(center, half.absolute());
    }

    public double minX() {
        return center.x - half.x;
    }

    public double minY() {
        return center.y - half.y;
    }

    public double minZ() {
        return center.z - half.z;
    }

    public double maxX() {
        return center.x + half.x;
    }

    public double maxY() {
        return center.y + half.y;
    }

    public double maxZ() {
        return center.z + half.z;
    }

    /**
     * Check whether any part of it is close enough to the eyes of a player
     */
    public boolean isInReach(double eyeX, double eyeY, double eyeZ, double reach) {
        // How far the eyes are outside of the box in each direction
        double x = Math.max(0, Math.abs(eyeX - center.x) - half.x);
        double y = Math.max(0, Math.abs(eyeY - center.y) - half.y);
        double z = Math.max(0, Math.abs(eyeZ - center.z) - half.z);
        return x * x + y * y + z * z < reach * reach;
    }
}
