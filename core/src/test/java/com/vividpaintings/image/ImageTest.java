// `ImageTest.java`: Tests that images survive the whole path from file to tiles without losing a single pixel
package com.vividpaintings.image;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageTest {
    /**
     * Helper to create an image of random noise, the worst case for every kind of compression
     */
    private static PixelBuffer noise(int width, int height, boolean alpha) {
        Random random = new Random(width * 31L + height);
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = alpha ? random.nextInt() : random.nextInt() | 0xFF000000;
        }
        return new PixelBuffer(width, height, pixels);
    }

    /**
     * Every pixel of every level has to come back exactly, also for odd sizes
     */
    @Test
    void tilesAreLossless(@TempDir Path dir) throws Exception {
        for (int[] size : new int[][]{{1, 1}, {256, 256}, {257, 255}, {1023, 700}, {1, 900}}) {
            PixelBuffer level = noise(size[0], size[1], true);
            int top = Pyramid.topLevel(size[0], size[1]);
            Path path = dir.resolve(size[0] + "x" + size[1]);
            TileFile.write(path, level, size[0], size[1], 0, top);

            try (TileFile file = TileFile.open(path)) {
                for (int l = 0; l <= top; l++) {
                    assertEquals(Pyramid.sizeAt(size[0], l), level.width());
                    for (int y = 0; y < level.height(); y += 7) {
                        for (int x = 0; x < level.width(); x++) {
                            // Skip most tiles reads by checking whole rows of a tile
                            if (x % Pyramid.TILE != 0) continue;
                            PixelBuffer tile = file.read(l, x / Pyramid.TILE, y / Pyramid.TILE);
                            int row = (y % Pyramid.TILE + Pyramid.BORDER) * tile.width() + Pyramid.BORDER;
                            for (int i = 0; i < tile.width() - 2 * Pyramid.BORDER; i++) {
                                assertEquals(level.pixels()[y * level.width() + x + i], tile.pixels()[row + i]);
                            }
                        }
                    }
                    level = level.half();
                }
            }
        }
    }

    /**
     * The border has to hold the pixels of the neighboring tile
     */
    @Test
    void borderMatchesNeighbor(@TempDir Path dir) throws Exception {
        PixelBuffer image = noise(600, 300, false);
        TileFile.write(dir.resolve("t"), image, 600, 300, 0, 0);
        try (TileFile file = TileFile.open(dir.resolve("t"))) {
            PixelBuffer tile = file.read(0, 1, 0);
            assertEquals(image.pixels()[10 * 600 + 255], tile.pixels()[12 * tile.width() + 1]);
            assertEquals(image.pixels()[10 * 600 + 512], tile.pixels()[12 * tile.width() + Pyramid.PADDED - 2]);
        }
    }

    @Test
    void damagedTilesAreRejected(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("x"), new byte[]{1, 2, 3});
        assertThrows(Exception.class, () -> TileFile.open(dir.resolve("x")));
    }

    @Test
    void averageIgnoresInvisibleColors() {
        // Red next to invisible green stays pure red
        assertEquals(0x80FF0000, PixelBuffer.average(0xFFFF0000, 0x0000FF00, 0xFFFF0000, 0x0000FF00));
        assertEquals(0xFF808080, PixelBuffer.average(0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF));
        assertEquals(0xFFFFFFFF, PixelBuffer.average(-1, -1, -1, -1));
    }

    /**
     * Every pixel has to have the same influence on the result
     */
    @Test
    void scalingKeepsTheAverage() {
        // 1. A whole number of pixels is the same as halving the size
        PixelBuffer image = noise(64, 32, true);
        assertArrayEquals(image.half().pixels(), image.scaled(32, 16).pixels());
        PixelBuffer opaque = noise(100, 70, false);
        assertArrayEquals(opaque.pixels(), opaque.scaled(100, 70).pixels());

        // 2. Any other size, the average of all pixels stays the same
        for (int[] size : new int[][]{{99, 69}, {37, 23}, {1, 1}, {100, 3}}) {
            PixelBuffer scaled = opaque.scaled(size[0], size[1]);
            assertEquals(size[0], scaled.width());
            assertEquals(size[1], scaled.height());
            assertFalse(scaled.hasAlpha());
            assertEquals(averageGreen(opaque), averageGreen(scaled), 1);
        }

        // 3. Invisible pixels do not change the color of visible ones
        PixelBuffer mixed = new PixelBuffer(3, 1, new int[]{0xFF204060, 0x00FFFFFF, 0x00FF0000});
        assertEquals(0x55204060, mixed.scaled(1, 1).pixels()[0]);
    }

    /**
     * Helper to calculate the average of a color channel
     */
    private static double averageGreen(PixelBuffer image) {
        return Arrays.stream(image.pixels()).mapToDouble(color -> color >> 8 & 255).average().orElseThrow();
    }

    /**
     * The server has to accept the JPEG, and a lower quality has to make it smaller
     */
    @Test
    void jpegCanBeCompressed() throws Exception {
        int[] pixels = new int[300 * 200];
        for (int i = 0; i < pixels.length; i++) {
            // Smooth colors like in a photo
            pixels[i] = 0xFF000000 | (i % 300 * 255 / 300) << 16 | (i / 300 * 255 / 200) << 8 | 0x40;
        }
        PixelBuffer image = new PixelBuffer(300, 200, pixels);
        int previous = Integer.MAX_VALUE;
        for (int quality : new int[]{100, 95, 60, 10}) {
            byte[] file = ImageFile.clean(ImageCodec.encodeJpeg(image, quality)).data();
            assertTrue(file.length < previous);
            previous = file.length;
            ImageFile checked = ImageFile.check(file);
            assertTrue(checked.isLossy());
            PixelBuffer decoded = ImageCodec.decode(checked);
            assertEquals(300, decoded.width());
            assertEquals(averageGreen(image), averageGreen(decoded), 3);
        }
        assertFalse(ImageFile.check(ImageCodec.encodePng(image)).isLossy());
    }

    @Test
    void pngRoundTrip() throws Exception {
        for (boolean alpha : new boolean[]{false, true}) {
            PixelBuffer image = noise(97, 61, alpha);
            assertArrayEquals(image.pixels(), ImageCodec.decode(ImageFile.check(ImageCodec.encodePng(image))).pixels());
        }
    }

    /**
     * The rotation of a JPEG has to survive, everything else in its EXIF data has to disappear
     */
    @Test
    void jpegKeepsOnlyOrientation() throws Exception {
        BufferedImage image = new BufferedImage(40, 24, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 24; y++) for (int x = 0; x < 40; x++) image.setRGB(x, y, x < 20 ? 0xFF0000 : 0x0000FF);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        byte[] jpeg = out.toByteArray();

        // Insert EXIF data with orientation 6 and some private text in front of the other segments
        java.nio.ByteBuffer exif = java.nio.ByteBuffer.allocate(64).order(java.nio.ByteOrder.BIG_ENDIAN);
        exif.putShort((short) 0xFFE1).putShort((short) 62).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        exif.put("II".getBytes(StandardCharsets.US_ASCII)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        exif.putShort((short) 42).putInt(8).putShort((short) 1);
        exif.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) 6).putShort((short) 0).putInt(0);
        exif.put("GPS secret".getBytes(StandardCharsets.US_ASCII));
        byte[] dirty = new byte[jpeg.length + 64];
        System.arraycopy(jpeg, 0, dirty, 0, 2);
        System.arraycopy(exif.array(), 0, dirty, 2, 64);
        System.arraycopy(jpeg, 2, dirty, 66, jpeg.length - 2);

        ImageFile clean = ImageFile.clean(dirty);
        assertFalse(new String(clean.data(), StandardCharsets.ISO_8859_1).contains("secret"));
        assertEquals(6, clean.info().orientation());

        // Rotated clockwise the left red half is at the top
        PixelBuffer decoded = ImageCodec.decode(clean);
        assertEquals(24, clean.info().width());
        assertEquals(40, clean.info().height());
        assertEquals(24, decoded.width());
        assertTrue((decoded.pixels()[5 * 24 + 12] >> 16 & 255) > 200);
        assertTrue((decoded.pixels()[35 * 24 + 12] & 255) > 200);
    }

    @Test
    void grayImagesKeepTheirBrightness() throws Exception {
        BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_GRAY);
        image.getRaster().setSample(3, 3, 0, 100);
        assertEquals(0xFF646464, ImageCodec.toPixels(image).pixels()[3 * 8 + 3]);
    }
}
