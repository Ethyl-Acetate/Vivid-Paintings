// `GalleryEntry.java`: One uploaded picture as it is listed in the gallery
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Describes a picture in the gallery
 * @param id          A random ID
 * @param artwork     The image, several entries can share the same one
 * @param name        The name chosen by its uploader
 * @param owner       UUID of the player who uploaded it, `Slide.NOBODY` if it belongs to the server
 * @param ownerName   Name of that player at the time of the upload
 * @param hidden      Whether only its uploader can see and use it, others can still see it on paintings
 * @param pending     Whether a moderator has to approve it first, until then others can not even see it on paintings
 * @param width       Suggested width in blocks
 * @param height      Suggested height in blocks
 * @param tags        Words that describe it, everyone can search for them
 * @param created     When it was uploaded, in milliseconds
 * @param fileSize    Size of the original in bytes
 * @param previewSize Size of the preview in bytes, 0 if there is none
 * @param similar     The hash of a banned image that looks nearly the same, empty if there is none.
 *                    Only important while a moderator has to decide about it
 */
public record GalleryEntry(UUID id, Artwork artwork, String name, UUID owner, String ownerName, boolean hidden, boolean pending,
                           int width, int height, List<String> tags, long created, int fileSize, int previewSize, String similar) {
    // The maximum length of a name
    public static final int MAX_NAME = 100;

    // The maximum length of a tag
    public static final int MAX_TAG = 24;

    // The maximum number of tags of a single picture
    public static final int MAX_TAGS = 8;

    // The longest text with all tags, each one needs a comma and a space
    public static final int MAX_TAG_TEXT = MAX_TAGS * (MAX_TAG + 2);

    // Everything that players could use to separate two tags, also on a Chinese keyboard
    private static final String TAG_SEPARATORS = "[,;#\uFF0C\u3001\uFF1B\uFF03]";

    public static final Schema<GalleryEntry> SCHEMA = Schema.<GalleryEntry>builder()
            .require("Id", Type.uuid(), GalleryEntry::id)
            .require("Artwork", Artwork.SCHEMA, GalleryEntry::artwork)
            .add("Name", Type.name(MAX_NAME), "?", GalleryEntry::name)
            .require("Owner", Type.uuid(), GalleryEntry::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), "?", GalleryEntry::ownerName)
            .add("Hidden", Type.bool(), false, GalleryEntry::hidden)
            .add("Pending", Type.bool(), false, GalleryEntry::pending)
            .add("Width", Type.integer(1, PaintingStyle.MAX_SIZE), 1, GalleryEntry::width)
            .add("Height", Type.integer(1, PaintingStyle.MAX_SIZE), 1, GalleryEntry::height)
            .add("Tags", Type.list(Type.name(MAX_TAG), MAX_TAGS), Collections.emptyList(), GalleryEntry::tags)
            .add("Created", Type.longInteger(0, Long.MAX_VALUE), 0L, GalleryEntry::created)
            .require("FileSize", Type.integer(1, Integer.MAX_VALUE), GalleryEntry::fileSize)
            .require("PreviewSize", Type.integer(0, Integer.MAX_VALUE), GalleryEntry::previewSize)
            .add("Similar", Type.text(Hash.LENGTH, text -> text.isEmpty() || Hash.isValid(text)), "", GalleryEntry::similar)
            .build(v -> new GalleryEntry(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(),
                    v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

    /**
     * Constructor
     * <br>Brings the tags into a common form, so the same tag is never written in two ways
     */
    public GalleryEntry {
        tags = cleanTags(tags);
    }

    /**
     * Create a copy with a different visibility
     */
    public GalleryEntry withHidden(boolean value) {
        return new GalleryEntry(id, artwork, name, owner, ownerName, value, pending, width, height, tags, created, fileSize, previewSize, similar);
    }

    /**
     * Create a copy that waits for a review, or that does not wait for one anymore
     */
    public GalleryEntry withPending(boolean value) {
        return new GalleryEntry(id, artwork, name, owner, ownerName, hidden, value, width, height, tags, created, fileSize, previewSize, similar);
    }

    /**
     * Create a copy that looks similar to another banned image, or to none if the hash is empty
     */
    public GalleryEntry withSimilar(String value) {
        return new GalleryEntry(id, artwork, name, owner, ownerName, hidden, pending, width, height, tags, created, fileSize, previewSize, value);
    }

    /**
     * Check whether it belongs to the server and not to a player
     */
    public boolean isPreset() {
        return owner.equals(Slide.NOBODY);
    }

    /**
     * Check whether everyone can find and use it
     */
    public boolean isPublic() {
        return !hidden && !pending;
    }

    /**
     * Create a copy with everything that can be changed after the upload
     * @param newName The new name, nothing changes if it is empty
     */
    public GalleryEntry withInfo(String newName, int newWidth, int newHeight, List<String> newTags) {
        return new GalleryEntry(id, artwork, newName.isEmpty() ? name : newName, owner, ownerName, hidden, pending,
                newWidth, newHeight, newTags, created, fileSize, previewSize, similar);
    }

    /**
     * Create a copy with some more and some fewer tags
     * @return the changed entry, null if it would have too many tags
     */
    public GalleryEntry withTags(List<String> added, List<String> removed) {
        Set<String> changed = new LinkedHashSet<>(tags);
        // The text of the players could be written in another way
        changed.removeAll(cleanTags(removed));
        changed.addAll(cleanTags(added));
        return changed.size() > MAX_TAGS ? null : withInfo(name, width, height, new ArrayList<>(changed));
    }

    /**
     * Get the tags from a text that was typed by a player
     */
    public static List<String> parseTags(String text) {
        return cleanTags(Arrays.asList(text.split(TAG_SEPARATORS)));
    }

    /**
     * A helper function to remove everything from a list of tags that is not allowed
     */
    private static List<String> cleanTags(Collection<String> tags) {
        List<String> cleaned = new ArrayList<>();
        for (String tag : tags) {
            String text = Names.clean(tag.replaceAll(TAG_SEPARATORS, " ").toLowerCase(Locale.ROOT), MAX_TAG);
            if (!text.isEmpty() && !cleaned.contains(text) && cleaned.size() < MAX_TAGS) {
                cleaned.add(text);
            }
        }
        return Collections.unmodifiableList(cleaned);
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
