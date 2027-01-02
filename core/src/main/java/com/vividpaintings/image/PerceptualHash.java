// `PerceptualHash.java`: Describes what an image looks like with a single number, similar images have similar numbers
package com.vividpaintings.image;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The image is reduced to a few gray pixels and split into waves. Each bit tells whether one of the longest waves is strong.
 * <br>Compressing or scaling an image nearly only changes the short waves, so most bits stay the same.
 * It can not recognize images that were rotated, mirrored or cut off by a lot
 */
public final class PerceptualHash {
    // The number of characters of the text, each one stands for four bits
    public static final int LENGTH = 16;

    // The image is reduced to this side length
    private static final int SIZE = 32;

    // The number of waves that are used in both directions
    private static final int WAVES = 8;

    // Enough pixels to calculate the average color of each reduced pixel
    private static final int COARSE = 512;

    // Images whose waves are weaker than this are nearly empty, so their bits would only be random
    private static final double MIN_STRENGTH = 1;

    private static final Pattern VALID = Pattern.compile("([0-9a-f]{" + LENGTH + "})?");

    private PerceptualHash() {
    }

    /**
     * Calculate the number of an image, it has to be the original, as a preview could show something else
     * @return the number as a text, empty if the image shows nearly nothing
     */
    public static String of(ImageFile file) throws IOException {
        return of(ImageCodec.decodeCoarse(file, COARSE));
    }

    /**
     * Calculate the number from the pixels, see above
     */
    static String of(PixelBuffer pixels) {
        // 1. Get the average brightness of each part of the image
        PixelBuffer small = enlarged(pixels);
        small = small.scaled(SIZE, SIZE);
        double[][] gray = new double[SIZE][SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                gray[y][x] = brightness(small.pixels()[y * SIZE + x]);
            }
        }

        // 2. Split it into waves with a discrete cosine transform. The very first one is only the average brightness
        double[] waves = new double[WAVES * WAVES];
        for (int v = 0; v < WAVES; v++) {
            for (int u = 0; u < WAVES; u++) {
                waves[v * WAVES + u] = strength(gray, u + (v == 0 ? 1 : 0), v);
            }
        }

        // 3. Compare each of them with the one in the middle
        double[] sorted = waves.clone();
        Arrays.sort(sorted);
        double middle = (sorted[waves.length / 2 - 1] + sorted[waves.length / 2]) / 2;
        long bits = 0;
        double strongest = 0;
        for (int i = 0; i < waves.length; i++) {
            bits |= waves[i] > middle ? 1L << i : 0;
            strongest = Math.max(strongest, Math.abs(waves[i]));
        }
        return strongest < MIN_STRENGTH ? "" : String.format(Locale.ROOT, "%016x", bits);
    }

    /**
     * Helper to make a tiny image large enough, as `PixelBuffer.scaled` can only make it smaller
     */
    private static PixelBuffer enlarged(PixelBuffer pixels) {
        int width = Math.max(SIZE, pixels.width());
        int height = Math.max(SIZE, pixels.height());
        if (width == pixels.width() && height == pixels.height()) return pixels;

        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                out[y * width + x] = pixels.pixels()[y * pixels.height() / height * pixels.width() + x * pixels.width() / width];
            }
        }
        return new PixelBuffer(width, height, out);
    }

    /**
     * Helper to get the brightness of a pixel from 0 to 255 as it looks in front of something white
     */
    private static double brightness(int color) {
        double alpha = (color >>> 24) / 255.0;
        double gray = 0.299 * (color >> 16 & 255) + 0.587 * (color >> 8 & 255) + 0.114 * (color & 255);
        return gray * alpha + 255 * (1 - alpha);
    }

    /**
     * Helper to find out how much of a wave is in the image
     * @param u The number of half waves from left to right
     * @param v The number of half waves from top to bottom
     */
    private static double strength(double[][] gray, int u, int v) {
        double sum = 0;
        for (int y = 0; y < SIZE; y++) {
            double vertical = Math.cos((2 * y + 1) * v * Math.PI / (2 * SIZE));
            for (int x = 0; x < SIZE; x++) {
                sum += gray[y][x] * vertical * Math.cos((2 * x + 1) * u * Math.PI / (2 * SIZE));
            }
        }
        // All waves with an equal strength have the same height afterward
        return sum * 2 / (SIZE * SIZE) * (v == 0 || u == 0 ? 1 : Math.sqrt(2));
    }

    /**
     * Check whether a text can be one of these numbers, or empty
     */
    public static boolean isValid(String text) {
        return VALID.matcher(text).matches();
    }

    /**
     * Get the number of bits that are different, from 0 to 64
     * @return the difference, or the largest one if one of the images is unknown
     */
    public static int difference(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return Long.SIZE;
        return Long.bitCount(Long.parseUnsignedLong(a, 16) ^ Long.parseUnsignedLong(b, 16));
    }
}
