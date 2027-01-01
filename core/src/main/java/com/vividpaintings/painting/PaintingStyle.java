// `PaintingStyle.java`: How a painting looks on the wall, independent of its image
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The look of a painting, this is everything a player can change in the menu
 * <br>Some values are already part of the format but have no effect yet, they are marked with (*)
 * @param width      Width in blocks
 * @param height     Height in blocks
 * @param alignment  How the image is fitted into the blocks (*)
 * @param rotation   How often the image is rotated clockwise by 90 degrees (*)
 * @param mirror     Whether the image is mirrored (*)
 * @param offsetX    How far the painting is moved to the right, in 1/16 blocks (*)
 * @param offsetY    How far the painting is moved up, in 1/16 blocks (*)
 * @param frame      ID of the block the frame is made of, empty for no frame
 * @param background What is visible behind the image, one of the constants below or the ID of a block (*)
 * @param glow       Whether it is brighter than its surroundings
 * @param flat       Whether only the image is shown, like a sticker without a canvas
 * @param twoSided   Whether a sticker can be seen from behind (*)
 * @param filter     How the pixels look up close (*)
 */
public record PaintingStyle(int width, int height, Alignment alignment, int rotation, Mirroring mirror, int offsetX, int offsetY,
                            String frame, String background, Glow glow, boolean flat, boolean twoSided, Filter filter) {
    // The maximum side length in blocks
    public static final int MAX_SIZE = 16;

    // How far the frame covers the area of the painting on each side, in blocks
    public static final double FRAME_WIDTH = 1 / 16.0;

    // The background if it is not a block
    public static final String TRANSPARENT = "transparent";
    public static final String WHITE = "white";
    public static final String BLACK = "black";

    // The block behind every image
    public static final String CANVAS = "minecraft:white_wool";

    // The blocks a frame can be made of, each Minecraft version only offers the ones it has
    public static final List<String> FRAMES = List.of(
            "minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks", "minecraft:jungle_planks",
            "minecraft:acacia_planks", "minecraft:dark_oak_planks", "minecraft:mangrove_planks", "minecraft:cherry_planks",
            "minecraft:bamboo_planks", "minecraft:crimson_planks", "minecraft:warped_planks", "minecraft:stripped_dark_oak_log",
            "minecraft:gold_block", "minecraft:iron_block", "minecraft:copper_block", "minecraft:netherite_block",
            "minecraft:diamond_block", "minecraft:emerald_block", "minecraft:quartz_block", "minecraft:smooth_stone",
            "minecraft:polished_deepslate", "minecraft:polished_blackstone", "minecraft:white_concrete", "minecraft:black_concrete"
    );

    // The longest ID of a block
    private static final int MAX_ID = 128;

    // The ID of a block, always with the name of its mod
    private static final Predicate<String> BLOCK_ID = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+\\z").asPredicate();

    // The largest offset in both directions, in 1/16 blocks
    private static final int MAX_OFFSET = MAX_SIZE * 16;

    public static final PaintingStyle DEFAULT = new PaintingStyle(1, 1, Alignment.FIT, 0, Mirroring.NONE, 0, 0,
            FRAMES.get(0), CANVAS, Glow.OFF, false, false, Filter.DEFAULT);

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
            .build(v -> new PaintingStyle(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(),
                    v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Alignment {
        FIT, // The painting gets smaller until it has the shape of the image
        STRETCH,
        FILL, // The image keeps its shape, the empty space shows the background
        CROP
    }

    public enum Mirroring {
        NONE,
        HORIZONTAL,
        VERTICAL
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

    private static boolean isFrame(String id) {
        return id.isEmpty() || FRAMES.contains(id);
    }

    private static boolean isBackground(String value) {
        return value.equals(TRANSPARENT) || value.equals(WHITE) || value.equals(BLACK) || BLOCK_ID.test(value);
    }

    public PaintingStyle withSize(int newWidth, int newHeight) {
        return new PaintingStyle(newWidth, newHeight, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, flat, twoSided, filter);
    }

    public PaintingStyle withFrame(String value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, value, background, glow, flat, twoSided, filter);
    }

    public PaintingStyle withGlow(Glow value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, value, flat, twoSided, filter);
    }

    public PaintingStyle withFlat(boolean value) {
        return new PaintingStyle(width, height, alignment, rotation, mirror, offsetX, offsetY, frame, background, glow, value, twoSided, filter);
    }

    public boolean hasFrame() {
        return !frame.isEmpty() && !flat;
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
