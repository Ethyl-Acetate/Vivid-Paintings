// `PaintingShape.java`: The place a painting takes up in the world
package com.vividpaintings.painting;

import org.joml.Vector3d;

/**
 * A box in the world, it only contains what is really visible of the painting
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
        PaintingStyle style = state.style();
        PaintingLayout layout = PaintingLayout.of(state.artwork(), style);
        Vector3d normal = state.facing().vector();
        Vector3d top = state.top().vector();
        Vector3d right = state.right().vector();

        Vector3d center = new Vector3d(x + 0.5, y + 0.5, z + 0.5)
                .fma(-0.5 + THICKNESS / 2, normal)
                .fma(start(style.width()) + (double) style.offsetX() / PaintingStyle.STEPS, right)
                .fma(start(style.height()) + (double) style.offsetY() / PaintingStyle.STEPS, top);
        Vector3d half = new Vector3d().fma(layout.outerWidth() / 2, right).fma(layout.outerHeight() / 2, top).fma(THICKNESS / 2, normal);
        return new PaintingShape(center, half.absolute());
    }

    /**
     * Helper to get the distance between the center of the painting and the center of its block, if it was not moved
     * @param blocks Width or height in blocks
     */
    private static double start(int blocks) {
        // Paintings with an even size are moved by half a block, so they always line up with the blocks
        return blocks % 2 == 0 ? 0.5 : 0;
    }

    /**
     * Limit how far a painting is moved, it always has to cover a part of the block it hangs on
     */
    static PaintingStyle limitOffset(Artwork artwork, PaintingStyle style) {
        // This is the normal case
        if (style.offsetX() == 0 && style.offsetY() == 0) return style;

        PaintingLayout layout = PaintingLayout.of(artwork, style);
        return style.withOffset(limitOffset(style.offsetX(), style.width(), layout.outerWidth()),
                limitOffset(style.offsetY(), style.height(), layout.outerHeight()));
    }

    /**
     * A helper function to limit the offset in one direction
     * @param blocks Width or height in blocks
     * @param size   The visible width or height
     */
    private static int limitOffset(int offset, int blocks, double size) {
        // The largest distance between both centers where they still overlap by one step
        double reach = size / 2 + 0.5 - 1.0 / PaintingStyle.STEPS;
        // The normal position is always allowed, even if a very thin image only touches the block
        int min = Math.min(0, (int) Math.ceil((-reach - start(blocks)) * PaintingStyle.STEPS));
        int max = Math.max(0, (int) Math.floor((reach - start(blocks)) * PaintingStyle.STEPS));
        return Math.max(min, Math.min(max, offset));
    }

    /**
     * Get a box that is larger in some directions
     * @param a        The box grows in this direction and in the opposite one
     * @param b        The same for a second direction
     * @param distance How far each of these sides is moved, in blocks
     */
    public PaintingShape grown(Side a, Side b, double distance) {
        Vector3d growth = a.vector().absolute().add(b.vector().absolute()).mul(distance);
        return new PaintingShape(center, growth.add(half));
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
