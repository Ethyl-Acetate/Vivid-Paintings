// `WebpFile.java`: Cleans WebP files
package com.vividpaintings.image;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

final class WebpFile {
    // Bits of the `VP8X` chunk that announce other chunks
    private static final int FLAG_PROFILE = 0x20;
    private static final int FLAG_ALPHA = 0x10;
    private static final int FLAG_ANIMATION = 0x02;

    // The bits of a side length, the other ones have a different meaning
    private static final int SIDE_MASK = 0x3FFF;

    /**
     * Where the content of a chunk is in the file
     */
    private record Chunk(int start, int size) {
    }

    private WebpFile() {
    }

    /**
     * Check whether a file has several frames, we can only show the first one
     */
    static boolean isAnimated(byte[] file) {
        return file.length > 20 && new String(file, 12, 4, StandardCharsets.US_ASCII).equals("VP8X") && (file[20] & FLAG_ANIMATION) != 0;
    }

    /**
     * Check whether a file stores its pixels without any loss
     * @param file A file that was already cleaned
     */
    static boolean isLossless(byte[] file) {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        while (pos + 8 <= file.length) {
            String type = new String(file, pos, 4, StandardCharsets.US_ASCII);
            if (type.equals("VP8L")) return true;
            if (type.equals("VP8 ")) return false;
            // Chunks are padded to an even size
            int size = in.getInt(pos + 4);
            pos += 8 + size + (size & 1);
        }
        return false;
    }

    /**
     * Keep only the chunks that are needed to show the image
     */
    static ImageFile.Content analyze(byte[] file) throws IOException {
        if (isAnimated(file)) throw new IOException("Animated images are not supported");

        // 1. Collect the chunks, anything behind the announced size is not part of the image
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        long announced = (in.getInt(4) & 0xFFFFFFFFL) + 8;
        int end = (int) Math.min(announced, file.length);
        Map<String, Chunk> chunks = new HashMap<>();
        String pixels = null;
        int pos = 12;
        // Everything that is needed has to be in front of the pixels
        while (pos + 8 <= end && pixels == null) {
            String type = new String(file, pos, 4, StandardCharsets.US_ASCII);
            int size = in.getInt(pos + 4);
            int start = pos + 8;
            if (size < 0 || size > end - start) throw new IOException("Incomplete chunk");

            chunks.putIfAbsent(type, new Chunk(start, size));
            if (type.equals("VP8 ") || type.equals("VP8L")) {
                pixels = type;
            }
            // Chunks are padded to an even size
            pos = start + size + (size & 1);
        }
        if (pixels == null) throw new IOException("The WebP has no pixels");

        // 2. Read the size
        Chunk chunk = chunks.get(pixels);
        byte[] image = Arrays.copyOfRange(file, chunk.start, chunk.start + Math.min(chunk.size, 10));
        ByteBuffer header = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
        boolean lossless = pixels.equals("VP8L");
        int width;
        int height;
        boolean alpha = false;
        if (lossless) {
            if (image[0] != 0x2F) throw new IOException("Invalid WebP header");
            int bits = header.getInt(1);
            width = (bits & SIDE_MASK) + 1;
            height = (bits >> 14 & SIDE_MASK) + 1;
            alpha = (bits >> 28 & 1) != 0;
        } else {
            // The lowest bit means that it needs a previous frame
            boolean valid = (image[0] & 1) == 0 && (image[3] & 255) == 0x9D && image[4] == 0x01 && image[5] == 0x2A;
            if (!valid) throw new IOException("Invalid WebP header");
            width = header.getShort(6) & SIDE_MASK;
            height = header.getShort(8) & SIDE_MASK;
        }
        if (width < 1 || height < 1) throw new IOException("Invalid image size");

        // 3. Put them together again in a fixed order
        Parts body = new Parts();
        boolean profile = false;
        Chunk extended = chunks.get("VP8X");
        if (extended != null) {
            if (extended.size != 10) throw new IOException("Invalid WebP header");
            // The decoder reserves memory for the announced size, so it must be the real one
            if (readSide(file, extended.start + 4) != width || readSide(file, extended.start + 7) != height) {
                throw new IOException("The WebP has different sizes");
            }

            Chunk colors = chunks.get("ICCP");
            profile = colors != null && ImageFile.isColorProfile(Arrays.copyOfRange(file, colors.start, colors.start + colors.size));
            Chunk transparency = lossless ? null : chunks.get("ALPH");
            alpha |= transparency != null;

            // Only announce what is really there, and the unused bytes could hold other data
            byte[] flags = new byte[10];
            flags[0] = (byte) ((profile ? FLAG_PROFILE : 0) | (alpha ? FLAG_ALPHA : 0));
            System.arraycopy(file, extended.start + 4, flags, 4, 6);
            addChunk(body, "VP8X", flags, new Chunk(0, flags.length));
            if (profile) {
                addChunk(body, "ICCP", file, colors);
            }
            if (transparency != null) {
                addChunk(body, "ALPH", file, transparency);
            }
        }
        addChunk(body, pixels, file, chunk);

        Parts out = new Parts();
        out.add(file, 0, 4);
        addSize(out, body.size() + 4);
        out.add(file, 8, 4);
        out.addAll(body);

        // These numbers were measured, the decoder needs a lot of memory for lossy images
        int memory = (lossless ? 12 : 32) + (profile ? 4 : 0);
        return new ImageFile.Content(out, new ImageInfo(ImageFormat.WEBP, width, height, 1, alpha, lossless ? 4.5 : 4, memory));
    }

    /**
     * Helper to read a side length, which is stored in three bytes
     */
    private static int readSide(byte[] data, int pos) {
        return ((data[pos] & 255) | (data[pos + 1] & 255) << 8 | (data[pos + 2] & 255) << 16) + 1;
    }

    private static void addChunk(Parts out, String type, byte[] source, Chunk chunk) throws IOException {
        out.add(type.getBytes(StandardCharsets.US_ASCII));
        addSize(out, chunk.size);
        out.add(source, chunk.start, chunk.size);
        // Chunks are padded to an even size
        if ((chunk.size & 1) != 0) {
            out.add((byte) 0);
        }
    }

    /**
     * Helper to add a size, which has its lowest byte first
     */
    private static void addSize(Parts out, int size) throws IOException {
        out.addNumber(Integer.reverseBytes(size), 4);
    }
}
