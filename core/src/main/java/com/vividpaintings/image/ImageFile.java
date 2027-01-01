// `ImageFile.java`: Reduces an image file to what is needed to show it, without touching the compressed pixels
package com.vividpaintings.image;

import java.io.IOException;
import java.nio.BufferUnderflowException;

/**
 * A file that contains nothing but the image itself
 * <br>Only parts that are known to be needed are copied, so GPS positions, comments, embedded videos and everything else disappears.
 * All parts are written in the same order each time, so cleaning a clean file changes nothing. This way the server can check
 * with the same code whether a file contains anything that does not belong there
 * @param data The cleaned file
 * @param info What is known about the image
 */
public record ImageFile(byte[] data, ImageInfo info) {
    // The largest color profile, normal ones have a few KB
    static final int MAX_PROFILE = 200 * 1024;

    /**
     * The result of analyzing a file
     */
    record Content(Parts parts, ImageInfo info) {
    }

    /**
     * Check whether a file can be stored as it is, all others have to be converted to PNG first
     */
    public static boolean canStore(byte[] file) {
        ImageFormat format = ImageFormat.detect(file);
        // We can only show the first frame of an animation
        return format != null && !(format == ImageFormat.WEBP && WebpFile.isAnimated(file));
    }

    /**
     * Clean a file
     * @throws IOException if the format is unknown or the file is damaged
     */
    public static ImageFile clean(byte[] file) throws IOException {
        Content content = analyze(file);
        // Most files are clean after they were uploaded
        return new ImageFile(content.parts.matches(file) ? file : content.parts.toBytes(), content.info);
    }

    /**
     * Check a file that should already be clean
     * @return the file together with what is known about the image
     * @throws IOException if the file is damaged, or contains anything that is not needed to show the image
     */
    public static ImageFile check(byte[] file) throws IOException {
        Content content = analyze(file);
        if (!content.parts.matches(file)) throw new IOException("The file contains more than the image");
        if (file.length > content.info.maxFileSize()) throw new IOException("The file is too large for its number of pixels");
        return new ImageFile(file, content.info);
    }

    /**
     * Check whether the image already lost some details when it was compressed, such as almost every photo
     */
    public boolean isLossy() {
        return info.format() == ImageFormat.JPEG || info.format() == ImageFormat.WEBP && !WebpFile.isLossless(data);
    }

    private static Content analyze(byte[] file) throws IOException {
        ImageFormat format = ImageFormat.detect(file);
        if (format == null) throw new IOException("Unknown image format");

        try {
            return switch (format) {
                case PNG -> PngFile.analyze(file);
                case JPEG -> JpegFile.analyze(file);
                case WEBP -> WebpFile.analyze(file);
            };
        } catch (IndexOutOfBoundsException | IllegalArgumentException | ArithmeticException | BufferUnderflowException e) {
            throw new IOException("The image file is damaged or incomplete", e);
        }
    }

    /**
     * Helper to check a color profile, which has to be exactly as long as it says
     */
    static boolean isColorProfile(byte[] profile) {
        // The header is 128 bytes long and has a signature at position 36
        if (profile.length < 132 || profile.length > MAX_PROFILE) return false;
        int size = (profile[0] & 255) << 24 | (profile[1] & 255) << 16 | (profile[2] & 255) << 8 | profile[3] & 255;
        return size == profile.length && profile[36] == 'a' && profile[37] == 'c' && profile[38] == 's' && profile[39] == 'p';
    }
}
