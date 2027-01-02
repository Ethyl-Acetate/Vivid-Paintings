// `Packets.java`: All packets of this mod
package com.vividpaintings.network;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.ImageReport;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;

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

    // The tags of a single picture
    private static final Type<List<String>> TAGS = Type.list(Type.name(GalleryEntry.MAX_TAG), GalleryEntry.MAX_TAGS);

    // Entity IDs can be any number
    private static final Type<Integer> ENTITY = Type.integer(Integer.MIN_VALUE, Integer.MAX_VALUE);

    private Packets() {
    }

    /**
     * The value of a setting as a text, see `ConfigOption`
     */
    public record Setting(String name, String value) {
        // The maximum length of a name or a value
        private static final int MAX_LENGTH = 64;

        // The maximum number of settings in a packet
        private static final int MAX_COUNT = 100;

        private static final Type<List<Setting>> LIST = Type.list(Schema.<Setting>builder()
                .require("name", Type.name(MAX_LENGTH), Setting::name)
                .require("value", Type.name(MAX_LENGTH), Setting::value)
                .build(v -> new Setting(v.next(), v.next())), MAX_COUNT);
    }

    // ---------- To the server ----------

    /**
     * Announces an upload, the file follows in `UploadChunk` packets and the preview directly behind it
     * @param id          Any number, it is repeated in the answers so they are not mistaken for answers to an earlier upload
     * @param previewSize Bytes of the preview, 0 if the image is small enough to need none
     */
    public record UploadStart(int id, Artwork artwork, String name, boolean hidden, int width, int height, List<String> tags,
                              int fileSize, int previewSize) implements Packet {
        static final Schema<UploadStart> SCHEMA = Schema.<UploadStart>builder()
                .require("id", POSITIVE, UploadStart::id)
                .require("artwork", Artwork.SCHEMA, UploadStart::artwork)
                .require("name", Type.name(GalleryEntry.MAX_NAME), UploadStart::name)
                .require("hidden", Type.bool(), UploadStart::hidden)
                .require("width", BLOCKS, UploadStart::width)
                .require("height", BLOCKS, UploadStart::height)
                .require("tags", TAGS, UploadStart::tags)
                .require("fileSize", POSITIVE, UploadStart::fileSize)
                .require("previewSize", POSITIVE, UploadStart::previewSize)
                .build(v -> new UploadStart(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));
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
            DELETE,
            APPROVE, // Let everyone see a picture that waits for a review
            DISMISS, // Keep the picture and forget all reports about it
            PURGE, // Also delete the pictures of other players with the same image
            BAN // Like `PURGE`, and nobody can upload the image again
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
                .require("tags", TAGS, GalleryUpdate::tags)
                .build(v -> new GalleryUpdate(v.next(), v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Changes the tags of several entries of the gallery at once, the answer is `TagsEdited`
     * @param added   Tags that all of them get
     * @param removed Tags that none of them keeps
     */
    public record EditTags(List<UUID> entries, List<String> added, List<String> removed) implements Packet {
        // The maximum number of entries in a packet
        public static final int MAX_ENTRIES = 200;

        static final Schema<EditTags> SCHEMA = Schema.<EditTags>builder()
                .require("entries", Type.list(Type.uuid(), MAX_ENTRIES), EditTags::entries)
                .require("added", TAGS, EditTags::added)
                .require("removed", TAGS, EditTags::removed)
                .build(v -> new EditTags(v.next(), v.next(), v.next()));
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
     * Tells the moderators that there is something wrong with a picture, the answer is `ReportResult`
     * @param entry  The gallery entry, empty to report the image of a painting
     * @param entity The painting, only used without an entry
     * @param image  The hash of the image that the player means, as a painting can have several. Only used without an entry
     */
    public record Report(Optional<UUID> entry, int entity, String image, String reason) implements Packet {
        static final Schema<Report> SCHEMA = Schema.<Report>builder()
                .require("entry", Type.optional(Type.uuid()), Report::entry)
                .require("entity", ENTITY, Report::entity)
                .require("image", Type.text(Hash.LENGTH, text -> text.isEmpty() || Hash.isValid(text)), Report::image)
                .require("reason", Type.name(ImageReport.MAX_REASON), Report::reason)
                .build(v -> new Report(v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Requests one page of the review menu, only moderators get an answer
     */
    public record ReviewRequest(ReviewPage.Tab tab, int page) implements Packet {
        static final Schema<ReviewRequest> SCHEMA = Schema.<ReviewRequest>builder()
                .require("tab", Type.choice(ReviewPage.Tab.class), ReviewRequest::tab)
                .require("page", POSITIVE, ReviewRequest::page)
                .build(v -> new ReviewRequest(v.next(), v.next()));
    }

    /**
     * Allows everyone to upload a banned image again
     * @param hash The hash of the original file
     */
    public record Unban(String hash) implements Packet {
        static final Schema<Unban> SCHEMA = Schema.<Unban>builder()
                .require("hash", FILE, Unban::hash)
                .build(v -> new Unban(v.next()));
    }

    /**
     * Requests the settings of the server. From then on the server also tells about every change
     */
    public record ConfigRequest() implements Packet {
        static final Schema<ConfigRequest> SCHEMA = Schema.<ConfigRequest>builder().build(v -> new ConfigRequest());
    }

    /**
     * Changes settings of the server
     * @param values Only the settings that have to change
     */
    public record ConfigChange(List<Setting> values) implements Packet {
        static final Schema<ConfigChange> SCHEMA = Schema.<ConfigChange>builder()
                .require("values", Setting.LIST, ConfigChange::values)
                .build(v -> new ConfigChange(v.next()));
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
     * One image of a slideshow as a player wants it
     * @param image The hash of the original file, enough to find it if the painting already has this image
     * @param entry The gallery entry of an image that was just added, empty for all others
     */
    public record SlideChoice(String image, Optional<UUID> entry) {
        private static final Type<List<SlideChoice>> LIST = Type.list(Schema.<SlideChoice>builder()
                .require("image", FILE, SlideChoice::image)
                .require("entry", Type.optional(Type.uuid()), SlideChoice::entry)
                .build(v -> new SlideChoice(v.next(), v.next())), Slideshow.MAX_SLIDES);
    }

    /**
     * Changes the slideshow of a painting, the answer is `PaintingEdited`
     * @param id       Any number, it is repeated in the answer
     * @param slides   All images in their order, including the first one
     * @param settings When to switch between them, it contains no images itself
     */
    public record EditSlides(int id, int entity, List<SlideChoice> slides, Slideshow settings) implements Packet {
        static final Schema<EditSlides> SCHEMA = Schema.<EditSlides>builder()
                .require("id", POSITIVE, EditSlides::id)
                .require("entity", ENTITY, EditSlides::entity)
                .require("slides", SlideChoice.LIST, EditSlides::slides)
                .require("settings", Slideshow.SCHEMA, EditSlides::settings)
                .build(v -> new EditSlides(v.next(), v.next(), v.next(), v.next()));
    }

    /**
     * Locks a painting, only a wand can unlock it again
     */
    public record LockPainting(int entity) implements Packet {
        static final Schema<LockPainting> SCHEMA = Schema.<LockPainting>builder()
                .require("entity", ENTITY, LockPainting::entity)
                .build(v -> new LockPainting(v.next()));
    }

    /**
     * Asks for the menu of a painting. The answer is `OpenMenu`, or a message if the player is not allowed to change it
     */
    public record MenuRequest(int entity) implements Packet {
        static final Schema<MenuRequest> SCHEMA = Schema.<MenuRequest>builder()
                .require("entity", ENTITY, MenuRequest::entity)
                .build(v -> new MenuRequest(v.next()));
    }

    /**
     * Changes what the wand in the hand of the player does
     * @param id Chosen by the client, the answer contains the same one
     */
    public record WandMode(int id, Wand.Mode mode) implements Packet {
        static final Schema<WandMode> SCHEMA = Schema.<WandMode>builder()
                .require("id", POSITIVE, WandMode::id)
                .require("mode", Type.choice(Wand.Mode.class), WandMode::mode)
                .build(v -> new WandMode(v.next(), v.next()));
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
     * Tells that the player is allowed to see a file from now on
     */
    public record FileAvailable(String file) implements Packet {
        static final Schema<FileAvailable> SCHEMA = Schema.<FileAvailable>builder()
                .require("file", FILE, FileAvailable::file)
                .build(v -> new FileAvailable(v.next()));
    }

    /**
     * Tells how a painting looks after a player tried to change it.
     * The position can be different, and everything stays as it was if there is not enough space
     * @param id    The number of the change
     * @param block The block in front of the one it hangs on now
     * @param data  Everything about the painting, the offset of its style starts at this block
     */
    public record PaintingEdited(int id, GridPos block, PaintingData data) implements Packet {
        static final Schema<PaintingEdited> SCHEMA = Schema.<PaintingEdited>builder()
                .require("id", POSITIVE, PaintingEdited::id)
                .require("block", GridPos.SCHEMA, PaintingEdited::block)
                .require("data", PaintingData.SCHEMA, PaintingEdited::data)
                .build(v -> new PaintingEdited(v.next(), v.next(), v.next()));
    }

    /**
     * Tells what happened to the tags of several pictures
     * @param changed The number of pictures that were changed
     * @param full    The names of the pictures that stayed as they were because they would have too many tags
     */
    public record TagsEdited(int changed, List<String> full) implements Packet {
        static final Schema<TagsEdited> SCHEMA = Schema.<TagsEdited>builder()
                .require("changed", POSITIVE, TagsEdited::changed)
                .require("full", Type.list(Type.name(GalleryEntry.MAX_NAME), EditTags.MAX_ENTRIES), TagsEdited::full)
                .build(v -> new TagsEdited(v.next(), v.next()));
    }

    /**
     * Tells the settings that the client needs to find a place for a painting in the same way as the server.
     * Every player gets it after joining and when it changes
     * @param maxAvoidBlocks How far a painting is moved to find enough space
     */
    public record Rules(int maxAvoidBlocks) implements Packet {
        static final Schema<Rules> SCHEMA = Schema.<Rules>builder()
                .require("maxAvoidBlocks", Type.integer(0, PaintingStyle.MAX_SIZE), Rules::maxAvoidBlocks)
                .build(v -> new Rules(v.next()));
    }

    /**
     * The answer to `WandMode`, sent after the item itself. All items that arrive later are newer than the choice of the player
     */
    public record WandModeSet(int id) implements Packet {
        static final Schema<WandModeSet> SCHEMA = Schema.<WandModeSet>builder()
                .require("id", POSITIVE, WandModeSet::id)
                .build(v -> new WandModeSet(v.next()));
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
     * @param openCases The number of pictures that wait for a moderator, always 0 for other players
     * @param quota     What the player has uploaded, together with their own limits
     */
    public record GalleryPage(List<GalleryEntry> entries, List<UUID> favorites, List<String> tags, int page, int pages,
                              boolean canUpload, boolean moderator, boolean canDelete, int openCases,
                              ImageLimits limits, Quota quota) implements Packet {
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
                .require("openCases", POSITIVE, GalleryPage::openCases)
                .require("limits", LIMITS, GalleryPage::limits)
                .require("quota", Quota.SCHEMA, GalleryPage::quota)
                .build(v -> new GalleryPage(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(),
                        v.next(), v.next()));
    }

    /**
     * Answers a report
     * @param error The name of the reason why it was not accepted, empty if it was
     */
    public record ReportResult(String error) implements Packet {
        static final Schema<ReportResult> SCHEMA = Schema.<ReportResult>builder()
                .require("error", Type.name(MAX_ERROR), ReportResult::error)
                .build(v -> new ReportResult(v.next()));
    }

    /**
     * One page of the review menu, either a single picture or a part of the list of banned images
     * @param pending   The number of all pictures that wait for a review
     * @param reported  The number of all pictures with reports
     * @param canDelete Whether the player can delete and ban the images of others
     * @param entry     The picture on this page, empty if there is none
     * @param similar   The banned image that looks nearly the same as this picture, empty if there is none
     * @param reports   All reports about this picture
     * @param banned    The banned images on this page
     */
    public record ReviewPage(Tab tab, int page, int pages, int pending, int reported, boolean canDelete, Optional<GalleryEntry> entry,
                             Optional<BannedImage> similar, List<ImageReport> reports, List<BannedImage> banned) implements Packet {
        // Banned images on one page
        public static final int BANNED_SIZE = 6;

        // The maximum number of reports that are sent, the server never stores more about a single picture
        private static final int MAX_REPORTS = 100;

        static final Schema<ReviewPage> SCHEMA = Schema.<ReviewPage>builder()
                .require("tab", Type.choice(Tab.class), ReviewPage::tab)
                .require("page", POSITIVE, ReviewPage::page)
                .require("pages", POSITIVE, ReviewPage::pages)
                .require("pending", POSITIVE, ReviewPage::pending)
                .require("reported", POSITIVE, ReviewPage::reported)
                .require("canDelete", Type.bool(), ReviewPage::canDelete)
                .require("entry", Type.optional(GalleryEntry.SCHEMA), ReviewPage::entry)
                .require("similar", Type.optional(BannedImage.SCHEMA), ReviewPage::similar)
                .require("reports", Type.list(ImageReport.SCHEMA, MAX_REPORTS), ReviewPage::reports)
                .require("banned", Type.list(BannedImage.SCHEMA, BANNED_SIZE), ReviewPage::banned)
                .build(v -> new ReviewPage(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

        public enum Tab {
            PENDING,
            REPORTED,
            BANNED
        }
    }

    /**
     * Opens the review menu
     */
    public record OpenReview() implements Packet {
        static final Schema<OpenReview> SCHEMA = Schema.<OpenReview>builder().build(v -> new OpenReview());
    }

    /**
     * The settings of the server
     * @param allowed Whether the player can change them
     * @param values  Empty if the player is not allowed to change them
     */
    public record ServerConfig(boolean allowed, List<Setting> values) implements Packet {
        static final Schema<ServerConfig> SCHEMA = Schema.<ServerConfig>builder()
                .require("allowed", Type.bool(), ServerConfig::allowed)
                .require("values", Setting.LIST, ServerConfig::values)
                .build(v -> new ServerConfig(v.next(), v.next()));
    }
}
