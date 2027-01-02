// `Quota.java`: How much a player has uploaded and how much they may upload
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

/**
 * Only the server knows this, as the limits can depend on the group of a player
 * @param images       The number of pictures
 * @param size         The size of all of them in bytes
 * @param maxImages    The largest number of pictures that is allowed
 * @param maxMegabytes The largest size that is allowed, in megabytes
 */
public record Quota(int images, long size, int maxImages, int maxMegabytes) {
    private static final long MEGABYTE = 1024 * 1024;

    public static final Schema<Quota> SCHEMA = Schema.<Quota>builder()
            .require("images", Type.integer(0, Integer.MAX_VALUE), Quota::images)
            .require("size", Type.longInteger(0, Long.MAX_VALUE), Quota::size)
            .require("maxImages", Type.integer(0, Integer.MAX_VALUE), Quota::maxImages)
            .require("maxMegabytes", Type.integer(0, Integer.MAX_VALUE), Quota::maxMegabytes)
            .build(v -> new Quota(v.next(), v.next(), v.next(), v.next()));

    /**
     * Check whether another picture is allowed
     */
    public boolean allowsImage() {
        return images < maxImages;
    }

    /**
     * Check whether there is enough space for more files
     * @param added Their size in bytes
     */
    public boolean allowsSize(long added) {
        return size + added <= maxMegabytes * MEGABYTE;
    }

    /**
     * Get the used size in megabytes, rounded to one decimal place
     */
    public double megabytes() {
        return toMegabytes(size);
    }

    /**
     * Convert a size in bytes to megabytes, rounded to one decimal place
     */
    public static double toMegabytes(long size) {
        return Math.round(size * 10.0 / MEGABYTE) / 10.0;
    }
}
