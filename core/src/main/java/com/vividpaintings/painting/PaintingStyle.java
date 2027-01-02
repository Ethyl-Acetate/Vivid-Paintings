// `PaintingStyle.java`: How a painting looks on the wall, independent of its image
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The look of a painting, this is everything a player can change in the menu
 * @param width      Width in blocks
 * @param height     Height in blocks
 * @param alignment  How the image is fitted into the blocks
 * @param rotation   How often the image is rotated clockwise by 90 degrees
 * @param mirror     Whether the image is mirrored, this happens after the rotation
 * @param offsetX    How far the painting is moved to the right, in 1/16 blocks
 * @param offsetY    How far the painting is moved up, in 1/16 blocks
 * @param frame      ID of the block the frame is made of, empty for no frame
 * @param background What is visible behind the image, one of the constants below or the ID of a block
 * @param glow       Whether it is brighter than its surroundings
 * @param flat       Whether only the image is shown, like a sticker without a canvas
 * @param twoSided   Whether the image can be seen from behind, has no effect if there is a background
 * @param filter     How the pixels look up close
 * @param window     Which part of the image is visible, only used by `Alignment.CROP`
 * @param coloring   How the colors of the image are changed
 */
public record PaintingStyle(int width, int height, Alignment alignment, int rotation, Mirroring mirror, int offsetX, int offsetY,
                            String frame, String background, Glow glow, boolean flat, boolean twoSided, Filter filter,
                            CropWindow window, Coloring coloring) {
    // The maximum side length in blocks
    public static final int MAX_SIZE = 16;

    // How far the frame covers the area of the painting on each side, in blocks
    public static final double FRAME_WIDTH = 1 / 16.0;

    // The background if it is not a block
    public static final String TRANSPARENT = "transparent";
    public static final String WHITE = "white";
    public static final String BLACK = "black";

    // The normal background, also used if there is no image yet
    public static final String CANVAS = "minecraft:white_wool";

    // Blocks that look good as a frame, they are offered first. Each Minecraft version only offers the ones it has
    public static final List<String> FRAMES = List.of(
            "minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks", "minecraft:jungle_planks",
            "minecraft:acacia_planks", "minecraft:dark_oak_planks", "minecraft:mangrove_planks", "minecraft:cherry_planks",
            "minecraft:bamboo_planks", "minecraft:crimson_planks", "minecraft:warped_planks", "minecraft:stripped_dark_oak_log",
            "minecraft:gold_block", "minecraft:iron_block", "minecraft:copper_block", "minecraft:netherite_block",
            "minecraft:diamond_block", "minecraft:emerald_block", "minecraft:quartz_block", "minecraft:smooth_stone",
            "minecraft:polished_deepslate", "minecraft:polished_blackstone", "minecraft:white_concrete", "minecraft:black_concrete"
    );

    // The longest ID of a block
    static final int MAX_ID = 128;

    // The ID of a block, always with the name of its mod
    private static final Predicate<String> BLOCK_ID = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+\\z").asPredicate();

    // Steps per block when moving a painting
    public static final int STEPS = 16;

    // The largest offset in both directions. `PaintingShape` has a stricter limit, which depends on the size
    public static final int MAX_OFFSET = MAX_SIZE * STEPS;

    public static final PaintingStyle DEFAULT = new PaintingStyle(1, 1, Alignment.FIT, 0, Mirroring.NONE, 0, 0,
            FRAMES.get(0), CANVAS, Glow.OFF, false, false, Filter.DEFAULT, CropWindow.DEFAULT, Coloring.DEFAULT);

    public static final Schema<PaintingStyle> SCHEMA = Schema.<PaintingStyle>builder()
            .add("Width", Type.integer(1, MAX_SIZE), DEFAULT.width, PaintingStyle::width)
            .add("Height", Type.integer(1, MAX_SIZE), DEFAULT.height, PaintingStyle::height)
            .add("Alignment", Type.choice(Alignment.class), DEFAULT.alignment, PaintingStyle::alignment)
            .add("Rotation", Type.integer(0, 3), DEFAULT.rotation, PaintingStyle::rotation)
            .add("Mirror", Type.choice(Mirroring.class), DEFAULT.mirror, PaintingStyle::mirror)
            .add("OffsetX", Type.integer(-MAX_OFFSET, MAX_OFFSET), DEFAULT.offsetX, PaintingStyle::offsetX)
            .add("OffsetY", Type.integer(-MAX_OFFSET, MAX_OFFSET), DEFAULT.offsetY, PaintingStyle::offsetY)
            .add("Frame", Type.text(MAX_ID, PaintingStyle::isFrame), "", PaintingStyle::frame)
            .add("Background", Type.text(MAX_ID, PaintingStyle::isBackground), DEFAULT.background, PaintingStyle::background)
            .add("Glow", Type.choice(Glow.class), DEFAULT.glow, PaintingStyle::glow)
            .add("Flat", Type.bool(), DEFAULT.flat, PaintingStyle::flat)
            .add("TwoSided", Type.bool(), DEFAULT.twoSided, PaintingStyle::twoSided)
            .add("Filter", Type.choice(Filter.class), DEFAULT.filter, PaintingStyle::filter)
            .add("Window", CropWindow.SCHEMA, DEFAULT.window, PaintingStyle::window)
            .add("Coloring", Coloring.SCHEMA, DEFAULT.coloring, PaintingStyle::coloring)
            .build(v -> new PaintingStyle(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(),
                    v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Alignment {
        FIT, // The painting gets smaller until it has the shape of the image
        STRETCH, // The image takes the shape of the painting
        FILL, // The image keeps its shape, the empty space shows the background
        CROP // The image keeps its shape and everything outside of the painting is cut off
    }

    public enum Mirroring {
        NONE,
        HORIZONTAL, // Left and right are swapped
        VERTICAL // Top and bottom are swapped
    }

    public enum Glow {
        OFF,
        IMAGE, // The image keeps its original colors in the dark
        LIGHT // It also lights up its surroundings
    }

    public enum Filter {
        DEFAULT, // Follows the settings of each player
        SHARP,
        SMOOTH
    }

    /**
     * Check whether a text can be the ID of a block, it does not have to exist
     */
    public static boolean isBlock(String id) {
        return id.length() <= MAX_ID && BLOCK_ID.test(id);
    }

    /**
     * Check whether this can be the ID of a block for the frame
     */
    static boolean isFrame(String id) {
        return id.isEmpty() || isBlock(id);
    }

    /**
     * Check whether this is a color or can be the ID of a block
     */
    static boolean isBackground(String value) {
        return value.equals(TRANSPARENT) || value.equals(WHITE) || value.equals(BLACK) || isBlock(value);
    }

    public PaintingStyle withSize(int newWidth, int newHeight) {
        return new PaintingStyle(newWidth, newHeight, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withAlignment(Alignment value) {
        return new PaintingStyle(width, height, value, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withRotation(int value) {
        return new PaintingStyle(width, height, alignment, value, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withMirror(Mirroring value) {
        return new PaintingStyle(width, height, alignment, rotation, value, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withOffset(int newX, int newY) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, newX, newY, frame, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withFrame(String value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, value, background, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withBackground(String value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, value, glow, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withGlow(Glow value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, value, flat, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withFlat(boolean value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, value, twoSided, filter,
                window, coloring);
    }

    public PaintingStyle withTwoSided(boolean value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, value, filter,
                window, coloring);
    }

    public PaintingStyle withFilter(Filter value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, value,
                window, coloring);
    }

    public PaintingStyle withWindow(CropWindow value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                value, coloring);
    }

    public PaintingStyle withColoring(Coloring value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter,
                window, value);
    }

    /**
     * Go to the next way of mirroring the image
     */
    public PaintingStyle mirrored() {
        return withMirror(Mirroring.values()[(mirror.ordinal() + 1) % Mirroring.values().length]);
    }

    /**
     * Turn the image clockwise by 90 degrees, as seen by someone looking at the painting
     */
    public PaintingStyle turned() {
        // The image is mirrored after it was rotated, and in a mirror everything turns the other way around
        PaintingStyle turned = withRotation((rotation + (mirror == Mirroring.NONE ? 1 : 3)) % 4);
        // If the painting has the shape of the image, it turns together with it
        return alignment == Alignment.FIT ? turned.withSize(height, width) : turned;
    }

    /**
     * Find out where a point of the image is after rotating and mirroring it
     * @param u 0 for the left edge, 1 for the right one
     * @param v 0 for the upper edge, 1 for the lower one
     * @return  the same two numbers for the image as it hangs on the wall
     */
    public double[] toWall(double u, double v) {
        // 1. Rotate it clockwise, each time the left edge moves to the top
        for (int i = 0; i < rotation; i++) {
            double previous = u;
            u = 1 - v;
            v = previous;
        }

        // 2. Mirror the result
        if (mirror == Mirroring.HORIZONTAL) {
            u = 1 - u;
        } else if (mirror == Mirroring.VERTICAL) {
            v = 1 - v;
        }
        return new double[]{u, v};
    }

    /**
     * The opposite of `toWall`
     */
    public double[] fromWall(double u, double v) {
        // Everything has to be undone in the opposite order
        if (mirror == Mirroring.HORIZONTAL) {
            u = 1 - u;
        } else if (mirror == Mirroring.VERTICAL) {
            v = 1 - v;
        }
        for (int i = 0; i < rotation; i++) {
            double previous = u;
            u = v;
            v = 1 - previous;
        }
        return new double[]{u, v};
    }

    /**
     * Check whether width and height of the image are swapped by its rotation
     */
    public boolean isSideways() {
        return rotation % 2 == 1;
    }

    /**
     * Choose the size that matches the shape of an image best
     * @param side The longer side in blocks
     */
    public PaintingStyle fittedTo(Artwork artwork, int side) {
        int[] blocks = isSideways() ? fitBlocks(artwork.height(), artwork.width(), side) : fitBlocks(artwork.width(), artwork.height(), side);
        return withSize(blocks[0], blocks[1]);
    }

    public boolean hasFrame() {
        return !frame.isEmpty() && !flat;
    }

    /**
     * Check whether there is nothing behind the image, otherwise nobody can see it from there
     */
    public boolean hasOpenBack() {
        return flat || background.equals(TRANSPARENT);
    }

    /**
     * Check whether the image can be seen from both sides
     */
    public boolean isVisibleFromBehind() {
        return twoSided && hasOpenBack();
    }

    /**
     * Find the size in blocks that matches the shape of an image best
     * @param width  Width of the image
     * @param height Height of the image
     * @param side   The longer side in blocks
     * @return       Width and height in blocks
     */
    public static int[] fitBlocks(int width, int height, int side) {
        double ratio = (double) width / height;
        if (ratio >= 1) return new int[]{side, Math.clamp(Math.round(side / ratio), 1, side)};
        return new int[]{Math.clamp(Math.round(side * ratio), 1, side), side};
    }

    /**
     * Find the longer side in blocks where the shape of the image fits best, preferring sizes around 4 blocks
     */
    public static int bestSide(int width, int height) {
        int best = 1;
        double bestError = Double.MAX_VALUE;
        for (int side = 2; side <= 8; side++) {
            int[] blocks = fitBlocks(width, height, side);
            // How far the shape is off, plus a small penalty for unusual sizes
            double error = Math.abs(Math.log((double) width / height * blocks[1] / blocks[0])) + 0.01 * Math.abs(side - 4);
            if (error < bestError) {
                bestError = error;
                best = side;
            }
        }
        return best;
    }
}
