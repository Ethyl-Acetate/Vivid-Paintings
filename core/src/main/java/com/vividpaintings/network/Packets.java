// `Packets.java`: All packets of this mod
package com.vividpaintings.network;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingStyle;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class Packets {
    // Bytes of an image in a single packet, packets to the server can not be larger than 32 KB
    public static final int CHUNK = 30 * 1024;

    // The maximum number of bytes that are on their way without being confirmed,
    // this adapts the speed to the connection and keeps it responsive
    public static final int WINDOW = 1024 * 1024;

    // The maximum length of the name of an error
    private static final int MAX_ERROR = 64;

    // The name of a file
    private static final Type<String> FILE = Type.text(Hash.LENGTH, Hash::isValid);

    private static final Type<byte[]> DATA = Type.bytes(CHUNK);

    private static final Type<Integer> POSITIVE = Type.integer(0, Integer.MAX_VALUE);

    // The size of a painting in blocks
    private static final Type<Integer> BLOCKS = Type.integer(1, PaintingStyle.MAX_SIZE);

    // Entity IDs can be any number
    private static final Type<Integer> ENTITY = Type.integer(Integer.MIN_VALUE, Integer.MAX_VALUE);

    private Packets() {
    }

    // ---------- To the server ----------

    /**
     * Announces an upload, the file follows in `UploadChunk` packets and the preview directly behind it
     * @param id          Any number, it is repeated in the answers so they are not mistaken for answers to an earlier upload
     * @param previewSize Bytes of the preview, 0 if the image is small enough to need none
     */
    public record UploadStart(int id, Artwork artwork, String name, boolean hidden, int width, int height,
                              int fileSize, int previewSize) implements Packet {
        static final Schema<UploadStart> SCHEMA = Schema.<UploadStart>builder()
                .require("id", POSITIVE, UploadStart::id)
                .require("artwork", Artwork.SCHEMA, UploadStart::artwork)
                .require("name", Type.name(GalleryEntry.MAX_NAME), UploadStart::name)
                .require("hidden", Type.bool(), UploadStart::hidden)
                .require("width", BLOCKS, UploadStart::width)
                .require("height", BLOCKS, UploadStart::height)
                .require("fileSize", POSITIVE, UploadStart::fileSize)
                .require("previewSize", POSITIVE, UploadStart::previewSize)
                .build(v -> new UploadStart(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * The next part of an upload
     */
    public record UploadChunk(byte[] data) implements Packet {
        static final Schema<UploadChunk> SCHEMA = Schema.<UploadChunk>builder()
                .require("data", DATA, UploadChunk::data)
                .build(v -> new UploadChunk(v.next()));
    }

    /**
     * Stops the upload in progress
     */
    public record UploadCancel() implements Packet {
        static final Schema<UploadCancel> SCHEMA = Schema.<UploadCancel>builder().build(v -> new UploadCancel());
    }

    /**
     * Requests the original or the preview of an image
     * @param file   The hash of the file
     * @param cached Whether the file is already on the disk of the player,
     *               then the server only answers if it was deleted in the meantime
     */
    public record FileRequest(String file, boolean cached) implements Packet {
        static final Schema<FileRequest> SCHEMA = Schema.<FileRequest>builder()
                .require("file", FILE, FileRequest::file)
                .require("cached", Type.bool(), FileRequest::cached)
                .build(v -> new FileRequest(v.next(), v.next()));
    }

    /**
     * Confirms that bytes of a download arrived
     */
    public record DownloadAck(int bytes) implements Packet {
        static final Schema<DownloadAck> SCHEMA = Schema.<DownloadAck>builder()
                .require("bytes", POSITIVE, DownloadAck::bytes)
                .build(v -> new DownloadAck(v.next()));
    }

    /**
     * Requests one page of the gallery
     */
    public record GalleryRequest(GallerySearch search, int page) implements Packet {
        static final Schema<GalleryRequest> SCHEMA = Schema.<GalleryRequest>builder()
                .require("search", GallerySearch.SCHEMA, GalleryRequest::search)
                .require("page", POSITIVE, GalleryRequest::page)
                .build(v -> new GalleryRequest(v.next(), v.next()));
    }

    /**
     * Changes an entry of the gallery
     */
    public record GalleryEdit(UUID entry, Action action) implements Packet {
        static final Schema<GalleryEdit> SCHEMA = Schema.<GalleryEdit>builder()
                .require("entry", Type.uuid(), GalleryEdit::entry)
                .require("action", Type.choice(Action.class), GalleryEdit::action)
                .build(v -> new GalleryEdit(v.next(), v.next()));

        public enum Action {
            HIDE,
            SHOW,
            DELETE
        }
    }

    /**
     * Changes the information about an entry of the gallery
     * @param width  The suggested width in blocks
     * @param height The suggested height in blocks
     */
    public record GalleryUpdate(UUID entry, String name, int width, int height, List<String> tags) implements Packet {
        static final Schema<GalleryUpdate> SCHEMA = Schema.<GalleryUpdate>builder()
                .require("entry", Type.uuid(), GalleryUpdate::entry)
                .require("name", Type.name(GalleryEntry.MAX_NAME), GalleryUpdate::name)
                .require("width", BLOCKS, GalleryUpdate::width)
                .require("height", BLOCKS, GalleryUpdate::height)
                .require("tags", Type.list(Type.name(GalleryEntry.MAX_TAG), GalleryEntry.MAX_TAGS), GalleryUpdate::tags)
                .build(v -> new GalleryUpdate(v.next(), v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Adds an entry of the gallery to the favorites of the player, or removes it
     */
    public record Favorite(UUID entry, boolean favorite) implements Packet {
        static final Schema<Favorite> SCHEMA = Schema.<Favorite>builder()
                .require("entry", Type.uuid(), Favorite::entry)
                .require("favorite", Type.bool(), Favorite::favorite)
                .build(v -> new Favorite(v.next(), v.next()));
    }

    /**
     * Changes a painting on the wall
     * @param id    Any number, it is repeated in the answer
     * @param block Where the client believes the painting is, the offset of `style` starts at this block
     * @param entry The gallery entry to show, empty to keep the current image
     * @param exact Whether the player moved the painting to an exact position,
     *              otherwise the server can move it a bit if there is not enough space
     */
    public record EditPainting(int id, int entity, GridPos block, Optional<UUID> entry, PaintingStyle style,
                               boolean exact) implements Packet {
        static final Schema<EditPainting> SCHEMA = Schema.<EditPainting>builder()
                .require("id", POSITIVE, EditPainting::id)
                .require("entity", ENTITY, EditPainting::entity)
                .require("block", GridPos.SCHEMA, EditPainting::block)
                .require("entry", Type.optional(Type.uuid()), EditPainting::entry)
                .require("style", PaintingStyle.SCHEMA, EditPainting::style)
                .require("exact", Type.bool(), EditPainting::exact)
                .build(v -> new EditPainting(v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Attacks a painting whose center is too far away for a normal attack, newer Minecraft versions do not need this
     */
    public record AttackPainting(int entity) implements Packet {
        static final Schema<AttackPainting> SCHEMA = Schema.<AttackPainting>builder()
                .require("entity", ENTITY, AttackPainting::entity)
                .build(v -> new AttackPainting(v.next()));
    }

    // ---------- To the client ----------

    /**
     * Tells how an upload is going
     * @param received Bytes that are not needed anymore, the client may send up to `WINDOW` bytes more.
     *                 The first number can already be higher than 0 if the server knows the file
     */
    public record UploadProgress(int id, int received) implements Packet {
        static final Schema<UploadProgress> SCHEMA = Schema.<UploadProgress>builder()
                .require("id", POSITIVE, UploadProgress::id)
                .require("received", POSITIVE, UploadProgress::received)
                .build(v -> new UploadProgress(v.next(), v.next()));
    }

    /**
     * Ends an upload
     * @param entry The new gallery entry, empty if it failed
     * @param error The name of the reason, empty if it succeeded
     */
    public record UploadResult(int id, Optional<GalleryEntry> entry, String error) implements Packet {
        static final Schema<UploadResult> SCHEMA = Schema.<UploadResult>builder()
                .require("id", POSITIVE, UploadResult::id)
                .require("entry", Type.optional(GalleryEntry.SCHEMA), UploadResult::entry)
                .require("error", Type.name(MAX_ERROR), UploadResult::error)
                .build(v -> new UploadResult(v.next(), v.next(), v.next()));
    }

    /**
     * The next part of a download, parts of the same file always arrive in order
     */
    public record FileChunk(String file, int total, int offset, byte[] data) implements Packet {
        static final Schema<FileChunk> SCHEMA = Schema.<FileChunk>builder()
                .require("file", FILE, FileChunk::file)
                .require("total", POSITIVE, FileChunk::total)
                .require("offset", POSITIVE, FileChunk::offset)
                .require("data", DATA, FileChunk::data)
                .build(v -> new FileChunk(v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Tells that a file does not exist, was deleted, or that the player is not allowed to see it.
     * It is always the same answer, so nobody can find out whether an image exists
     */
    public record FileGone(String file) implements Packet {
        static final Schema<FileGone> SCHEMA = Schema.<FileGone>builder()
                .require("file", FILE, FileGone::file)
                .build(v -> new FileGone(v.next()));
    }

    /**
     * Tells how a painting looks after a player tried to change it.
     * The position can be different, and everything stays as it was if there is not enough space
     * @param id    The number of the change
     * @param block The block in front of the one it hangs on now
     */
    public record PaintingEdited(int id, GridPos block, Artwork artwork, PaintingStyle style) implements Packet {
        static final Schema<PaintingEdited> SCHEMA = Schema.<PaintingEdited>builder()
                .require("id", POSITIVE, PaintingEdited::id)
                .require("block", GridPos.SCHEMA, PaintingEdited::block)
                .require("artwork", Artwork.SCHEMA, PaintingEdited::artwork)
                .require("style", PaintingStyle.SCHEMA, PaintingEdited::style)
                .build(v -> new PaintingEdited(v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Opens the menu of a painting, only sent if the player is allowed to change it
     */
    public record OpenMenu(int entity) implements Packet {
        static final Schema<OpenMenu> SCHEMA = Schema.<OpenMenu>builder()
                .require("entity", ENTITY, OpenMenu::entity)
                .build(v -> new OpenMenu(v.next()));
    }

    /**
     * One page of the gallery
     * @param favorites The entries on this page that are favorites of the player
     * @param tags      Tags of all pictures the player can see, the most common ones first
     * @param moderator Whether the player can change, hide and show the images of others
     * @param canDelete Whether the player can delete the images of others
     */
    public record GalleryPage(List<GalleryEntry> entries, List<UUID> favorites, List<String> tags, int page, int pages,
                              boolean canUpload, boolean moderator, boolean canDelete, ImageLimits limits) implements Packet {
        // Entries on one page
        public static final int SIZE = 18;

        // More tags would only be confusing, all others can still be found with the search text
        public static final int MAX_TAGS = 200;

        private static final Schema<ImageLimits> LIMITS = Schema.<ImageLimits>builder()
                .require("side", POSITIVE, ImageLimits::maxSide)
                .require("pixels", POSITIVE, ImageLimits::maxPixels)
                .require("fileSize", POSITIVE, ImageLimits::maxFileSize)
                .build(v -> new ImageLimits(v.next(), v.next(), v.next()));

        static final Schema<GalleryPage> SCHEMA = Schema.<GalleryPage>builder()
                .require("entries", Type.list(GalleryEntry.SCHEMA, SIZE), GalleryPage::entries)
                .require("favorites", Type.list(Type.uuid(), SIZE), GalleryPage::favorites)
                .require("tags", Type.list(Type.name(GalleryEntry.MAX_TAG), MAX_TAGS), GalleryPage::tags)
                .require("page", POSITIVE, GalleryPage::page)
                .require("pages", POSITIVE, GalleryPage::pages)
                .require("canUpload", Type.bool(), GalleryPage::canUpload)
                .require("moderator", Type.bool(), GalleryPage::moderator)
                .require("canDelete", Type.bool(), GalleryPage::canDelete)
                .require("limits", LIMITS, GalleryPage::limits)
                .build(v -> new GalleryPage(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));
    }
}
