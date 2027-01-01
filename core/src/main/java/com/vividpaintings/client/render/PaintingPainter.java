// `PaintingPainter.java`: Calculates everything that has to be drawn for a painting,
// the image is put together from tiles that match the current view
package com.vividpaintings.client.render;

import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.client.tile.TileSelector;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingLayout;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PaintingPainter {
    // How far things lie behind the image, in blocks
    private static final double RECESS = 0.004;

    // How far the frame stands out in front of the image
    private static final double FRAME_DEPTH = 1 / 32.0;

    // Loading order, tiles that cover a big area go first so there is always something to show
    private static final double PRIORITY_ROOT = -1000;
    private static final double PRIORITY_PARENT = 1000;

    private final Side right;
    private final Side up;
    private final Side normal;
    private final Viewer viewer;
    private final Target target;

    /**
     * Receives rectangles, each one has four vertices that go counterclockwise around it.
     * <br>Implemented by each Minecraft version
     */
    public interface Target {
        /**
         * Draw the following rectangles with a part of an image
         * @param transparent Whether the image can have transparent pixels
         */
        void useImage(AtlasTexture texture, boolean transparent);

        /**
         * Draw the following rectangles with the texture of a block, texture coordinates from 0 to 1 cover the whole block
         */
        void useBlock(String id);

        /**
         * @param x         Position as seen from the center of the painting, in blocks
         * @param u         Texture coordinate
         * @param direction Where the surface points to
         */
        void vertex(double x, double y, double z, double u, double v, Side direction);

        /**
         * Check whether a shader pack is in use, then images also need their real direction
         */
        boolean usesShaderPack();
    }

    /**
     * A part of the image and the tile it is drawn with
     */
    private record Part(Tile tile, int level, int tx, int ty) {
    }

    private PaintingPainter(PaintingState state, Viewer viewer, Target target) {
        this.right = state.right();
        this.up = state.top();
        this.normal = state.facing();
        this.viewer = viewer;
        this.target = target;
    }

    /**
     * Draw a painting
     */
    public static void draw(PaintingState state, Viewer viewer, Target target) {
        new PaintingPainter(state, viewer, target).draw(state.artwork(), state.style());
    }

    private void draw(Artwork artwork, PaintingStyle style) {
        PaintingLayout layout = PaintingLayout.of(artwork, style);
        double back = -PaintingShape.THICKNESS / 2;
        double front = PaintingShape.THICKNESS / 2;
        if (style.flat()) {
            // Stay in front of the wall, the depth buffer gets less precise in the distance
            front = back + Math.max(0.003, viewer.position().lengthSquared() / 200000);
        }

        // 1. Get the visible parts of the image
        List<Part> parts = new ArrayList<>();
        ClientImage image = artwork.isBlank() ? null : ClientImages.get().use(artwork);
        if (image != null && image.finestLevel() >= 0) {
            collectParts(image, layout, front, parts);
        }

        // 2. Draw the image
        double left = -layout.width() / 2;
        double top = layout.height() / 2;
        double blocksPerPixel = layout.width() / artwork.width();
        for (Part part : parts) {
            target.useImage(part.tile.texture(), artwork.alpha());
            drawPart(part, artwork, left, top, blocksPerPixel, front);
        }
        if (style.flat()) return;

        // 3. Draw the canvas behind it
        double halfWidth = layout.width() / 2;
        double halfHeight = layout.height() / 2;
        boolean covered = !parts.isEmpty() && !artwork.alpha();
        target.useBlock(PaintingStyle.CANVAS);
        drawBox(-halfWidth, -halfHeight, back, halfWidth, halfHeight, parts.isEmpty() ? front : front - RECESS, !covered);

        // Where tiles of different sizes meet, tiny gaps can appear. Put the coarsest version of the image behind them
        if (covered && parts.size() > 1) {
            int root = Pyramid.topLevel(artwork.width(), artwork.height());
            Tile tile = ClientImages.get().tiles().want(image, root, 0, 0, PRIORITY_ROOT, ClientImages.get().frame());
            if (tile.isReady()) {
                target.useImage(tile.texture(), false);
                drawPart(new Part(tile, root, 0, 0), artwork, left, top, blocksPerPixel, front - RECESS);
            }
        }

        // 4. Draw the frame around it
        if (style.hasFrame()) {
            target.useBlock(style.frame());
            double w = PaintingStyle.FRAME_WIDTH;
            double depth = front + FRAME_DEPTH;
            drawBox(-halfWidth - w, halfHeight, back, halfWidth + w, halfHeight + w, depth, true);
            drawBox(-halfWidth - w, -halfHeight - w, back, halfWidth + w, -halfHeight, depth, true);
            drawBox(-halfWidth - w, -halfHeight, back, -halfWidth, halfHeight, depth, true);
            drawBox(halfWidth, -halfHeight, back, halfWidth + w, halfHeight, depth, true);
        }
    }

    /**
     * A helper function to find the tiles that are needed for the current view
     */
    private void collectParts(ClientImage image, PaintingLayout layout, double front, List<Part> parts) {
        ClientImages images = ClientImages.get();
        Artwork artwork = image.artwork();
        TileSelector.View view = createView(layout, front);
        double blocksPerPixel = layout.width() / artwork.width();

        // The coarsest tile is always kept, as it can stand in for every other tile
        images.tiles().want(image, Pyramid.topLevel(artwork.width(), artwork.height()), 0, 0, PRIORITY_ROOT, images.frame());

        boolean sharp = TileSelector.select(artwork.width(), artwork.height(), layout.width(), image.finestLevel(), view, (level, tx, ty) -> {
            double size = ((long) Pyramid.TILE << level) * blocksPerPixel;
            double distance = view.position().distance((tx + 0.5) * size, (ty + 0.5) * size, 0);

            Tile tile = images.tiles().get(image, level, tx, ty, distance, images.frame());
            if (tile != null) {
                parts.add(new Part(tile, level, tx, ty));
            }
            // Also load the next coarser tile, so nothing gets blurry for a moment when walking away
            if (level < Pyramid.topLevel(artwork.width(), artwork.height())) {
                images.tiles().want(image, level + 1, tx >> 1, ty >> 1, PRIORITY_PARENT + distance, images.frame());
            }
        });
        if (!sharp) {
            images.needOriginal(image, view.position().z);
        }

        // Switching between textures is expensive, so draw everything of one texture at once
        parts.sort(Comparator.comparingInt(part -> part.tile.textureIndex()));
    }

    /**
     * Helper to describe the camera as seen from the image
     */
    private TileSelector.View createView(PaintingLayout layout, double front) {
        Vector3d eye = toImage(viewer.position()).add(layout.width() / 2, layout.height() / 2, -front);
        Viewer.Lens lens = viewer.lens();
        return new TileSelector.View(eye, toImage(viewer.right()), toImage(viewer.down()), toImage(viewer.forward()),
                lens.halfWidth(), lens.halfHeight(), lens.pixelsAtOne() * ClientImages.get().tiles().detail());
    }

    /**
     * Helper to convert a direction in the world to the directions of the image
     */
    private Vector3d toImage(Vector3d vector) {
        return new Vector3d(vector.dot(right.vector()), -vector.dot(up.vector()), vector.dot(normal.vector()));
    }

    /**
     * A helper function to draw a part of the image, the tile can also be a coarser one that covers more than this part
     */
    private void drawPart(Part part, Artwork artwork, double left, double top, double blocksPerPixel, double depth) {
        long span = (long) Pyramid.TILE << part.level;
        double x0 = part.tx * span;
        double y0 = part.ty * span;
        double x1 = Math.min(artwork.width(), x0 + span);
        double y1 = Math.min(artwork.height(), y0 + span);

        double a0 = left + x0 * blocksPerPixel;
        double a1 = left + x1 * blocksPerPixel;
        double b0 = top - y1 * blocksPerPixel;
        double b1 = top - y0 * blocksPerPixel;
        Tile tile = part.tile;
        // Minecraft darkens surfaces depending on their direction, which would change the colors of the image.
        // Only surfaces that point up keep their colors, but shader packs need the real direction
        Side direction = target.usesShaderPack() ? normal : Side.UP;
        vertex(a0, b0, depth, tile.u(x0), tile.v(y1), direction);
        vertex(a1, b0, depth, tile.u(x1), tile.v(y1), direction);
        vertex(a1, b1, depth, tile.u(x1), tile.v(y0), direction);
        vertex(a0, b1, depth, tile.u(x0), tile.v(y0), direction);
    }

    /**
     * A helper function to draw a box with the texture of a block, which repeats after each block
     * <br>`a` goes to the right, `b` up and `c` away from the wall
     * @param withFront Whether to draw the front side
     */
    private void drawBox(double a0, double b0, double c0, double a1, double b1, double c1, boolean withFront) {
        for (double a = a0; a < a1; a++) {
            double endA = Math.min(a + 1, a1);
            for (double b = b0; b < b1; b++) {
                double endB = Math.min(b + 1, b1);
                if (withFront) {
                    drawQuad(endA - a, endB - b, normal, a, b, c1, endA, b, c1, endA, endB, c1, a, endB, c1);
                }
                drawQuad(endA - a, endB - b, normal.opposite(), endA, b, c0, a, b, c0, a, endB, c0, endA, endB, c0);
            }
        }

        double depth = c1 - c0;
        for (double a = a0; a < a1; a++) {
            double endA = Math.min(a + 1, a1);
            drawQuad(endA - a, depth, up, a, b1, c1, endA, b1, c1, endA, b1, c0, a, b1, c0);
            drawQuad(endA - a, depth, up.opposite(), a, b0, c0, endA, b0, c0, endA, b0, c1, a, b0, c1);
        }
        for (double b = b0; b < b1; b++) {
            double endB = Math.min(b + 1, b1);
            drawQuad(depth, endB - b, right, a1, b, c1, a1, b, c0, a1, endB, c0, a1, endB, c1);
            drawQuad(depth, endB - b, right.opposite(), a0, b, c0, a0, b, c1, a0, endB, c1, a0, endB, c0);
        }
    }

    /**
     * Helper to draw a rectangle, starts at the bottom left and goes counterclockwise
     */
    private void drawQuad(double width, double height, Side direction,
                          double a0, double b0, double c0, double a1, double b1, double c1,
                          double a2, double b2, double c2, double a3, double b3, double c3) {
        vertex(a0, b0, c0, 0, height, direction);
        vertex(a1, b1, c1, width, height, direction);
        vertex(a2, b2, c2, width, 0, direction);
        vertex(a3, b3, c3, 0, 0, direction);
    }

    private void vertex(double a, double b, double c, double u, double v, Side direction) {
        target.vertex(right.x * a + up.x * b + normal.x * c, right.y * a + up.y * b + normal.y * c, right.z * a + up.z * b + normal.z * c,
                u, v, direction);
    }
}
