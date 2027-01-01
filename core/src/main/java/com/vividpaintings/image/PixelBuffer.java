// `PixelBuffer.java`: A plain ARGB image in memory, one level of an image pyramid
package com.vividpaintings.image;

public final class PixelBuffer {
    private final int width;
    private final int height;
    private final int[] pixels; // Row by row, `0xAARRGGBB`, not premultiplied

    public PixelBuffer(int width, int height, int[] pixels) {
        this.width = width;
        this.height = height;
        this.pixels = pixels;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int[] pixels() {
        return pixels;
    }

    /**
     * Check whether any pixel is not fully opaque
     * @return true if found, false if not
     */
    public boolean hasAlpha() {
        for (int color : pixels) {
            if (color >>> 24 != 255) return true;
        }
        return false;
    }

    /**
     * Create the next pyramid level with half the size, rounded up
     * <br>Rounding up keeps texel `i` of the result exactly above texels `2i` and `2i + 1`,
     * so no edge pixel is lost and the levels stay aligned
     * @return the smaller image
     */
    public PixelBuffer half() {
        int w = (width + 1) / 2;
        int h = (height + 1) / 2;
        int[] out = new int[w * h];

        for (int y = 0; y < h; y++) {
            // The last row is used twice if the height is odd
            int row0 = 2 * y * width;
            int row1 = Math.min(2 * y + 1, height - 1) * width;
            for (int x = 0; x < w; x++) {
                int x0 = 2 * x;
                int x1 = Math.min(x0 + 1, width - 1);
                out[y * w + x] = average(pixels[row0 + x0], pixels[row0 + x1], pixels[row1 + x0], pixels[row1 + x1]);
            }
        }
        return new PixelBuffer(w, h, out);
    }

    /**
     * Helper to average four colors
     * <br>Colors are weighted by their alpha, so invisible pixels do not bleed into visible ones
     */
    static int average(int a, int b, int c, int d) {
        int alphaA = a >>> 24;
        int alphaB = b >>> 24;
        int alphaC = c >>> 24;
        int alphaD = d >>> 24;
        int sum = alphaA + alphaB + alphaC + alphaD;

        // All opaque, which is by far the most common case
        if (sum == 4 * 255) {
            // Two channels are averaged at once, each has 16 bits so they never overflow into each other
            int rb = (a & 0xFF00FF) + (b & 0xFF00FF) + (c & 0xFF00FF) + (d & 0xFF00FF) + 0x020002;
            int g = (a & 0xFF00) + (b & 0xFF00) + (c & 0xFF00) + (d & 0xFF00) + 0x0200;
            return 0xFF000000 | (rb >> 2 & 0xFF00FF) | (g >> 2 & 0xFF00);
        }
        // All invisible, the color does not matter
        if (sum == 0) return 0;

        int red = 0;
        int green = 0;
        int blue = 0;
        for (int color : new int[]{a, b, c, d}) {
            int alpha = color >>> 24;
            red += (color >> 16 & 255) * alpha;
            green += (color >> 8 & 255) * alpha;
            blue += (color & 255) * alpha;
        }
        int half = sum / 2;
        return (sum + 2) / 4 << 24 | (red + half) / sum << 16 | (green + half) / sum << 8 | (blue + half) / sum;
    }
}
