// `PaintingPainter.java`: Calculates everything that has to be drawn for a painting,
// the image is put together from tiles that match the current view
package com.vividpaintings.client.render;

import com.vividpaintings.Config;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.MuteList;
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
import com.vividpaintings.painting.Slide;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PaintingPainter {
    // The smallest distance between two surfaces that lie behind each other, in blocks
    private static final double MIN_GAP = 0.004;

    // The background must not come out of the back of the canvas
    private static final double MAX_GAP = PaintingShape.THICKNESS * 0.75;

    // The depth buffer gets less precise with the square of the distance, so surfaces need a bigger gap if they are far away
    private static final double GAP_PER_SQUARE_BLOCK = 1 / 200000.0;

    // How far the frame stands out in front of the image
    private static final double FRAME_DEPTH = 1 / 32.0;

    // Loading order, tiles that cover a big area go first so there is always something to show
    static final double PRIORITY_ROOT = -1000;
    private static final double PRIORITY_PARENT = 1000;

    // Tiles of a slideshow are needed again and again, so the ones of all other paintings go first
    private static final double PRIORITY_SLIDES = 500;

    // Images that are not visible yet have to wait for everything else
    static final double PRIORITY_PRELOAD = 1.0E6;

    private final Side right;
    private final Side up;
    private final Side normal;
    private final Viewer viewer;
    private final Target target;
    private final boolean shaderPack;
    private final double priority; // Added to the distance of each tile

    // Set for each painting
    private PaintingLayout layout;
    private ImagePlacement placement;
    private TileSelector.Area area;
    private double front; // Where the image is
    private boolean fromBehind; // Whether the image is seen from its back side
    private boolean plain; // Whether the current box has a single color instead of a texture

    /**
     * Receives rectangles, each one has four vertices that go counterclockwise around it.
     * <br>Implemented by each Minecraft version
     */
    public interface Target {
        /**
         * Draw the following rectangles with a part of an image
         * @param transparent Whether something behind the image can be visible
         * @param smooth      Whether pixels are blended when they are bigger than the ones of the screen
         * @param color       Each pixel has to be multiplied with this color, as `0xAARRGGBB`
         */
        void useImage(AtlasTexture texture, boolean transparent, boolean smooth, int color);

        /**
         * Draw the following rectangles with the texture of a block, texture coordinates from 0 to 1 cover the whole block
         * @param id          The ID of the block, it is possible that it does not exist
         * @param behindImage Whether a transparent image follows, then the block has to be drawn before it
         */
        void useBlock(String id, boolean behindImage);

        /**
         * Draw the following rectangles with a single color, they are always drawn before everything that follows
         * @param color The color as `0xRRGGBB`
         */
        void useColor(int color);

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
        this.shaderPack = target.usesShaderPack();
        this.priority = state.data().slideCount() > 1 ? PRIORITY_SLIDES : 0;
    }

    /**
     * Draw a painting
     */
    public static void draw(ClientPainting painting, Viewer viewer, Target target) {
        PaintingState state = painting.state();
        Slide slide = painting.slides().update(painting);
        // The first image decides about the size of the painting, also while another one is visible
        PaintingLayout layout = PaintingLayout.of(state.artwork(), state.style());
        new PaintingPainter(state, viewer, target).draw(slide.artwork(), state.style(), layout.withImage(slide.artwork(), state.style()),
                MuteList.get().isMuted(slide));
    }

    /**
     * A helper function to draw everything
     * @param muted Whether the player does not want to see the image. Then there is only an empty canvas with the same size
     */
    private void draw(Artwork artwork, PaintingStyle style, PaintingLayout newLayout, boolean muted) {
        // 1. Find out which parts the painting consists of
        layout = newLayout;
        ClientImage image = artwork.isBlank() || muted ? null : ClientImages.get().use(artwork);
        boolean loaded = image != null && image.finestLevel() >= 0;
        boolean transparentImage = artwork.alpha() || style.coloring().isTranslucent();
        boolean covered = loaded && !transparentImage && layout.isCovered();
        // A transparent background needs an image, as a painting must never be completely invisible.
        // If the image hides the whole canvas, only its edges are visible. They would be in the way when looking from behind
        boolean transparent = style.background().equals(PaintingStyle.TRANSPARENT);
        boolean hasCanvas = !style.flat() && (!loaded || !transparent || covered && !style.isVisibleFromBehind());

        double back = -PaintingShape.THICKNESS / 2;
        double distanceToWall = Math.max(MIN_GAP, viewer.position().lengthSquared() * GAP_PER_SQUARE_BLOCK);
        double gap = Math.min(MAX_GAP, distanceToWall);
        // Only stickers lie directly on the wall, the background makes no difference for the position of the image
        front = style.flat() ? back + distanceToWall : PaintingShape.THICKNESS / 2;

        // 2. Get the visible parts of the image
        List<Part> parts = new ArrayList<>();
        if (loaded) {
            placement = ImagePlacement.of(artwork, style, layout);
            area = placement.visibleArea(layout);
            fromBehind = style.isVisibleFromBehind() && viewer.position().dot(normal.vector()) < front;
            collectParts(image, parts);
        }

        // 3. Draw the canvas first, as a transparent image only blends with things that are already there
        double halfWidth = layout.width() / 2;
        double halfHeight = layout.height() / 2;
        if (hasCanvas) {
            useBackground(transparent ? PaintingStyle.CANVAS : style.background(), transparentImage && !parts.isEmpty());
            drawBox(-halfWidth, -halfHeight, back, halfWidth, halfHeight, parts.isEmpty() ? front : front - gap, parts.isEmpty() || !covered);
        }

        // 4. Draw the frame around it. Without a canvas its inner sides can be visible through the image, so it has to be there first
        if (style.hasFrame()) {
            plain = false;
            target.useBlock(style.frame(), !hasCanvas && transparentImage);
            double w = layout.frame();
            double depth = PaintingShape.THICKNESS / 2 + FRAME_DEPTH;
            drawBox(-halfWidth - w, halfHeight, back, halfWidth + w, halfHeight + w, depth, true);
            drawBox(-halfWidth - w, -halfHeight - w, back, halfWidth + w, -halfHeight, depth, true);
            drawBox(-halfWidth - w, -halfHeight, back, -halfWidth, halfHeight, depth, true);
            drawBox(halfWidth, -halfHeight, back, halfWidth + w, halfHeight, depth, true);
        }

        // 5. Draw the image
        boolean smooth = style.filter() == PaintingStyle.Filter.SMOOTH ||
                         style.filter() == PaintingStyle.Filter.DEFAULT && Config.client().smoothCloseUp;
        int color = style.coloring().color();
        for (Part part : parts) {
            target.useImage(part.tile.texture(), transparentImage, smooth, color);
            drawPart(part, front);
        }

        // Where tiles of different sizes meet, tiny gaps can appear. Put the coarsest version of the image behind them
        if (!style.flat() && covered && parts.size() > 1) {
            int root = Pyramid.topLevel(artwork.width(), artwork.height());
            Tile tile = ClientImages.get().tiles().want(image, root, 0, 0, PRIORITY_ROOT, ClientImages.get().frame());
            if (tile.isReady()) {
                target.useImage(tile.texture(), false, smooth, color);
                drawPart(new Part(tile, root, 0, 0), fromBehind ? front + gap : front - gap);
            }
        }
    }

    /**
     * Helper to choose what the canvas is made of
     */
    private void useBackground(String background, boolean behindImage) {
        plain = background.equals(PaintingStyle.WHITE) || background.equals(PaintingStyle.BLACK);
        switch (background) {
            case PaintingStyle.WHITE -> target.useColor(0xFFFFFF);
            case PaintingStyle.BLACK -> target.useColor(0x000000);
            default -> target.useBlock(background, behindImage);
        }
    }

    /**
     * A helper function to find the tiles that are needed for the current view
     */
    private void collectParts(ClientImage image, List<Part> parts) {
        ClientImages images = ClientImages.get();
        Artwork artwork = image.artwork();
        TileSelector.View view = createView();

        // The coarsest tile is always kept, as it can stand in for every other tile
        images.tiles().want(image, Pyramid.topLevel(artwork.width(), artwork.height()), 0, 0, PRIORITY_ROOT, images.frame());

        boolean sharp = TileSelector.select(area, image.finestLevel(), view, (level, tx, ty) -> {
            long span = (long) Pyramid.TILE << level;
            double distance = view.position().distance((tx + 0.5) * span * area.blocksWide() / area.width(),
                    (ty + 0.5) * span * area.blocksHigh() / area.height(), 0);

            Tile tile = images.tiles().get(image, level, tx, ty, priority + distance, images.frame());
            if (tile != null) {
                parts.add(new Part(tile, level, tx, ty));
            }
            // Also load the next coarser tile, so nothing gets blurry for a moment when walking away
            if (level < Pyramid.topLevel(artwork.width(), artwork.height())) {
                images.tiles().want(image, level + 1, tx >> 1, ty >> 1, PRIORITY_PARENT + priority + distance, images.frame());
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
    private TileSelector.View createView() {
        // 1. Get the directions of the image in the world
        Vector3d imageRight = onPainting(placement.columnA(), placement.columnB()).normalize();
        Vector3d imageDown = onPainting(placement.rowA(), placement.rowB()).normalize();
        // The back side is the same as the front side for someone who stands at the same place on the other side of the wall
        Vector3d imageFront = normal.vector().mul(fromBehind ? -1 : 1);
        Matrix3d toImage = new Matrix3d(imageRight, imageDown, imageFront).transpose();

        // 2. Convert the camera, its position starts at the upper left corner of the image
        Vector3d corner = onPainting(placement.originA(), placement.originB()).add(normal.vector().mul(front));
        Viewer.Lens lens = viewer.lens();
        return new TileSelector.View(toImage.transform(new Vector3d(viewer.position()).sub(corner)), toImage.transform(new Vector3d(viewer.right())),
                toImage.transform(new Vector3d(viewer.down())), toImage.transform(new Vector3d(viewer.forward())),
                lens.halfWidth(), lens.halfHeight(), lens.pixelsAtOne() * ClientImages.get().tiles().detail());
    }

    /**
     * Helper to convert a position on the painting to one in the world, as seen from the center of the painting
     */
    private Vector3d onPainting(double a, double b) {
        return right.vector().mul(a).add(up.vector().mul(b));
    }

    /**
     * A helper function to draw a part of the image, the tile can also be a coarser one that covers more than this part
     */
    private void drawPart(Part part, double depth) {
        // 1. Get the pixels, without the ones that are cut off
        long span = (long) Pyramid.TILE << part.level;
        double x0 = Math.max(area.x0(), part.tx * span);
        double y0 = Math.max(area.y0(), part.ty * span);
        double x1 = Math.min(area.x1(), (part.tx + 1) * span);
        double y1 = Math.min(area.y1(), (part.ty + 1) * span);

        // 2. Find them on the painting
        double a0 = Math.min(placement.a(x0, y0), placement.a(x1, y1));
        double a1 = Math.max(placement.a(x0, y0), placement.a(x1, y1));
        double b0 = Math.min(placement.b(x0, y0), placement.b(x1, y1));
        double b1 = Math.max(placement.b(x0, y0), placement.b(x1, y1));

        // 3. Draw them, the order of the corners decides from which side they can be seen
        Side direction = imageDirection();
        imageVertex(part.tile, fromBehind ? a1 : a0, b0, depth, direction);
        imageVertex(part.tile, fromBehind ? a0 : a1, b0, depth, direction);
        imageVertex(part.tile, fromBehind ? a0 : a1, b1, depth, direction);
        imageVertex(part.tile, fromBehind ? a1 : a0, b1, depth, direction);
    }

    /**
     * Helper to add a corner of a part of the image
     */
    private void imageVertex(Tile tile, double a, double b, double depth, Side direction) {
        vertex(a, b, depth, tile.u(placement.x(a, b)), tile.v(placement.y(a, b)), direction);
    }

    /**
     * Helper to get the direction for surfaces that must keep their original colors
     */
    private Side imageDirection() {
        // Minecraft darkens surfaces depending on their direction, which would change the colors of the image.
        // Only surfaces that point up keep their colors, but shader packs need the real direction
        if (!shaderPack) return Side.UP;
        return fromBehind ? normal.opposite() : normal;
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
        // Leave out what points away from the player, otherwise it would be visible through transparent blocks.
        // Shader packs also draw from the view of the sun, so they need everything
        Vector3d toViewer = new Vector3d(viewer.position()).sub(onPainting(a0, b0)).sub(normal.vector().mul(c0));
        if (!shaderPack && toViewer.dot(direction.vector()) <= 0) return;

        // A white background has to be really white
        Side lighting = plain && direction == normal ? imageDirection() : direction;
        vertex(a0, b0, c0, 0, height, lighting);
        vertex(a1, b1, c1, width, height, lighting);
        vertex(a2, b2, c2, width, 0, lighting);
        vertex(a3, b3, c3, 0, 0, lighting);
    }

    private void vertex(double a, double b, double c, double u, double v, Side direction) {
        target.vertex(right.x * a + up.x * b + normal.x * c, right.y * a + up.y * b + normal.y * c, right.z * a + up.z * b + normal.z * c,
                u, v, direction);
    }
}
