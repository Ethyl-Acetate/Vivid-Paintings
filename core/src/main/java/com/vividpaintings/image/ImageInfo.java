// `ImageInfo.java`: What the headers of an image file tell about it, known without decoding any pixels
package com.vividpaintings.image;

/**
 * Describes an image file
 * @param format        The file format
 * @param width         Width as it is shown, so after applying the rotation
 * @param height        Height as it is shown
 * @param orientation   The EXIF orientation, 1 means not rotated
 * @param alpha         Whether the image can have transparent pixels
 * @param bytesPerPixel The most bytes a single pixel can need in the file, if it can not be compressed at all
 * @param memory        Bytes of memory per pixel that are needed to decode it
 */
public record ImageInfo(ImageFormat format, int width, int height, int orientation, boolean alpha, double bytesPerPixel, int memory) {
    public long pixels() {
        return (long) width * height;
    }

    /**
     * Get the memory that is needed to decode the image
     * @param fileSize Size of the file in bytes
     */
    public long memoryNeeded(int fileSize) {
        // The decoder keeps a copy of the file
        return pixels() * memory + fileSize;
    }

    /**
     * Get the largest file that makes sense for this image, a bigger one has to contain something else
     */
    public long maxFileSize() {
        return ImageLimits.maxFileSize(pixels(), bytesPerPixel);
    }

    /**
     * Create a copy that is rotated like a photo with an EXIF orientation
     */
    ImageInfo rotated(int newOrientation) {
        // Orientations from 5 on swap width and height
        boolean swap = newOrientation >= 5;
        return new ImageInfo(format, swap ? height : width, swap ? width : height, newOrientation, alpha, bytesPerPixel, memory);
    }
}
