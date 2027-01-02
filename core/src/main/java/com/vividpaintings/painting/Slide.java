// `Slide.java`: One image of a painting, together with the player who uploaded it
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.UUID;

/**
 * Describes an image on a painting
 * @param artwork      The image
 * @param uploader     UUID of the player who uploaded it, `NOBODY` if it is unknown.
 *                     Others need it to hide all images of this player
 * @param uploaderName Name of that player at the time of the upload
 * @param name         The name that the picture had in the gallery when it was chosen, empty if it is unknown
 */
public record Slide(Artwork artwork, UUID uploader, String uploaderName, String name) {
    // Stands for a player who is unknown or does not exist
    public static final UUID NOBODY = new UUID(0, 0);

    public static final Schema<Slide> SCHEMA = Schema.<Slide>builder()
            .require("Artwork", Artwork.SCHEMA, Slide::artwork)
            .add("Uploader", Type.uuid(), NOBODY, Slide::uploader)
            .add("UploaderName", Type.name(Names.MAX_PLAYER), "", Slide::uploaderName)
            .add("Name", Type.name(GalleryEntry.MAX_NAME), "", Slide::name)
            .build(v -> new Slide(v.next(), v.next(), v.next(), v.next()));

    /**
     * Get the image of a picture in the gallery
     */
    public static Slide of(GalleryEntry entry) {
        return new Slide(entry.artwork(), entry.owner(), entry.ownerName(), entry.name());
    }
}
