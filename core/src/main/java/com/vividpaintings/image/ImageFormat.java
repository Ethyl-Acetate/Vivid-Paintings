// `ImageFormat.java`: The file formats that are stored as they are, recognized by their first bytes
package com.vividpaintings.image;

public enum ImageFormat {
    PNG,
    JPEG,
    WEBP;

    /**
     * Detect the format of a file
     * @param data The file, or at least its first 12 bytes
     * @return     the format, null if it is not supported
     */
    public static ImageFormat detect(byte[] data) {
        if (data.length < 12) return null;
        if ((data[0] & 255) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') return PNG;
        if ((data[0] & 255) == 0xFF && (data[1] & 255) == 0xD8 && (data[2] & 255) == 0xFF) return JPEG;
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F' &&
            data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') return WEBP;
        return null;
    }
}
