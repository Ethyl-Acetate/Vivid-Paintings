// `BannedImage.java`: An image that nobody can upload anymore
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;

import java.util.UUID;

/**
 * Describes a banned image, everything except the hash only helps moderators to recognize it
 * @param hash         The hash of the original file
 * @param name         The name it had in the gallery, empty if it was never uploaded
 * @param uploader     UUID of the player who uploaded it, `PaintingData.NOBODY` if it was never uploaded
 * @param uploaderName Name of that player at the time of the upload
 * @param bannedBy     Name of the moderator who banned it
 * @param created      When it was banned, in milliseconds
 */
public record BannedImage(String hash, String name, UUID uploader, String uploaderName, String bannedBy, long created) {
    // How a banned image is saved and sent
    public static final Schema<BannedImage> SCHEMA = Schema.<BannedImage>builder()
            .require("Image", Type.text(Hash.LENGTH, Hash::isValid), BannedImage::hash)
            .add("Name", Type.name(GalleryEntry.MAX_NAME), "", BannedImage::name)
            .add("Uploader", Type.uuid(), PaintingData.NOBODY, BannedImage::uploader)
            .add("UploaderName", Type.name(Names.MAX_PLAYER), "", BannedImage::uploaderName)
            .add("BannedBy", Type.name(Names.MAX_PLAYER), "", BannedImage::bannedBy)
            .add("Created", Type.longInteger(0, Long.MAX_VALUE), 0L, BannedImage::created)
            .build(v -> new BannedImage(v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));
}
