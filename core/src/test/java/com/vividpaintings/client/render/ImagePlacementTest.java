// `ImagePlacementTest.java`: Tests that every pixel is at the right place after rotating, mirroring and cutting off an image
package com.vividpaintings.client.render;

import com.vividpaintings.client.tile.TileSelector;
import com.vividpaintings.image.Hash;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingLayout;
import com.vividpaintings.painting.PaintingStyle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImagePlacementTest {
    private static final int WIDTH = 6;
    private static final int HEIGHT = 4;

    private static final Artwork ARTWORK = new Artwork(Hash.of(new byte[1]), "", WIDTH, HEIGHT, false);

    /**
     * Create an image where every pixel contains its own position
     */
    private static int[][] image() {
        int[][] rows = new int[HEIGHT][WIDTH];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                rows[y][x] = y * WIDTH + x;
            }
        }
        return rows;
    }

    /**
     * Rotate an image clockwise in the simplest way: the first column becomes the first row, read from bottom to top
     */
    private static int[][] rotate(int[][] rows) {
        int[][] rotated = new int[rows[0].length][rows.length];
        for (int y = 0; y < rotated.length; y++) {
            for (int x = 0; x < rotated[0].length; x++) {
                rotated[y][x] = rows[rows.length - 1 - x][y];
            }
        }
        return rotated;
    }

    private static int[][] mirror(int[][] rows, PaintingStyle.Mirroring mirror) {
        int[][] mirrored = new int[rows.length][rows[0].length];
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[0].length; x++) {
                int fromX = mirror == PaintingStyle.Mirroring.HORIZONTAL ? rows[0].length - 1 - x : x;
                int fromY = mirror == PaintingStyle.Mirroring.VERTICAL ? rows.length - 1 - y : y;
                mirrored[y][x] = rows[fromY][fromX];
            }
        }
        return mirrored;
    }

    @Test
    void everyCombinationIsCorrect() {
        for (PaintingStyle.Alignment alignment : PaintingStyle.Alignment.values()) {
            for (PaintingStyle.Mirroring mirror : PaintingStyle.Mirroring.values()) {
                int[][] rows = image();
                for (int rotation = 0; rotation < 4; rotation++) {
                    PaintingStyle style = PaintingStyle.DEFAULT.withSize(3, 3).withAlignment(alignment).withRotation(rotation).withMirror(mirror);
                    PaintingLayout layout = PaintingLayout.of(ARTWORK, style);
                    ImagePlacement placement = ImagePlacement.of(ARTWORK, style, layout);
                    checkPixels(mirror(rows, mirror), placement, layout);
                    rows = rotate(rows);
                }
            }
        }
    }

    /**
     * A helper function to compare the position of each pixel with the expected image
     */
    private static void checkPixels(int[][] expected, ImagePlacement placement, PaintingLayout layout) {
        for (int row = 0; row < expected.length; row++) {
            for (int column = 0; column < expected[0].length; column++) {
                // The center of this pixel on the painting
                double a = ((column + 0.5) / expected[0].length - 0.5) * layout.imageWidth();
                double b = (0.5 - (row + 0.5) / expected.length) * layout.imageHeight();
                int x = (int) placement.x(a, b);
                int y = (int) placement.y(a, b);
                assertEquals(expected[row][column], y * WIDTH + x);
                // And back again
                assertEquals(a, placement.a(placement.x(a, b), placement.y(a, b)), 1e-9);
                assertEquals(b, placement.b(placement.x(a, b), placement.y(a, b)), 1e-9);
            }
        }
    }

    @Test
    void croppedPartsAreKnown() {
        // The image is 1.5 times as wide as high, so a sixth of it is cut off on the left and on the right
        PaintingStyle style = PaintingStyle.DEFAULT.withFrame("").withSize(3, 3).withAlignment(PaintingStyle.Alignment.CROP);
        for (int rotation = 0; rotation < 4; rotation++) {
            PaintingStyle rotated = style.withRotation(rotation);
            PaintingLayout layout = PaintingLayout.of(ARTWORK, rotated);
            TileSelector.Area area = ImagePlacement.of(ARTWORK, rotated, layout).visibleArea(layout);
            assertEquals(1, area.x0(), 1e-9);
            assertEquals(5, area.x1(), 1e-9);
            assertEquals(0, area.y0(), 1e-9);
            assertEquals(4, area.y1(), 1e-9);
            assertEquals(4.5, area.blocksWide(), 1e-9);
            assertEquals(3, area.blocksHigh(), 1e-9);
        }
    }
}
