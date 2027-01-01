// `Viewer.java`: From where and how a player looks at a painting
package com.vividpaintings.client.render;

import org.joml.Matrix4f;
import org.joml.Vector3d;

/**
 * All directions are unit vectors in the world
 * @param position Position of the camera as seen from the center of the painting
 * @param right    Right side of the screen
 * @param down     Lower side of the screen
 * @param forward  The viewing direction
 * @param lens     The field of view
 */
public record Viewer(Vector3d position, Vector3d right, Vector3d down, Vector3d forward, Lens lens) {
    /**
     * The field of view and the resolution
     * @param halfWidth   Angle between the viewing direction and the left or right edge of the screen
     * @param halfHeight  Angle between the viewing direction and the upper or lower edge of the screen
     * @param pixelsAtOne Screen pixels that a length of one block covers at a distance of one block
     */
    public record Lens(double halfWidth, double halfHeight, double pixelsAtOne) {
        // A common field of view, used until the real one is known
        public static final Lens DEFAULT = new Lens(0.9, 0.7, 800);

        /**
         * Create it from the values that a projection matrix scales the image with
         */
        public static Lens of(double scaleX, double scaleY, int screenHeight) {
            return new Lens(Math.atan(1 / scaleX), Math.atan(1 / scaleY), scaleY * screenHeight / 2.0);
        }

        /**
         * Create it from a projection matrix
         * @param previous The result if the matrix has no perspective, as shader packs also draw from the view of the sun
         */
        public static Lens of(Matrix4f projection, int screenHeight, Lens previous) {
            if (projection.m23() > -0.5) return previous;

            // The matrix is slightly rotated while walking, so use the length of its rows
            double scaleX = Math.hypot(projection.m00(), Math.hypot(projection.m10(), projection.m20()));
            double scaleY = Math.hypot(projection.m01(), Math.hypot(projection.m11(), projection.m21()));
            return of(scaleX, scaleY, screenHeight);
        }
    }
}
