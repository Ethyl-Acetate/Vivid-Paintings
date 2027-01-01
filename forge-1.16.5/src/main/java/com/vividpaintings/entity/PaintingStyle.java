// `PaintingStyle.java`: How a painting looks on the wall, independent of its image
package com.vividpaintings.entity;

import net.minecraft.network.PacketBuffer;

import java.util.List;

/**
 * The look of a painting
 * @param width   Width in blocks
 * @param height  Height in blocks
 * @param frame   Name of the vanilla block the frame is made of, empty for no frame
 * @param glowing Whether it is shown at full brightness
 * @param flat    Whether only the image is shown, like a sticker without a canvas
 */
public record PaintingStyle(int width, int height, String frame, boolean glowing, boolean flat) {
    // The maximum side length in blocks
    public static final int MAX_SIZE = 16;

    // How far the frame covers the area of the painting on each side, in blocks
    public static final double FRAME_WIDTH = 1 / 16.0;

    // Vanilla blocks a frame can be made of, newer Minecraft versions have a few more
    public static final List<String> FRAMES = List.of(
            "oak_planks", "spruce_planks", "birch_planks", "jungle_planks", "acacia_planks", "dark_oak_planks",
            "crimson_planks", "warped_planks", "stripped_dark_oak_log", "gold_block", "iron_block", "netherite_block",
            "diamond_block", "emerald_block", "quartz_block", "smooth_stone", "polished_blackstone", "white_concrete", "black_concrete"
    );

    // The longest name of a frame
    private static final int MAX_FRAME = 64;

    public static final PaintingStyle DEFAULT = new PaintingStyle(1, 1, "oak_planks", false, false);

    public void write(PacketBuffer buf) {
        buf.writeVarInt(width);
        buf.writeVarInt(height);
        buf.writeUtf(frame, MAX_FRAME);
        buf.writeBoolean(glowing);
        buf.writeBoolean(flat);
    }

    public static PaintingStyle read(PacketBuffer buf) {
        return new PaintingStyle(buf.readVarInt(), buf.readVarInt(), buf.readUtf(MAX_FRAME), buf.readBoolean(), buf.readBoolean());
    }

    /**
     * Create a copy where all values are allowed, needed as packets can contain anything
     */
    public PaintingStyle sanitized() {
        return new PaintingStyle(Math.clamp(width, 1, MAX_SIZE), Math.clamp(height, 1, MAX_SIZE),
                FRAMES.contains(frame) ? frame : "", glowing, flat);
    }

    public PaintingStyle withSize(int newWidth, int newHeight) {
        return new PaintingStyle(newWidth, newHeight, frame, glowing, flat);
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
