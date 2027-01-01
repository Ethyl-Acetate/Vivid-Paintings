// `Payloads.java`: All packets of this mod
package com.vividpaintings.network;

import com.vividpaintings.Artwork;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingStyle;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class Payloads {
    // Bytes of an image in a single packet, packets to the server can not be larger than 32 KB
    public static final int CHUNK = 30 * 1024;

    // The maximum number of bytes that are on their way without being confirmed,
    // this adapts the speed to the connection and keeps it responsive
    public static final int WINDOW = 1024 * 1024;

    // The maximum length of a search text
    public static final int MAX_QUERY = 64;

    // The length of a hash
    private static final int MAX_HASH = 64;

    // The maximum length of a translation key
    private static final int MAX_KEY = 128;

    private Payloads() {
    }

    /**
     * Helper to create the type of a packet
     */
    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeOf(String name) {
        return new CustomPacketPayload.Type<>(VividPaintings.id(name));
    }

    // ---------- To the server ----------

    /**
     * Announces an upload, the file follows in `UploadChunk` packets and the preview directly behind it
     * @param previewSize Bytes of the preview, 0 if the image is small enough to need none
     */
    public record UploadStart(Artwork artwork, String name, boolean hidden, int width, int height,
                              int fileSize, int previewSize) implements CustomPacketPayload {
        public static final Type<UploadStart> TYPE = typeOf("upload_start");
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadStart> CODEC = StreamCodec.ofMember(UploadStart::write, UploadStart::read);

        private void write(RegistryFriendlyByteBuf buf) {
            Artwork.STREAM_CODEC.encode(buf, artwork);
            buf.writeUtf(name, GalleryEntry.MAX_NAME);
            buf.writeBoolean(hidden);
            buf.writeVarInt(width);
            buf.writeVarInt(height);
            buf.writeVarInt(fileSize);
            buf.writeVarInt(previewSize);
        }

        private static UploadStart read(RegistryFriendlyByteBuf buf) {
            return new UploadStart(Artwork.STREAM_CODEC.decode(buf), buf.readUtf(GalleryEntry.MAX_NAME), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }

        @Override
        public Type<UploadStart> type() {
            return TYPE;
        }
    }

    /**
     * The next part of an upload
     */
    public record UploadChunk(byte[] data) implements CustomPacketPayload {
        public static final Type<UploadChunk> TYPE = typeOf("upload_chunk");
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadChunk> CODEC = StreamCodec.composite(
                ByteBufCodecs.byteArray(CHUNK), UploadChunk::data, UploadChunk::new);

        @Override
        public Type<UploadChunk> type() {
            return TYPE;
        }
    }

    /**
     * Requests an image
     * @param full   Whether to send the original instead of the preview
     * @param cached Whether the image is already on the disk of the player,
     *               then the server only answers if it was deleted in the meantime
     */
    public record ImageRequest(String hash, boolean full, boolean cached) implements CustomPacketPayload {
        public static final Type<ImageRequest> TYPE = typeOf("image_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, ImageRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_HASH), ImageRequest::hash,
                ByteBufCodecs.BOOL, ImageRequest::full,
                ByteBufCodecs.BOOL, ImageRequest::cached,
                ImageRequest::new);

        @Override
        public Type<ImageRequest> type() {
            return TYPE;
        }
    }

    /**
     * Confirms that bytes of a download arrived
     */
    public record DownloadAck(int bytes) implements CustomPacketPayload {
        public static final Type<DownloadAck> TYPE = typeOf("download_ack");
        public static final StreamCodec<RegistryFriendlyByteBuf, DownloadAck> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, DownloadAck::bytes, DownloadAck::new);

        @Override
        public Type<DownloadAck> type() {
            return TYPE;
        }
    }

    /**
     * Requests one page of the gallery
     */
    public record GalleryRequest(String query, boolean mine, int page) implements CustomPacketPayload {
        public static final Type<GalleryRequest> TYPE = typeOf("gallery_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, GalleryRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_QUERY), GalleryRequest::query,
                ByteBufCodecs.BOOL, GalleryRequest::mine,
                ByteBufCodecs.VAR_INT, GalleryRequest::page,
                GalleryRequest::new);

        @Override
        public Type<GalleryRequest> type() {
            return TYPE;
        }
    }

    /**
     * Changes an entry of the gallery
     */
    public record GalleryEdit(UUID entry, Action action) implements CustomPacketPayload {
        public static final Type<GalleryEdit> TYPE = typeOf("gallery_edit");
        public static final StreamCodec<RegistryFriendlyByteBuf, GalleryEdit> CODEC = StreamCodec.of(
                (buf, value) -> {
                    UUIDUtil.STREAM_CODEC.encode(buf, value.entry);
                    buf.writeEnum(value.action);
                },
                buf -> new GalleryEdit(UUIDUtil.STREAM_CODEC.decode(buf), buf.readEnum(Action.class)));

        public enum Action {
            HIDE,
            SHOW,
            DELETE
        }

        @Override
        public Type<GalleryEdit> type() {
            return TYPE;
        }
    }

    /**
     * Changes a painting on the wall
     * @param entry The gallery entry to show, empty to keep the current image
     */
    public record EditPainting(int entity, Optional<UUID> entry, PaintingStyle style) implements CustomPacketPayload {
        public static final Type<EditPainting> TYPE = typeOf("edit_painting");
        public static final StreamCodec<RegistryFriendlyByteBuf, EditPainting> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, EditPainting::entity,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), EditPainting::entry,
                PaintingStyle.STREAM_CODEC, EditPainting::style,
                EditPainting::new);

        @Override
        public Type<EditPainting> type() {
            return TYPE;
        }
    }

    // ---------- To the client ----------

    /**
     * Tells how an upload is going
     * @param received Bytes that arrived so far, the client may send up to `WINDOW` bytes more
     */
    public record UploadProgress(int received) implements CustomPacketPayload {
        public static final Type<UploadProgress> TYPE = typeOf("upload_progress");
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadProgress> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, UploadProgress::received, UploadProgress::new);

        @Override
        public Type<UploadProgress> type() {
            return TYPE;
        }
    }

    /**
     * Ends an upload
     * @param entry The new gallery entry, empty if it failed
     * @param error The translation key of the reason, empty if it succeeded
     */
    public record UploadResult(Optional<GalleryEntry> entry, String error) implements CustomPacketPayload {
        public static final Type<UploadResult> TYPE = typeOf("upload_result");
        public static final StreamCodec<RegistryFriendlyByteBuf, UploadResult> CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(GalleryEntry.STREAM_CODEC), UploadResult::entry,
                ByteBufCodecs.stringUtf8(MAX_KEY), UploadResult::error,
                UploadResult::new);

        @Override
        public Type<UploadResult> type() {
            return TYPE;
        }
    }

    /**
     * The next part of a download, parts of the same file always arrive in order
     */
    public record ImageChunk(String hash, boolean full, int total, int offset, byte[] data) implements CustomPacketPayload {
        public static final Type<ImageChunk> TYPE = typeOf("image_chunk");
        public static final StreamCodec<RegistryFriendlyByteBuf, ImageChunk> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_HASH), ImageChunk::hash,
                ByteBufCodecs.BOOL, ImageChunk::full,
                ByteBufCodecs.VAR_INT, ImageChunk::total,
                ByteBufCodecs.VAR_INT, ImageChunk::offset,
                ByteBufCodecs.byteArray(CHUNK), ImageChunk::data,
                ImageChunk::new);

        @Override
        public Type<ImageChunk> type() {
            return TYPE;
        }
    }

    /**
     * Tells that an image does not exist on the server or was deleted
     */
    public record ImageGone(String hash) implements CustomPacketPayload {
        public static final Type<ImageGone> TYPE = typeOf("image_gone");
        public static final StreamCodec<RegistryFriendlyByteBuf, ImageGone> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_HASH), ImageGone::hash, ImageGone::new);

        @Override
        public Type<ImageGone> type() {
            return TYPE;
        }
    }

    /**
     * One page of the gallery
     */
    public record GalleryPage(List<GalleryEntry> entries, int page, int pages, boolean canUpload, boolean moderator,
                              int maxSide, int maxFileSize) implements CustomPacketPayload {
        // Entries on one page
        public static final int SIZE = 18;

        public static final Type<GalleryPage> TYPE = typeOf("gallery_page");
        public static final StreamCodec<RegistryFriendlyByteBuf, GalleryPage> CODEC = StreamCodec.of(
                (buf, value) -> {
                    GalleryEntry.STREAM_CODEC.apply(ByteBufCodecs.list(SIZE)).encode(buf, value.entries);
                    buf.writeVarInt(value.page);
                    buf.writeVarInt(value.pages);
                    buf.writeBoolean(value.canUpload);
                    buf.writeBoolean(value.moderator);
                    buf.writeVarInt(value.maxSide);
                    buf.writeVarInt(value.maxFileSize);
                },
                buf -> new GalleryPage(GalleryEntry.STREAM_CODEC.apply(ByteBufCodecs.list(SIZE)).decode(buf), buf.readVarInt(), buf.readVarInt(),
                        buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt()));

        @Override
        public Type<GalleryPage> type() {
            return TYPE;
        }
    }
}
