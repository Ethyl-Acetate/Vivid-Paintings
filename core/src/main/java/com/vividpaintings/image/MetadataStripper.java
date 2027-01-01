// `MetadataStripper.java`: Removes private data such as GPS positions from image files
// without touching the compressed pixels
package com.vividpaintings.image;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

public final class MetadataStripper {
    // PNG chunks that can hold private data
    private static final Set<String> PNG_PRIVATE = Set.of("eXIf", "tEXt", "zTXt", "iTXt", "tIME");

    // WebP chunks that can hold private data
    private static final Set<String> WEBP_PRIVATE = Set.of("EXIF", "XMP ");

    // The bits of the `VP8X` chunk that announce EXIF and XMP data
    private static final int WEBP_METADATA_FLAGS = 0x08 | 0x04;

    // The EXIF tag of the orientation
    private static final int TAG_ORIENTATION = 0x0112;

    private MetadataStripper() {
    }

    /**
     * Remove private metadata from an image file
     * <br>The orientation of a JPEG is kept, as the picture would be shown rotated without it
     * @return the cleaned file
     * @throws IOException if the file is damaged
     */
    public static byte[] strip(byte[] file, ImageFormat format) throws IOException {
        try {
            return switch (format) {
                case PNG -> stripPng(file);
                case JPEG -> stripJpeg(file);
                case WEBP -> stripWebp(file);
            };
        } catch (IndexOutOfBoundsException | IllegalArgumentException | BufferUnderflowException e) {
            throw new IOException("The image file is damaged or incomplete", e);
        }
    }

    /**
     * Read the EXIF orientation of a JPEG
     * @return a value from 1 to 8, 1 means not rotated
     */
    public static int orientation(byte[] jpeg) {
        try {
            int pos = 2;
            while (pos + 4 <= jpeg.length && (jpeg[pos] & 255) == 0xFF) {
                int marker = jpeg[pos + 1] & 255;
                // Skip fill bytes
                if (marker == 0xFF) {
                    pos++;
                    continue;
                }
                // The compressed pixels start here, there is no more metadata
                if (marker == 0xDA) break;

                int length = (jpeg[pos + 2] & 255) << 8 | jpeg[pos + 3] & 255;
                if (marker == 0xE1 && length >= 16 && new String(jpeg, pos + 4, 4, StandardCharsets.US_ASCII).equals("Exif")) {
                    return exifOrientation(ByteBuffer.wrap(jpeg, pos + 10, length - 8).slice());
                }
                pos += 2 + length;
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            // Damaged EXIF data is common and harmless, treat it as not rotated
            return 1;
        }
        return 1;
    }

    /**
     * A helper function to find the orientation in a TIFF structure
     */
    private static int exifOrientation(ByteBuffer tiff) {
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if ((tiff.getShort(entry) & 0xFFFF) == TAG_ORIENTATION) {
                int value = tiff.getShort(entry + 8) & 0xFFFF;
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    /**
     * Helper to copy all PNG chunks except the private ones
     */
    private static byte[] stripPng(byte[] file) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(file.length);
        // The signature
        out.write(file, 0, 8);

        ByteBuffer in = ByteBuffer.wrap(file);
        int pos = 8;
        while (pos < file.length) {
            // Length, type and checksum take 12 bytes
            int total = Math.addExact(in.getInt(pos), 12);
            if (total < 12) throw new IllegalArgumentException("Negative chunk length");

            String type = new String(file, pos + 4, 4, StandardCharsets.US_ASCII);
            if (!PNG_PRIVATE.contains(type)) {
                out.write(file, pos, total);
            }
            // Anything behind the end is not part of the picture
            if (type.equals("IEND")) break;
            pos += total;
        }
        return out.toByteArray();
    }

    /**
     * Helper to copy all JPEG segments except the private ones
     */
    private static byte[] stripJpeg(byte[] file) {
        int orientation = orientation(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream(file.length);
        out.write(file, 0, 2);

        boolean orientationWritten = orientation == 1;
        int pos = 2;
        while (pos < file.length) {
            if ((file[pos] & 255) != 0xFF) throw new IllegalArgumentException("Missing JPEG marker");

            int marker = file[pos + 1] & 255;
            // Skip fill bytes
            if (marker == 0xFF) {
                pos++;
                continue;
            }

            // JFIF has to stay the first segment, so our orientation goes right behind it
            if (!orientationWritten && marker != 0xE0) {
                writeOrientation(out, orientation);
                orientationWritten = true;
            }

            // The compressed pixels start here, copy the rest
            if (marker == 0xDA) {
                out.write(file, pos, file.length - pos);
                return out.toByteArray();
            }

            int total = 2 + ((file[pos + 2] & 255) << 8 | file[pos + 3] & 255);
            // Keep JFIF, the color profile (2) and the Adobe color transform (14), drop other application data and comments
            boolean application = marker >= 0xE0 && marker <= 0xEF;
            boolean needed = marker == 0xE0 || marker == 0xEE || marker == 0xE2 && isColorProfile(file, pos);
            if (marker != 0xFE && (!application || needed)) {
                out.write(file, pos, total);
            }
            pos += total;
        }
        throw new IllegalArgumentException("The JPEG has no pixels");
    }

    /**
     * Helper to tell a color profile from other data in the same kind of segment, e.g. embedded depth maps
     */
    private static boolean isColorProfile(byte[] file, int pos) {
        return new String(file, pos + 4, 11, StandardCharsets.US_ASCII).equals("ICC_PROFILE");
    }

    /**
     * Helper to write an EXIF segment that holds nothing but the orientation
     */
    private static void writeOrientation(ByteArrayOutputStream out, int orientation) {
        ByteBuffer segment = ByteBuffer.allocate(36);
        segment.putShort((short) 0xFFE1).putShort((short) 34);
        segment.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        // TIFF header, big endian, the directory starts at offset 8
        segment.putShort((short) 0x4D4D).putShort((short) 42).putInt(8);
        // One entry of type SHORT with a single value, then no further directory
        segment.putShort((short) 1);
        segment.putShort((short) TAG_ORIENTATION).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        segment.putInt(0);
        out.writeBytes(segment.array());
    }

    /**
     * Helper to copy all WebP chunks except the private ones
     */
    private static byte[] stripWebp(byte[] file) {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        ByteArrayOutputStream out = new ByteArrayOutputStream(file.length);
        out.write(file, 0, 12);

        int pos = 12;
        while (pos + 8 <= file.length) {
            String type = new String(file, pos, 4, StandardCharsets.US_ASCII);
            int size = in.getInt(pos + 4);
            if (size < 0) throw new IllegalArgumentException("Negative chunk length");

            // Chunks are padded to an even size, some writers forget the padding at the end
            int total = Math.min(Math.addExact(size, 8 + (size & 1)), file.length - pos);
            if (!WEBP_PRIVATE.contains(type)) {
                byte[] chunk = Arrays.copyOfRange(file, pos, pos + total);
                if (type.equals("VP8X")) {
                    chunk[8] &= ~WEBP_METADATA_FLAGS;
                }
                out.writeBytes(chunk);
            }
            pos += total;
        }

        // Update the total size
        byte[] result = out.toByteArray();
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.length - 8);
        return result;
    }
}
