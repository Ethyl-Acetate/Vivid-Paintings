// `PngFile.java`: Cleans PNG files
package com.vividpaintings.image;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

final class PngFile {
    // The start of every PNG file
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    // The chunk with the size and the color type
    private static final String HEADER = "IHDR";

    // Chunks in front of the pixels that change how the image looks, in the order we write them.
    // The palette has to be between the color information and the transparency
    private static final List<String> NEEDED = List.of("cHRM", "gAMA", "iCCP", "sRGB", "PLTE", "tRNS");

    // A color profile has a name, which can be private too. It is followed by a zero and the compression method
    private static final byte[] PROFILE_NAME = {'i', 'c', 'c', 0, 0};

    private PngFile() {
    }

    /**
     * Keep only the chunks that are needed to show the image
     */
    static ImageFile.Content analyze(byte[] file) throws IOException {
        if (!Arrays.equals(Arrays.copyOf(file, SIGNATURE.length), SIGNATURE)) throw new IOException("Not a PNG file");

        ByteBuffer in = ByteBuffer.wrap(file);
        Parts pixels = new Parts();
        Map<String, byte[]> chunks = new HashMap<>();

        // 1. Collect the chunks, anything behind the end is not part of the image
        int pos = SIGNATURE.length;
        while (pos < file.length) {
            int length = in.getInt(pos);
            String type = new String(file, pos + 4, 4, StandardCharsets.US_ASCII);
            int start = pos + 8;
            // The checksum follows behind the data
            if (length < 0 || length > file.length - start - 4) throw new IOException("Incomplete chunk");

            if (type.equals("IEND")) break;
            if (type.equals(HEADER) != (pos == SIGNATURE.length)) throw new IOException("The header has to be the first chunk");
            if (type.equals("IDAT")) {
                // Empty chunks are allowed but useless
                if (length > 0) {
                    addPixels(pixels, file, pos, length);
                }
            } else if (pixels.isEmpty()) {
                // There must be only one of each other kind
                if (type.equals(HEADER) || NEEDED.contains(type)) {
                    chunks.putIfAbsent(type, Arrays.copyOfRange(file, start, start + length));
                }
            } else if (Character.isUpperCase(type.charAt(0))) {
                throw new IOException("Unexpected chunk behind the pixels");
            }
            pos = start + length + 4;
        }
        if (pixels.isEmpty()) throw new IOException("The PNG has no pixels");

        // 2. Put them together again in a fixed order
        Parts out = new Parts();
        out.add(SIGNATURE);
        addChunk(out, HEADER, chunks.get(HEADER));
        boolean profile = false;
        for (String type : NEEDED) {
            byte[] data = chunks.get(type);
            if (data == null) continue;

            if (type.equals("iCCP")) {
                data = cleanProfile(data);
                // The image is still shown without it, just with slightly different colors
                if (data == null) continue;
                profile = true;
            }
            if (!isValid(type, data)) throw new IOException("Invalid chunk " + type);
            addChunk(out, type, data);
        }
        out.addAll(pixels);
        addChunk(out, "IEND", new byte[0]);
        return new ImageFile.Content(out, readInfo(chunks.get(HEADER), chunks.containsKey("PLTE"), chunks.containsKey("tRNS"), profile));
    }

    /**
     * A helper function to add a chunk with pixels, which are not copied as they can be big
     */
    private static void addPixels(Parts out, byte[] file, int pos, int length) throws IOException {
        // The checksum covers the type and the data
        CRC32 crc = new CRC32();
        crc.update(file, pos + 4, length + 4);
        int end = pos + 8 + length;
        boolean valid = ByteBuffer.wrap(file).getInt(end) == (int) crc.getValue();
        out.add(file, pos, length + (valid ? 12 : 8));
        if (!valid) {
            out.addNumber(crc.getValue(), 4);
        }
    }

    /**
     * A helper function to check the size of a chunk, otherwise it could hold any other data
     */
    private static boolean isValid(String type, byte[] data) {
        return switch (type) {
            case "cHRM" -> data.length == 32;
            case "gAMA" -> data.length == 4;
            case "sRGB" -> data.length == 1;
            case "PLTE" -> data.length > 0 && data.length <= 768 && data.length % 3 == 0;
            case "tRNS" -> data.length <= 256;
            default -> true;
        };
    }

    /**
     * A helper function to replace the name of a color profile
     * @return the new content of the chunk, null if the profile is invalid
     */
    private static byte[] cleanProfile(byte[] chunk) {
        int end = 0;
        while (end < chunk.length && chunk[end] != 0) {
            end++;
        }
        // There is only one compression method
        int start = end + 2;
        if (start >= chunk.length || chunk[end + 1] != 0) return null;

        // Nothing may follow behind the compressed data
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(chunk, start, chunk.length - start);
            byte[] profile = new byte[ImageFile.MAX_PROFILE + 1];
            int size = 0;
            while (!inflater.finished() && size < profile.length) {
                int n = inflater.inflate(profile, size, profile.length - size);
                if (n == 0 && !inflater.finished()) return null;
                size += n;
            }
            if (!inflater.finished() || inflater.getRemaining() > 0) return null;
            if (!ImageFile.isColorProfile(Arrays.copyOf(profile, size))) return null;
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }

        byte[] result = Arrays.copyOf(PROFILE_NAME, PROFILE_NAME.length + chunk.length - start);
        System.arraycopy(chunk, start, result, PROFILE_NAME.length, chunk.length - start);
        return result;
    }

    /**
     * A helper function to read the header
     */
    private static ImageInfo readInfo(byte[] header, boolean palette, boolean transparency, boolean profile) throws IOException {
        if (header.length != 13) throw new IOException("Invalid PNG header");

        ByteBuffer in = ByteBuffer.wrap(header);
        int width = in.getInt();
        int height = in.getInt();
        int depth = in.get();
        int colorType = in.get();
        int compression = in.get();
        int filter = in.get();
        int interlace = in.get();
        if (width < 1 || height < 1 || width > ImageLimits.MAX_SIDE || height > ImageLimits.MAX_SIDE) throw new IOException("Invalid image size");
        if (compression != 0 || filter != 0 || interlace < 0 || interlace > 1) throw new IOException("Unknown PNG method");

        // Gray, color, palette, gray with alpha, color with alpha
        int channels = switch (colorType) {
            case 0, 3 -> 1;
            case 2 -> 3;
            case 4 -> 2;
            case 6 -> 4;
            default -> throw new IOException("Unknown PNG color type");
        };
        boolean validDepth = switch (depth) {
            case 1, 2, 4 -> channels == 1;
            case 8 -> true;
            case 16 -> colorType != 3;
            default -> false;
        };
        if (!validDepth || colorType == 3 && !palette) throw new IOException("Invalid PNG colors");

        // Each row starts with one more byte, interlaced images have up to twice as many rows
        double bytes = channels * depth / 8.0 + 2.0 / Math.min(width, 8);
        // The decoded rows, our own copy, and another one if the colors have to be converted
        int memory = Math.max(1, channels * depth / 8) + 4 + (profile ? 4 : 0) + 1;
        return new ImageInfo(ImageFormat.PNG, width, height, 1, colorType >= 4 || transparency, bytes, memory);
    }

    /**
     * Helper to add a chunk with its checksum
     */
    private static void addChunk(Parts out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);

        out.addNumber(data.length, 4);
        out.add(name);
        out.add(data);
        out.addNumber(crc.getValue(), 4);
    }
}
