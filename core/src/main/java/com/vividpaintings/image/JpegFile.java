// `JpegFile.java`: Cleans JPEG files
package com.vividpaintings.image;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class JpegFile {
    // The second byte of each marker we need to know
    private static final int START = 0xD8;
    private static final int END = 0xD9;
    private static final int SCAN = 0xDA;
    private static final int QUANTIZATION = 0xDB;
    private static final int HUFFMAN = 0xC4;
    private static final int RESTART_INTERVAL = 0xDD;
    private static final int JFIF = 0xE0;
    private static final int EXIF = 0xE1;
    private static final int PROFILE = 0xE2;
    private static final int ADOBE = 0xEE;

    // The most scans of a progressive image. Normal ones have about 10, and each one has to go through all pixels again
    private static final int MAX_SCANS = 100;

    // The EXIF tag of the orientation
    private static final int TAG_ORIENTATION = 0x0112;

    // Starts each part of a color profile, followed by the number of this part and the number of all parts
    private static final byte[] PROFILE_NAME = "ICC_PROFILE\0".getBytes(StandardCharsets.US_ASCII);

    // The most bytes of a profile in a single segment
    private static final int PROFILE_PART = 65519;

    // A `JFIF` segment without a thumbnail
    private static final byte[] CLEAN_JFIF = {'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0};

    private JpegFile() {
    }

    /**
     * Keep only the segments that are needed to show the image
     * <br>The orientation is kept as well, as the image would be shown rotated without it
     */
    static ImageFile.Content analyze(byte[] file) throws IOException {
        Parts body = new Parts();
        List<byte[]> profile = new ArrayList<>();
        ImageInfo info = null;
        boolean jfif = false;
        int orientation = 1;
        int adobe = -1;
        int scans = 0;

        // 1. Go through all segments
        int pos = 2;
        while (true) {
            pos = nextMarker(file, pos);
            // Many programs can show a file without its end, so just add it
            int marker = pos < 0 ? END : file[pos + 1] & 255;
            // Everything behind the end is not part of the image, e.g. the video of a motion photo
            if (marker == END) break;
            // These have no content and make no sense outside of a scan
            if (marker == START || marker == 0x01 || marker >= 0xD0 && marker <= 0xD7) {
                pos += 2;
                continue;
            }

            int length = (file[pos + 2] & 255) << 8 | file[pos + 3] & 255;
            int end = pos + 2 + length;
            if (length < 2 || end > file.length) throw new IOException("Incomplete segment");
            byte[] data = Arrays.copyOfRange(file, pos + 4, end);

            switch (marker) {
                case JFIF -> jfif |= startsWith(data, "JFIF\0");
                case EXIF -> {
                    if (orientation == 1 && startsWith(data, "Exif\0")) {
                        orientation = readOrientation(data);
                    }
                }
                case PROFILE -> {
                    if (data.length > PROFILE_NAME.length + 2 && startsWith(data, "ICC_PROFILE\0")) {
                        profile.add(data);
                    }
                }
                case ADOBE -> {
                    if (adobe < 0 && data.length >= 12 && startsWith(data, "Adobe")) {
                        adobe = data[11] & 255;
                    }
                }
                case QUANTIZATION, HUFFMAN, RESTART_INTERVAL -> body.add(file, pos, end - pos);
                case 0xC0, 0xC1, 0xC2 -> {
                    if (info != null) throw new IOException("The JPEG has several images");
                    info = readInfo(data, marker == 0xC2);
                    body.add(file, pos, end - pos);
                }
                case SCAN -> {
                    if (info == null || ++scans > MAX_SCANS) throw new IOException("Unexpected scan");
                    body.add(file, pos, end - pos);
                    end = copyPixels(file, end, body);
                }
                default -> {
                    // Other kinds of compression, Java can not read them either
                    if (marker >= 0xC0 && marker <= 0xCF) throw new IOException("Unsupported kind of JPEG");
                }
            }
            pos = end;
        }
        if (scans == 0) throw new IOException("The JPEG has no pixels");

        // 2. Put everything together, parts that do not belong to the pixels come first and in a fixed order
        Parts out = new Parts();
        out.add((byte) 0xFF, (byte) START);
        if (jfif) {
            addSegment(out, JFIF, CLEAN_JFIF);
        }
        if (orientation != 1) {
            addSegment(out, EXIF, createExif(orientation));
        }
        if (adobe >= 0) {
            addSegment(out, ADOBE, new byte[]{'A', 'd', 'o', 'b', 'e', 0, 100, 0, 0, 0, 0, (byte) adobe});
        }
        addProfile(out, joinProfile(profile));
        out.addAll(body);
        out.add((byte) 0xFF, (byte) END);
        return new ImageFile.Content(out, info.rotated(orientation));
    }

    /**
     * A helper function to find the next marker, other data between two segments is ignored
     * @return its position, -1 if there is none
     */
    private static int nextMarker(byte[] file, int pos) {
        for (; pos + 1 < file.length; pos++) {
            int next = file[pos + 1] & 255;
            // Several `FF` in a row are allowed, the last one belongs to the marker
            if ((file[pos] & 255) == 0xFF && next != 0 && next != 0xFF) return pos;
        }
        return -1;
    }

    /**
     * A helper function to copy the compressed pixels behind the header of a scan
     * @return the position of the next marker, or the end of the file
     */
    private static int copyPixels(byte[] file, int start, Parts out) throws IOException {
        int pos = start;
        int copied = start;
        while (pos + 1 < file.length) {
            if ((file[pos] & 255) != 0xFF) {
                pos++;
                continue;
            }

            int next = file[pos + 1] & 255;
            if (next == 0xFF) {
                // Leave out one of several `FF` in a row
                out.add(file, copied, pos - copied);
                pos++;
                copied = pos;
            } else if (next == 0 || next >= 0xD0 && next <= 0xD7) {
                // A normal `FF`, or a marker that belongs to the pixels
                pos += 2;
            } else {
                out.add(file, copied, pos - copied);
                return pos;
            }
        }

        // The end is missing. A single `FF` as the last byte would destroy the marker that we add
        boolean incomplete = pos < file.length && (file[pos] & 255) == 0xFF;
        out.add(file, copied, (incomplete ? pos : file.length) - copied);
        return file.length;
    }

    /**
     * A helper function to read the header
     */
    private static ImageInfo readInfo(byte[] data, boolean progressive) throws IOException {
        int height = (data[1] & 255) << 8 | data[2] & 255;
        int width = (data[3] & 255) << 8 | data[4] & 255;
        int channels = data[5];
        if (data[0] != 8 || channels != 1 && channels != 3) throw new IOException("Unsupported kind of JPEG");
        if (data.length != 6 + 3 * channels) throw new IOException("Invalid JPEG header");
        if (width < 1 || height < 1 || width > ImageLimits.MAX_SIDE || height > ImageLimits.MAX_SIDE) throw new IOException("Invalid image size");

        // Progressive images are collected outside of the Java memory first, with two bytes per value
        int memory = 12 + (progressive ? 2 * channels : 0);
        // The best quality needs up to twice the size of the pixels for pure noise
        return new ImageInfo(ImageFormat.JPEG, width, height, 1, false, 2 * channels, memory);
    }

    /**
     * A helper function to find the orientation in EXIF data
     * @return a value from 1 to 8, 1 means not rotated
     */
    private static int readOrientation(byte[] exif) {
        try {
            ByteBuffer tiff = ByteBuffer.wrap(exif, 6, exif.length - 6).slice();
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
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            // Damaged EXIF data is common and harmless, treat it as not rotated
            return 1;
        }
        return 1;
    }

    /**
     * Helper to create EXIF data that holds nothing but the orientation
     */
    private static byte[] createExif(int orientation) {
        ByteBuffer exif = ByteBuffer.allocate(32);
        exif.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        // TIFF header, big endian, the directory starts at offset 8
        exif.putShort((short) 0x4D4D).putShort((short) 42).putInt(8);
        // One entry of type SHORT with a single value, then no further directory
        exif.putShort((short) 1);
        exif.putShort((short) TAG_ORIENTATION).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        exif.putInt(0);
        return exif.array();
    }

    /**
     * Helper to put the parts of a color profile together
     * @return the profile, null if there is none or if it is invalid
     */
    private static byte[] joinProfile(List<byte[]> parts) {
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        int header = PROFILE_NAME.length + 2;
        // The parts can be in any order, their numbers start at 1
        for (int number = 1; number <= parts.size(); number++) {
            for (byte[] part : parts) {
                if ((part[PROFILE_NAME.length] & 255) == number) {
                    joined.write(part, header, part.length - header);
                    break;
                }
            }
        }
        byte[] profile = joined.toByteArray();
        return ImageFile.isColorProfile(profile) ? profile : null;
    }

    /**
     * Helper to add a color profile, which can need several segments
     */
    private static void addProfile(Parts out, byte[] profile) throws IOException {
        if (profile == null) return;

        int count = (profile.length + PROFILE_PART - 1) / PROFILE_PART;
        for (int i = 0; i < count; i++) {
            int start = i * PROFILE_PART;
            int length = Math.min(PROFILE_PART, profile.length - start);
            byte[] segment = Arrays.copyOf(PROFILE_NAME, PROFILE_NAME.length + 2 + length);
            segment[PROFILE_NAME.length] = (byte) (i + 1);
            segment[PROFILE_NAME.length + 1] = (byte) count;
            System.arraycopy(profile, start, segment, PROFILE_NAME.length + 2, length);
            addSegment(out, PROFILE, segment);
        }
    }

    private static void addSegment(Parts out, int marker, byte[] data) throws IOException {
        out.add((byte) 0xFF, (byte) marker);
        out.addNumber(data.length + 2, 2);
        out.add(data);
    }

    private static boolean startsWith(byte[] data, String text) {
        byte[] start = text.getBytes(StandardCharsets.US_ASCII);
        return data.length >= start.length && Arrays.equals(Arrays.copyOf(data, start.length), start);
    }
}
