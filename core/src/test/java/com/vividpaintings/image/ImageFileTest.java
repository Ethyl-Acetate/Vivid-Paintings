// `ImageFileTest.java`: Tests that files with private, hidden or dangerous content are cleaned or rejected
package com.vividpaintings.image;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ImageFileTest {
    // Images with a size of 60x40 that contain the word `secret` in all kinds of places
    private static final List<String> FILES = List.of("lossy.webp", "alpha.webp", "lossless.webp", "baseline.jpg", "progressive.jpg",
            "gray.jpg", "alpha.png", "palette.png");

    /**
     * Read one of the test images
     */
    public static byte[] load(String name) throws IOException {
        try (InputStream in = ImageFileTest.class.getResourceAsStream("/images/" + name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    private static byte[] chunk(String type, byte[] data) {
        byte[] content = join(type.getBytes(StandardCharsets.US_ASCII), data);
        CRC32 crc = new CRC32();
        crc.update(content);
        return ByteBuffer.allocate(data.length + 12).putInt(data.length).put(content).putInt((int) crc.getValue()).array();
    }

    /**
     * Helper to create a PNG with a header of our choice
     */
    private static byte[] png(int width, int height, byte[]... chunks) throws IOException {
        ByteArrayOutputStream pixels = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(pixels)) {
            out.write(new byte[5]);
        }
        byte[] header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 6).array();
        return join(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}, chunk("IHDR", header), join(chunks),
                chunk("IDAT", pixels.toByteArray()), chunk("IEND", new byte[0]));
    }

    private static String text(byte[] data) {
        return new String(data, StandardCharsets.ISO_8859_1);
    }

    /**
     * Cleaning has to remove everything private, must not change any pixel, and must have nothing to do the second time
     */
    @Test
    void cleaningKeepsPixels() throws Exception {
        for (String name : FILES) {
            byte[] file = load(name);
            ImageFile clean = ImageFile.clean(file);
            assertFalse(text(clean.data()).contains("secret"), name);
            assertEquals(60 * 40, clean.info().pixels(), name);

            ImageFile checked = ImageFile.check(clean.data());
            assertEquals(clean.info(), checked.info(), name);
            assertArrayEquals(clean.data(), ImageFile.clean(clean.data()).data(), name);

            // The rotation is applied in both cases
            ImageFile original = new ImageFile(file, clean.info());
            assertArrayEquals(ImageCodec.decode(original).pixels(), ImageCodec.decode(clean).pixels(), name);
            assertEquals(clean.info().width(), ImageCodec.decode(clean).width(), name);
        }
    }

    @Test
    void infoIsCorrect() throws Exception {
        assertEquals(6, ImageFile.clean(load("baseline.jpg")).info().orientation());
        assertEquals(40, ImageFile.clean(load("progressive.jpg")).info().width());
        assertEquals(60, ImageFile.clean(load("gray.jpg")).info().width());
        assertTrue(ImageFile.clean(load("alpha.webp")).info().alpha());
        assertTrue(ImageFile.clean(load("lossless.webp")).info().alpha());
        assertTrue(ImageFile.clean(load("palette.png")).info().alpha());
        assertFalse(ImageFile.clean(load("lossy.webp")).info().alpha());
        // Compressing them again must not turn a photo into a much bigger lossless file
        for (String name : new String[]{"lossy.webp", "alpha.webp", "baseline.jpg"}) {
            assertTrue(ImageFile.clean(load(name)).isLossy(), name);
        }
        for (String name : new String[]{"lossless.webp", "alpha.png"}) {
            assertFalse(ImageFile.clean(load(name)).isLossy(), name);
        }
    }

    /**
     * Motion photos contain a whole video behind the image
     */
    @Test
    void attachedDataIsRejected() throws Exception {
        for (String name : FILES) {
            byte[] clean = ImageFile.clean(load(name)).data();
            byte[] dirty = join(clean, "secret video".getBytes(StandardCharsets.US_ASCII));
            assertThrows(IOException.class, () -> ImageFile.check(dirty), name);
            assertArrayEquals(clean, ImageFile.clean(dirty).data(), name);
        }
    }

    /**
     * Any damage must lead to an `IOException` and nothing else, no matter where it is
     */
    @Test
    void damagedFilesAreHandled() throws Exception {
        Random random = new Random(5);
        for (String name : FILES) {
            byte[] file = load(name);
            for (int i = 0; i < 400; i++) {
                byte[] damaged = Arrays.copyOf(file, i % 2 == 0 ? file.length : random.nextInt(file.length));
                for (int j = 0; j < 3 && damaged.length > 0; j++) {
                    damaged[random.nextInt(Math.min(damaged.length, i % 3 == 0 ? 100 : damaged.length))] = (byte) random.nextInt();
                }
                try {
                    // If it can be cleaned, the result has to be accepted by the server
                    ImageFile clean = ImageFile.clean(damaged);
                    if (clean.data().length <= clean.info().maxFileSize()) {
                        ImageFile.check(clean.data());
                    }
                } catch (IOException e) {
                    // This is fine
                }
            }
        }
    }

    @Test
    void unknownChunksAreRemoved() throws Exception {
        byte[] plain = png(1, 1);
        assertArrayEquals(plain, ImageFile.check(plain).data());
        byte[] custom = png(1, 1, chunk("prVt", "secret".getBytes(StandardCharsets.US_ASCII)));
        assertThrows(IOException.class, () -> ImageFile.check(custom));
        assertArrayEquals(plain, ImageFile.clean(custom).data());
    }

    /**
     * Data can also hide in chunks that are allowed
     */
    @Test
    void hiddenDataIsRejected() throws Exception {
        assertThrows(IOException.class, () -> ImageFile.clean(png(1, 1, chunk("gAMA", new byte[5000]))));
        // A color profile that is none
        byte[] profile = png(1, 1, chunk("iCCP", join("secret\0\0".getBytes(StandardCharsets.US_ASCII), new byte[5000])));
        assertThrows(IOException.class, () -> ImageFile.check(profile));
        assertArrayEquals(png(1, 1), ImageFile.clean(profile).data());
        // Far too many bytes for a single pixel
        byte[] huge = join(png(1, 1, chunk("IDAT", new byte[20_000_000])));
        assertThrows(IOException.class, () -> ImageFile.check(huge));
    }

    /**
     * A tiny file can claim to be gigantic, this has to be noticed before decoding it
     */
    @Test
    void giganticImagesAreNotDecoded() throws Exception {
        ImageFile bomb = ImageFile.check(png(30000, 30000));
        assertEquals(900_000_000, bomb.info().pixels());
        assertThrows(ImageLimits.NotEnoughMemoryException.class, () -> ImageCodec.decode(new ImageFile(bomb.data(),
                new ImageInfo(ImageFormat.PNG, 32768, 32768, 1, true, 4, 4000))));
        assertThrows(IOException.class, () -> ImageFile.clean(png(40000, 1)));

        ImageLimits limits = new ImageLimits(50, 1000, 1000);
        assertThrows(ImageLimits.TooLargeException.class, () -> ImageCodec.decodeOther(load("bitmap.bmp"), limits));
        assertFalse(new ImageLimits(100, 1000, 1000).allows(60, 40));
        assertTrue(new ImageLimits(100, 2400, 1000).allows(60, 40));
    }

    @Test
    void otherFormatsCanBeConverted() throws Exception {
        ImageLimits limits = new ImageLimits(100, 10000, 100000);
        for (String name : new String[]{"bitmap.bmp", "picture.gif", "animated.webp"}) {
            assertFalse(ImageFile.canStore(load(name)), name);
            PixelBuffer pixels = ImageCodec.decodeOther(load(name), limits);
            assertEquals(60, pixels.width(), name);
            ImageFile.check(ImageCodec.encodePng(pixels));
        }
        assertEquals(null, ImageCodec.decodeOther(new byte[500], limits));
    }

    @Test
    void manyPartsDoNotUseUpMemory() {
        // A JPEG where every second byte would have to be copied separately
        byte[] file = new byte[4_000_000];
        for (int i = 0; i < file.length; i++) {
            file[i] = (byte) (i % 3 == 0 ? 1 : 0xFF);
        }
        byte[] start = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC0, 0, 11, 8, 0, 9, 0, 9, 1, 1, 0x11, 0, (byte) 0xFF, (byte) 0xDA, 0, 2};
        System.arraycopy(start, 0, file, 0, start.length);
        assertThrows(IOException.class, () -> ImageFile.check(file));
    }
}
