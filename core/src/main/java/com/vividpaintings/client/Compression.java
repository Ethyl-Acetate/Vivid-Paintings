// `Compression.java`: How much an image is compressed before the upload
package com.vividpaintings.client;

import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;

import java.io.IOException;

/**
 * Describes what happens to an image
 * @param scale   The new side length in percent, 100 keeps the size
 * @param quality The quality of the JPEG file in percent, 100 stores the pixels as good as the original file.
 *                It has no effect on transparent images, as JPEG files can not store them
 */
public record Compression(int scale, int quality) {
    // The value for everything that is not compressed
    public static final int ORIGINAL = 100;

    // Uploads the original file
    public static final Compression NONE = new Compression(ORIGINAL, ORIGINAL);

    // Used if the size of a photo changes but not its quality. A PNG would be many times bigger than the original
    private static final int BEST_QUALITY = 95;

    /**
     * Check whether the original file is used
     */
    public boolean isOff() {
        return equals(NONE);
    }

    /**
     * Check whether the image gets fewer pixels
     */
    boolean isSmaller() {
        return scale < ORIGINAL;
    }

    /**
     * Helper to get the new length of a side
     */
    private int scaled(int side) {
        return Math.max(1, (int) ((long) side * scale / ORIGINAL));
    }

    /**
     * Get the limits for an image before it is made smaller, if it fits into them the result has an allowed size
     */
    ImageLimits before(ImageLimits limits) {
        double factor = (double) ORIGINAL / scale;
        int maxSide = (int) Math.min(ImageLimits.MAX_SIDE, limits.maxSide() * factor);
        int maxPixels = (int) Math.min(Integer.MAX_VALUE, limits.maxPixels() * factor * factor);
        return new ImageLimits(Math.max(limits.maxSide(), maxSide), Math.max(limits.maxPixels(), maxPixels), limits.maxFileSize());
    }

    /**
     * Create the compressed file
     * @param lossy Whether the original file already lost some details
     * @return      a PNG or a JPEG file
     */
    byte[] encode(PixelBuffer pixels, boolean lossy) throws IOException {
        PixelBuffer result = pixels;
        if (isSmaller()) {
            int width = scaled(pixels.width());
            int height = scaled(pixels.height());
            ImageLimits.checkMemory((long) width * height * Integer.BYTES);
            result = pixels.scaled(width, height);
        }

        // PNG is lossless, so nothing gets worse
        boolean jpeg = quality < ORIGINAL || lossy && isSmaller();
        if (!jpeg || result.hasAlpha()) return ImageCodec.encodePng(result);
        return ImageCodec.encodeJpeg(result, Math.min(quality, BEST_QUALITY));
    }
}
