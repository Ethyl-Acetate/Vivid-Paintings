// `PerceptualHashTest.java`: Tests that similar images are recognized, and that different images are not mixed up
package com.vividpaintings.image;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerceptualHashTest {
    // The default setting of the server
    private static final int TOLERANCE = 8;

    /**
     * Create an image with some colored circles in front of a gradient, every seed results in another one
     */
    private static PixelBuffer picture(int width, int height, int seed) {
        Random random = new Random(seed);
        double[][] circles = new double[12][];
        int[] colors = new int[circles.length];
        for (int i = 0; i < circles.length; i++) {
            circles[i] = new double[]{random.nextDouble(), random.nextDouble(), 0.05 + random.nextDouble() * 0.2};
            colors[i] = random.nextInt() | 0xFF000000;
        }

        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double u = (x + 0.5) / width;
                double v = (y + 0.5) / height;
                int color = 0xFF000000 | (int) (u * 255) << 16 | (int) (v * 255) << 8 | 0x40;
                for (int i = 0; i < circles.length; i++) {
                    if (Math.hypot(u - circles[i][0], v - circles[i][1]) < circles[i][2]) {
                        color = colors[i];
                    }
                }
                pixels[y * width + x] = color;
            }
        }
        return new PixelBuffer(width, height, pixels);
    }

    /**
     * Helper to calculate the number of an image as it is stored on the server
     */
    private static String hashOf(byte[] file) throws IOException {
        return PerceptualHash.of(ImageFile.check(file));
    }

    /**
     * Small changes give the file another hash, but the image still looks the same
     */
    @Test
    void changedImagesAreRecognized() throws IOException {
        for (int seed = 0; seed < 20; seed++) {
            PixelBuffer original = picture(900, 600, seed);
            String look = hashOf(ImageCodec.encodePng(original));
            assertTrue(PerceptualHash.isValid(look) && look.length() == PerceptualHash.LENGTH);

            // 1. Compressed
            assertClose(look, hashOf(ImageFile.clean(ImageCodec.encodeJpeg(original, 30)).data()), "compressed " + seed);

            // 2. Smaller, also with a slightly different shape
            assertClose(look, hashOf(ImageCodec.encodePng(original.scaled(300, 200))), "smaller " + seed);
            assertClose(look, hashOf(ImageCodec.encodePng(original.scaled(890, 600))), "narrower " + seed);

            // 3. A few other pixels, and a bit darker
            int[] pixels = original.pixels().clone();
            for (int i = 0; i < 20 * 900; i++) {
                // A line of text at the bottom
                pixels[pixels.length - 1 - i] = i / 7 % 2 == 0 ? 0xFFFFFFFF : pixels[pixels.length - 1 - i];
            }
            assertClose(look, hashOf(ImageCodec.encodePng(new PixelBuffer(900, 600, pixels))), "with a text " + seed);
            int[] darker = Arrays.stream(original.pixels()).map(color -> 0xFF000000 | (color & 0xFEFEFE) >> 1).toArray();
            assertClose(look, hashOf(ImageCodec.encodePng(new PixelBuffer(900, 600, darker))), "darker " + seed);
        }
    }

    /**
     * Helper to check whether two images look nearly the same
     */
    private static void assertClose(String expected, String actual, String message) {
        int difference = PerceptualHash.difference(expected, actual);
        assertTrue(difference <= TOLERANCE, message + " has a difference of " + difference);
    }

    /**
     * Otherwise nearly everything would have to wait for a moderator
     */
    @Test
    void differentImagesAreNotSimilar() {
        List<String> looks = new ArrayList<>();
        for (int seed = 0; seed < 200; seed++) {
            looks.add(PerceptualHash.of(picture(120, 80, seed)));
        }
        int similar = 0;
        for (int i = 0; i < looks.size(); i++) {
            for (int j = 0; j < i; j++) {
                similar += PerceptualHash.difference(looks.get(i), looks.get(j)) <= TOLERANCE ? 1 : 0;
            }
        }
        assertEquals(0, similar, "All of these images are different");
    }

    /**
     * There is nothing to compare in an empty image, so it is never similar to anything
     */
    @Test
    void emptyImagesAreUnknown() {
        int[] white = new int[100 * 100];
        Arrays.fill(white, 0xFFFFFFFF);
        // Transparent pixels look white as well, no matter which color is behind them
        int[] transparent = new int[100 * 100];
        Arrays.setAll(transparent, i -> i & 0xFFFFFF);
        for (int[] pixels : new int[][]{white, transparent}) {
            assertEquals("", PerceptualHash.of(new PixelBuffer(100, 100, pixels)));
        }
        assertEquals(64, PerceptualHash.difference("", ""));
        assertEquals(64, PerceptualHash.difference("", "ffffffffffffffff"));
        assertEquals(64, PerceptualHash.difference("0000000000000000", "ffffffffffffffff"));
        assertEquals(1, PerceptualHash.difference("8000000000000000", "0000000000000000"));

        // Tiny images are allowed as well
        assertFalse(PerceptualHash.of(picture(5, 3, 1)).isEmpty());
        assertFalse(PerceptualHash.of(picture(2000, 4, 1)).isEmpty());
        for (String invalid : new String[]{"0", "00000000000000000", "G000000000000000", "-000000000000000"}) {
            assertFalse(PerceptualHash.isValid(invalid));
        }
        assertTrue(PerceptualHash.isValid(""));
    }
}
