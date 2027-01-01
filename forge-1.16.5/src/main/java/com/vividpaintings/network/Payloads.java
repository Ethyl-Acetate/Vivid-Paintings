// `Payloads.java`: All packets of this mod
package com.vividpaintings.network;

import com.vividpaintings.Artwork;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.entity.PaintingStyle;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketBuffer;

import java.util.ArrayList;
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

    // ---------- To the server ----------

    /**
     * Announces an upload, the file follows in `UploadChunk` packets and the preview directly behind it
     * @param previewSize Bytes of the preview, 0 if the image is small enough to need none
     */
    public record UploadStart(Artwork artwork, String name, boolean hidden, int width, int height,
                              int fileSize, int previewSize) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            artwork.write(buf);
            buf.writeUtf(name, GalleryEntry.MAX_NAME);
            buf.writeBoolean(hidden);
            buf.writeVarInt(width);
            buf.writeVarInt(height);
            buf.writeVarInt(fileSize);
            buf.writeVarInt(previewSize);
        }

        static UploadStart read(PacketBuffer buf) {
            return new UploadStart(Artwork.read(buf), buf.readUtf(GalleryEntry.MAX_NAME), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }
    }

    /**
     * The next part of an upload
     */
    public record UploadChunk(byte[] data) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeByteArray(data);
        }

        static UploadChunk read(PacketBuffer buf) {
            return new UploadChunk(buf.readByteArray(CHUNK));
        }
    }

    /**
     * Requests an image
     * @param full   Whether to send the original instead of the preview
     * @param cached Whether the image is already on the disk of the player,
     *               then the server only answers if it was deleted in the meantime
     */
    public record ImageRequest(String hash, boolean full, boolean cached) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeUtf(hash, MAX_HASH);
            buf.writeBoolean(full);
            buf.writeBoolean(cached);
        }

        static ImageRequest read(PacketBuffer buf) {
            return new ImageRequest(buf.readUtf(MAX_HASH), buf.readBoolean(), buf.readBoolean());
        }
    }

    /**
     * Confirms that bytes of a download arrived
     */
    public record DownloadAck(int bytes) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(bytes);
        }

        static DownloadAck read(PacketBuffer buf) {
            return new DownloadAck(buf.readVarInt());
        }
    }

    /**
     * Requests one page of the gallery
     */
    public record GalleryRequest(String query, boolean mine, int page) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeUtf(query, MAX_QUERY);
            buf.writeBoolean(mine);
            buf.writeVarInt(page);
        }

        static GalleryRequest read(PacketBuffer buf) {
            return new GalleryRequest(buf.readUtf(MAX_QUERY), buf.readBoolean(), buf.readVarInt());
        }
    }

    /**
     * Changes an entry of the gallery
     */
    public record GalleryEdit(UUID entry, Action action) implements Payload {
        public enum Action {
            HIDE,
            SHOW,
            DELETE
        }

        @Override
        public void write(PacketBuffer buf) {
            buf.writeUUID(entry);
            buf.writeEnum(action);
        }

        static GalleryEdit read(PacketBuffer buf) {
            return new GalleryEdit(buf.readUUID(), buf.readEnum(Action.class));
        }
    }

    /**
     * Changes a painting on the wall
     * @param entry The gallery entry to show, empty to keep the current image
     */
    public record EditPainting(int entity, Optional<UUID> entry, PaintingStyle style) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(entity);
            buf.writeBoolean(entry.isPresent());
            entry.ifPresent(buf::writeUUID);
            style.write(buf);
        }

        static EditPainting read(PacketBuffer buf) {
            return new EditPainting(buf.readVarInt(), buf.readBoolean() ? Optional.of(buf.readUUID()) : Optional.empty(), PaintingStyle.read(buf));
        }
    }

    /**
     * Breaks a painting that is too big for the distance check of Minecraft
     */
    public record AttackPainting(int entity) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(entity);
        }

        static AttackPainting read(PacketBuffer buf) {
            return new AttackPainting(buf.readVarInt());
        }
    }

    // ---------- To the client ----------

    /**
     * Tells how an upload is going
     * @param received Bytes that arrived so far, the client may send up to `WINDOW` bytes more
     */
    public record UploadProgress(int received) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(received);
        }

        static UploadProgress read(PacketBuffer buf) {
            return new UploadProgress(buf.readVarInt());
        }
    }

    /**
     * Ends an upload
     * @param entry The new gallery entry, empty if it failed
     * @param error The translation key of the reason, empty if it succeeded
     */
    public record UploadResult(Optional<GalleryEntry> entry, String error) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeBoolean(entry.isPresent());
            entry.ifPresent(value -> value.write(buf));
            buf.writeUtf(error, MAX_KEY);
        }

        static UploadResult read(PacketBuffer buf) {
            return new UploadResult(buf.readBoolean() ? Optional.of(GalleryEntry.read(buf)) : Optional.empty(), buf.readUtf(MAX_KEY));
        }
    }

    /**
     * The next part of a download, parts of the same file always arrive in order
     */
    public record ImageChunk(String hash, boolean full, int total, int offset, byte[] data) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeUtf(hash, MAX_HASH);
            buf.writeBoolean(full);
            buf.writeVarInt(total);
            buf.writeVarInt(offset);
            buf.writeByteArray(data);
        }

        static ImageChunk read(PacketBuffer buf) {
            return new ImageChunk(buf.readUtf(MAX_HASH), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readByteArray(CHUNK));
        }
    }

    /**
     * Tells that an image does not exist on the server or was deleted
     */
    public record ImageGone(String hash) implements Payload {
        @Override
        public void write(PacketBuffer buf) {
            buf.writeUtf(hash, MAX_HASH);
        }

        static ImageGone read(PacketBuffer buf) {
            return new ImageGone(buf.readUtf(MAX_HASH));
        }
    }

    /**
     * One page of the gallery
     */
    public record GalleryPage(List<GalleryEntry> entries, int page, int pages, boolean canUpload, boolean moderator,
                              int maxSide, int maxFileSize) implements Payload {
        // Entries on one page
        public static final int SIZE = 18;

        @Override
        public void write(PacketBuffer buf) {
            buf.writeVarInt(entries.size());
            for (GalleryEntry entry : entries) {
                entry.write(buf);
            }
            buf.writeVarInt(page);
            buf.writeVarInt(pages);
            buf.writeBoolean(canUpload);
            buf.writeBoolean(moderator);
            buf.writeVarInt(maxSide);
            buf.writeVarInt(maxFileSize);
        }

        static GalleryPage read(PacketBuffer buf) {
            int size = buf.readVarInt();
            if (size < 0 || size > SIZE) throw new DecoderException("A gallery page can not have " + size + " entries");

            List<GalleryEntry> entries = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                entries.add(GalleryEntry.read(buf));
            }
            return new GalleryPage(entries, buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt());
        }
    }
}
