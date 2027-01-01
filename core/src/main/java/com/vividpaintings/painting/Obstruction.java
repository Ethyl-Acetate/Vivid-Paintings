// `Obstruction.java`: Finds out whether blocks were placed in front of a painting
package com.vividpaintings.painting;

public enum Obstruction {
    NONE,
    PARTIAL, // Torches, glass and everything else that does not hide the painting completely, this can be on purpose
    FULL; // Blocks that nobody can look through, most likely a mistake

    // Blocks that overlap by less than this do not count, in blocks
    private static final double TOLERANCE = 1.0E-3;

    /**
     * Knows the blocks of the world
     */
    public interface World {
        /**
         * Tell how much a single block hides
         */
        Obstruction at(int x, int y, int z);
    }

    /**
     * Check all blocks that share their space with a painting
     * @return the worst case
     */
    public static Obstruction of(PaintingShape shape, World world) {
        Obstruction worst = NONE;
        for (int x = first(shape.minX()); x <= last(shape.maxX()); x++) {
            for (int y = first(shape.minY()); y <= last(shape.maxY()); y++) {
                for (int z = first(shape.minZ()); z <= last(shape.maxZ()); z++) {
                    Obstruction block = world.at(x, y, z);
                    // It can not get worse than this
                    if (block == FULL) return FULL;
                    if (block == PARTIAL) {
                        worst = PARTIAL;
                    }
                }
            }
        }
        return worst;
    }

    private static int first(double min) {
        return (int) Math.floor(min + TOLERANCE);
    }

    private static int last(double max) {
        return (int) Math.floor(max - TOLERANCE);
    }
}
