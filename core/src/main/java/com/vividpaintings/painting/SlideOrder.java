// `SlideOrder.java`: The random order of a slideshow, which is the same for everyone who knows its images
package com.vividpaintings.painting;

/**
 * Every image is shown once before a new round with another order starts.
 * <br>The server and all clients calculate the same order on their own, so nothing has to be sent.
 * Different versions of Java could shuffle in different ways, that's why we do not use their methods
 */
final class SlideOrder {
    // Constants of the random number generator SplitMix64
    private static final long INCREMENT = 0x9E3779B97F4A7C15L;
    private static final long FACTOR_A = 0xBF58476D1CE4E5B9L;
    private static final long FACTOR_B = 0x94D049BB133111EBL;

    private SlideOrder() {
    }

    /**
     * Find out which image is shown after a number of changes
     * @param step  The number of changes since the start, it can also be negative
     * @param count The number of images
     * @param seed  Decides about the order
     */
    static int at(long step, int count, long seed) {
        int position = Math.floorMod(step, count);
        // With two images they can only take turns, everything else would show one of them twice in a row
        if (count <= 2) return position;

        long round = Math.floorDiv(step, (long) count);
        int[] order = shuffled(round, count, seed);
        // A new round must not start with the image that was just visible.
        // The last image of a round never changes here, as there are at least three
        if (order[0] == shuffled(round - 1, count, seed)[count - 1]) {
            int first = order[0];
            order[0] = order[1];
            order[1] = first;
        }
        return order[position];
    }

    /**
     * A helper function to bring the numbers of all images into a random order, each order is equally likely
     */
    private static int[] shuffled(long round, int count, long seed) {
        int[] order = new int[count];
        for (int i = 0; i < count; i++) {
            order[i] = i;
        }

        long state = mix(seed ^ mix(round));
        for (int i = count - 1; i > 0; i--) {
            state += INCREMENT;
            int j = (int) Math.floorMod(mix(state), (long) i + 1);
            int temp = order[i];
            order[i] = order[j];
            order[j] = temp;
        }
        return order;
    }

    /**
     * Helper to turn a number into a random one
     */
    private static long mix(long value) {
        long mixed = (value ^ value >>> 30) * FACTOR_A;
        mixed = (mixed ^ mixed >>> 27) * FACTOR_B;
        return mixed ^ mixed >>> 31;
    }
}
