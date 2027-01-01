// `GalleryEntry.java`: One uploaded picture as it is listed in the gallery
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.UUID;

/**
 * Describes a picture in the gallery
 * @param id          A random ID
 * @param artwork     The image, several entries can share the same one
 * @param name        The name chosen by its uploader
 * @param owner       UUID of the player who uploaded it
 * @param ownerName   Name of that player at the time of the upload
 * @param hidden      Whether only its uploader can see and use it
 * @param width       Suggested width in blocks
 * @param height      Suggested height in blocks
 * @param created     When it was uploaded, in milliseconds
 * @param fileSize    Size of the original in bytes
 * @param previewSize Size of the preview in bytes, 0 if there is none
 */
public record GalleryEntry(UUID id, Artwork artwork, String name, UUID owner, String ownerName, boolean hidden,
                           int width, int height, long created, int fileSize, int previewSize) {
    // The maximum length of a name
    public static final int MAX_NAME = 100;

    public static final Schema<GalleryEntry> SCHEMA = Schema.<GalleryEntry>builder()
            .require("Id", Type.uuid(), GalleryEntry::id)
            .require("Artwork", Artwork.SCHEMA, GalleryEntry::artwork)
            .add("Name", Type.name(MAX_NAME), "?", GalleryEntry::name)
            .require("Owner", Type.uuid(), GalleryEntry::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), "?", GalleryEntry::ownerName)
            .add("Hidden", Type.bool(), false, GalleryEntry::hidden)
            .add("Width", Type.integer(1, PaintingStyle.MAX_SIZE), 1, GalleryEntry::width)
            .add("Height", Type.integer(1, PaintingStyle.MAX_SIZE), 1, GalleryEntry::height)
            .add("Created", Type.longInteger(0, Long.MAX_VALUE), 0L, GalleryEntry::created)
            .require("FileSize", Type.integer(1, Integer.MAX_VALUE), GalleryEntry::fileSize)
            .require("PreviewSize", Type.integer(0, Integer.MAX_VALUE), GalleryEntry::previewSize)
            .build(v -> new GalleryEntry(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(),
                    v.next(), v.next(), v.next(), v.next(), v.next()));

    /**
     * Create a copy with a different visibility
     */
    public GalleryEntry withHidden(boolean value) {
        return new GalleryEntry(id, artwork, name, owner, ownerName, value, width, height, created, fileSize, previewSize);
    }

    /**
     * Get the size of both files in bytes
     */
    public long totalSize() {
        return (long) fileSize + previewSize;
    }

    /**
     * Get the size of one of the files
     * @param file The hash of the file, which has to belong to this picture
     */
    public int sizeOf(String file) {
        return file.equals(artwork.hash()) ? fileSize : previewSize;
    }
}
