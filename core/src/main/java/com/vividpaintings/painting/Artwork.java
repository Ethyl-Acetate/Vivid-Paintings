// `Artwork.java`: Everything needed to show an image, the files themselves are found by their hashes
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.Pyramid;

import java.util.List;

/**
 * Describes an uploaded image
 * @param hash    Hash of the original file, also its file name, empty for a blank painting
 * @param preview Hash of the preview, empty if the image is small enough to need none.
 *                It is made by the computer of the uploader, so its hash is the only proof that nobody replaced it
 * @param width   Width in pixels
 * @param height  Height in pixels
 * @param alpha   Whether the image has transparent pixels
 */
public record Artwork(String hash, String preview, int width, int height, boolean alpha) {
    // A painting without an image
    public static final Artwork BLANK = new Artwork("", "", 1, 1, false);

    // Empty or a hash
    private static final Type<String> OPTIONAL_HASH = Type.text(Hash.LENGTH, text -> text.isEmpty() || Hash.isValid(text));

    public static final Schema<Artwork> SCHEMA = Schema.<Artwork>builder()
            .add("Hash", OPTIONAL_HASH, "", Artwork::hash)
            .add("Preview", OPTIONAL_HASH, "", Artwork::preview)
            .add("Width", Type.integer(1, ImageLimits.MAX_SIDE), 1, Artwork::width)
            .add("Height", Type.integer(1, ImageLimits.MAX_SIDE), 1, Artwork::height)
            .add("Alpha", Type.bool(), false, Artwork::alpha)
            .build(v -> new Artwork(v.next(), v.next(), v.next(), v.next(), v.next()).checked());

    /**
     * A helper function to replace data that does not fit together
     * @return the artwork, `BLANK` if it can not be shown
     */
    private Artwork checked() {
        return !isBlank() && hasPreview() != preview.isEmpty() && !hash.equals(preview) ? this : BLANK;
    }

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
     * Get the hashes of all files that belong to this image
     */
    public List<String> files() {
        if (isBlank()) return List.of();
        return hasPreview() ? List.of(hash, preview) : List.of(hash);
    }

    /**
     * Get the hash of one of the two files
     * @param full Whether to get the original instead of the preview
     */
    public String file(boolean full) {
        return full ? hash : preview;
    }

    /**
     * Check whether a file belongs to this image
     */
    public boolean uses(String file) {
        return !file.isEmpty() && (file.equals(hash) || file.equals(preview));
    }
}
