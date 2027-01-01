// `ImageLimits.java`: Protects against images that need too much space or memory
package com.vividpaintings.image;

import java.io.IOException;

/**
 * The limits of a server for uploads
 * @param maxSide     The largest side length in pixels
 * @param maxPixels   The largest number of pixels
 * @param maxFileSize The largest file in bytes
 */
public record ImageLimits(int maxSide, int maxPixels, int maxFileSize) {
    // The hardest limit for the side length of an image, bigger ones do not fit into a Java array
    public static final int MAX_SIDE = 32768;

    // Space for headers and a color profile
    private static final int HEADER_SIZE = 256 * 1024;

    // Data that can not be compressed gets a little bigger
    private static final double OVERHEAD = 1.02;

    // The most bytes per pixel of all formats, these are PNG files with 16 bits per channel
    private static final int MAX_BYTES_PER_PIXEL = 8;

    // Memory that always stays free for the game itself
    private static final long RESERVE = 64L * 1024 * 1024;

    /**
     * Thrown instead of running out of memory
     */
    public static final class NotEnoughMemoryException extends IOException {
        private NotEnoughMemoryException(String message) {
            super(message);
        }
    }

    /**
     * Thrown if an image has too many pixels
     */
    public static final class TooLargeException extends IOException {
        private TooLargeException(String message) {
            super(message);
        }
    }

    /**
     * Get the largest file that makes sense for a number of pixels
     */
    static long maxFileSize(long pixels, double bytesPerPixel) {
        return (long) (pixels * bytesPerPixel * OVERHEAD) + HEADER_SIZE;
    }

    /**
     * Get the largest file that makes sense for an image whose format is still unknown
     */
    public static long maxFileSize(int width, int height) {
        return maxFileSize((long) width * height, MAX_BYTES_PER_PIXEL);
    }

    /**
     * Check whether an image has an allowed size in pixels
     */
    public boolean allows(int width, int height) {
        return width <= maxSide && height <= maxSide && (long) width * height <= maxPixels;
    }

    /**
     * Check an image before decoding it
     * @throws IOException if it has too many pixels
     */
    public void check(int width, int height) throws IOException {
        if (!allows(width, height)) throw new TooLargeException("An image with " + width + "x" + height + " pixels is too large");
    }

    /**
     * Check whether there is enough memory for something big
     * @param needed Bytes that are needed
     * @throws IOException if not, this is much better than crashing the game
     */
    public static void checkMemory(long needed) throws IOException {
        Runtime runtime = Runtime.getRuntime();
        if (free(runtime) < needed + RESERVE) {
            // Most of the used memory is usually garbage
            System.gc();
        }
        if (free(runtime) < needed + RESERVE) {
            throw new NotEnoughMemoryException("Not enough memory, " + needed / 1024 / 1024 + " MB are needed");
        }
    }

    private static long free(Runtime runtime) {
        return runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
    }
}
