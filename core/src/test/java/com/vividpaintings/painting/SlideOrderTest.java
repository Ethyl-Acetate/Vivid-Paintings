// `SlideOrderTest.java`: Tests the random order of slideshows
package com.vividpaintings.painting;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideOrderTest {
    /**
     * Each round contains every image once, and no image follows itself
     */
    @Test
    void everyImageIsShownOncePerRound() {
        for (int count = 1; count <= Slideshow.MAX_SLIDES; count++) {
            for (long seed = -5; seed < 5; seed++) {
                int last = -1;
                for (long round = -50; round < 50; round++) {
                    Set<Integer> shown = new HashSet<>();
                    for (int i = 0; i < count; i++) {
                        int index = SlideOrder.at(round * count + i, count, seed);
                        assertTrue(index >= 0 && index < count);
                        assertTrue(shown.add(index), "An image was shown twice in a round of " + count);
                        assertTrue(count == 1 || index != last, "An image was shown twice in a row of " + count);
                        last = index;
                    }
                }
            }
        }
    }

    /**
     * The order has to look random, so all orders have to appear equally often
     */
    @Test
    void allOrdersAreEquallyLikely() {
        Map<String, Integer> orders = new HashMap<>();
        int rounds = 60_000;
        for (int round = 0; round < rounds; round++) {
            StringBuilder order = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                order.append(SlideOrder.at(round * 4L + i, 4, 42));
            }
            orders.merge(order.toString(), 1, Integer::sum);
        }
        assertEquals(24, orders.size());
        for (Map.Entry<String, Integer> order : orders.entrySet()) {
            // 2500 times on average
            assertTrue(Math.abs(order.getValue() - rounds / 24) < 300, order + " is not as likely as the others");
        }
    }

    /**
     * All players have to see the same image, so this order must never depend on the version of Java or of this mod
     */
    @Test
    void orderStaysTheSame() {
        int[] order = new int[12];
        int[] other = new int[12];
        Arrays.setAll(order, i -> SlideOrder.at(i, 6, 1));
        Arrays.setAll(other, i -> SlideOrder.at(i, 6, 2));
        assertArrayEquals(EXPECTED, order);
        assertNotEquals(Arrays.toString(order), Arrays.toString(other));
    }

    // Calculated once with the first version
    private static final int[] EXPECTED = {4, 1, 5, 3, 0, 2, 1, 2, 0, 5, 4, 3};
}
