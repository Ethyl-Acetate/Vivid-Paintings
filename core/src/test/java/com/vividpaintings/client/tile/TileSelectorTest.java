// `TileSelectorTest.java`: Checks that the chosen tiles always look sharp and leave no holes
package com.vividpaintings.client.tile;

import com.vividpaintings.image.Pyramid;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TileSelectorTest {
    // The size of the screen in pixels
    private static final int SCREEN_WIDTH = 1920;
    private static final int SCREEN_HEIGHT = 1080;

    // Screen pixels that a length of one block covers at a distance of one block
    private static final double FOCAL = SCREEN_HEIGHT / 2.0 / Math.tan(Math.toRadians(35));

    /**
     * Shoot rays through random pixels of random views and check the tile that each of them hits
     */
    @Test
    void everyPixelIsCoveredAndSharp() {
        Random random = new Random(1);
        int hits = 0;

        for (int i = 0; i < 3000; i++) {
            // 1. Create an image and a camera that looks roughly at it
            int width = 1 + random.nextInt(8192);
            int height = 1 + random.nextInt(8192);
            double blocksWide = 1 + random.nextInt(16);
            // Some images are stretched, and some are cut off at all sides
            double blocksHigh = blocksWide * height / width * (random.nextBoolean() ? 1 : random.nextDouble(0.4, 2.5));
            boolean cropped = random.nextBoolean();
            TileSelector.Area area = new TileSelector.Area(width, height, blocksWide, blocksHigh, cropped ? width * 0.2 : 0, cropped ? height * 0.3 : 0,
                    cropped ? width * 0.7 : width, cropped ? height * 0.9 : height);
            double x = random.nextDouble(-3, blocksWide + 3);
            double y = random.nextDouble(-3, blocksHigh + 3);
            double z = Math.exp(random.nextDouble(Math.log(0.1), Math.log(40)));
            double[] forward = normalize(random.nextDouble(blocksWide) - x, random.nextDouble(blocksHigh) - y, -z);
            double[] right = normalize(-forward[2], 0, forward[0]);
            double[] down = {forward[1] * right[2] - forward[2] * right[1], forward[2] * right[0] - forward[0] * right[2], forward[0] * right[1] - forward[1] * right[0]};

            // 2. Select the tiles
            Set<Long> tiles = new HashSet<>();
            TileSelector.View view = view(x, y, z, new Vector3d(right), new Vector3d(down), new Vector3d(forward));
            boolean sharp = TileSelector.select(area, 0, view, (level, tx, ty) -> assertTrue(tiles.add(Tile.key(level, tx, ty))));
            assertTrue(sharp);

            // 3. Check random pixels
            for (int j = 0; j < 200; j++) {
                double sx = random.nextDouble(-SCREEN_WIDTH / 2.0, SCREEN_WIDTH / 2.0) / FOCAL;
                double sy = random.nextDouble(-SCREEN_HEIGHT / 2.0, SCREEN_HEIGHT / 2.0) / FOCAL;
                double dz = forward[2] + right[2] * sx + down[2] * sy;
                // This ray never reaches the wall
                if (dz >= 0) continue;

                double depth = z / -dz;
                double px = (x + (forward[0] + right[0] * sx + down[0] * sy) * depth) * width / blocksWide;
                double py = (y + (forward[1] + right[1] * sx + down[1] * sy) * depth) * height / blocksHigh;
                // This ray misses the image
                if (px < area.x0() || py < area.y0() || px >= area.x1() || py >= area.y1()) continue;

                double texelsPerBlock = Math.min(width / blocksWide, height / blocksHigh);

                int found = 0;
                for (int level = 0; level <= Pyramid.topLevel(width, height); level++) {
                    long span = (long) Pyramid.TILE << level;
                    if (tiles.contains(Tile.key(level, (int) (px / span), (int) (py / span)))) {
                        found++;
                        // One texel per pixel, except when the original itself has less
                        assertTrue(level == 0 || texelsPerBlock / (1L << level) >= FOCAL / depth * 0.999, "Blurry at level " + level);
                    }
                }
                assertEquals(1, found);
                hits++;
            }
        }
        // Make sure that the test did test something
        assertTrue(hits > 50000, "Only " + hits + " hits");
    }

    /**
     * The number of tiles must depend on the screen, not on the size of the image
     */
    @Test
    void largeImagesNeedFewTiles() {
        for (double z = 0.2; z < 60; z *= 1.1) {
            int[] count = new int[1];
            TileSelector.View view = view(8, 8, z, new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, -1));
            TileSelector.select(TileSelector.Area.whole(8192, 8192, 16, 16), 0, view, (level, tx, ty) -> count[0]++);
            assertTrue(count[0] <= 200, count[0] + " tiles at " + z);
        }
    }

    /**
     * Parts that are cut off must not be loaded
     */
    @Test
    void hiddenPartsAreLeftOut() {
        TileSelector.View view = view(8, 8, 1, new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, -1));
        TileSelector.Area area = new TileSelector.Area(8192, 8192, 16, 16, 4096, 4096, 4352, 4352);
        Set<Long> tiles = new HashSet<>();
        TileSelector.select(area, 0, view, (level, tx, ty) -> tiles.add(Tile.key(level, tx, ty)));
        assertEquals(Set.of(Tile.key(0, 16, 16)), tiles);
    }

    private static TileSelector.View view(double x, double y, double z, Vector3d right, Vector3d down, Vector3d forward) {
        return new TileSelector.View(new Vector3d(x, y, z), right, down, forward,
                Math.atan(SCREEN_WIDTH / 2.0 / FOCAL), Math.atan(SCREEN_HEIGHT / 2.0 / FOCAL), FOCAL);
    }

    private static double[] normalize(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        return new double[]{x / length, y / length, z / length};
    }
}
