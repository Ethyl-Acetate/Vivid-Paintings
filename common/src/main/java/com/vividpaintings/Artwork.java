// `Artwork.java`: Everything needed to show an image, the file itself is found by its hash
package com.vividpaintings;

import com.vividpaintings.image.Pyramid;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Describes an uploaded image
 * @param hash   SHA-256 of the file as 64 hex digits, also its file name, empty for a blank painting
 * @param width  Width in pixels
 * @param height Height in pixels
 * @param alpha  Whether the image has transparent pixels
 */
public record Artwork(String hash, int width, int height, boolean alpha) {
    // A painting without an image
    public static final Artwork BLANK = new Artwork("", 1, 1, false);

    // The length of a hash in hex digits
    private static final int HASH_LENGTH = 64;

    public static final StreamCodec<ByteBuf, Artwork> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(HASH_LENGTH), Artwork::hash,
            ByteBufCodecs.VAR_INT, Artwork::width,
            ByteBufCodecs.VAR_INT, Artwork::height,
            ByteBufCodecs.BOOL, Artwork::alpha,
            Artwork::new
    );

    public boolean isBlank() {
        return hash.isEmpty();
    }

    /**
     * Check whether the image needs a separate preview, small images are their own preview
     */
    public boolean hasPreview() {
        return Pyramid.previewLevel(width, height) > 0;
    }

    /**
     * Check whether a text can be used as a hash, and therefore safely as a file name
     */
    public static boolean isHash(String text) {
        if (text.length() != HASH_LENGTH) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) return false;
        }
        return true;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Hash", hash);
        tag.putInt("Width", width);
        tag.putInt("Height", height);
        tag.putBoolean("Alpha", alpha);
        return tag;
    }

    /**
     * Read an artwork
     * @return the artwork, `BLANK` if the data is invalid
     */
    public static Artwork load(CompoundTag tag) {
        Artwork artwork = new Artwork(tag.getString("Hash"), tag.getInt("Width"), tag.getInt("Height"), tag.getBoolean("Alpha"));
        return isHash(artwork.hash) && artwork.width > 0 && artwork.height > 0 ? artwork : BLANK;
    }
}
