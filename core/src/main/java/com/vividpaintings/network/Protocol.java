// `Protocol.java`: Converts packets to bytes and back, each Minecraft version only has to transport these bytes
package com.vividpaintings.network;

import com.vividpaintings.data.ByteReader;
import com.vividpaintings.data.ByteWriter;
import com.vividpaintings.data.Schema;

import java.io.IOException;
import java.util.List;

public final class Protocol {
    // Has to be increased together with every change of a packet, or of the answer that the other side waits for
    public static final int VERSION = 10;

    // The name of our network channel. Different versions have different channels, so they never try to understand each other
    public static final String CHANNEL = "v" + VERSION;

    // The first byte of a packet is its position in one of these lists
    private static final List<Kind<?>> TO_SERVER = List.of(
            new Kind<>(Packets.UploadStart.class, Packets.UploadStart.SCHEMA),
            new Kind<>(Packets.UploadChunk.class, Packets.UploadChunk.SCHEMA),
            new Kind<>(Packets.UploadCancel.class, Packets.UploadCancel.SCHEMA),
            new Kind<>(Packets.FileRequest.class, Packets.FileRequest.SCHEMA),
            new Kind<>(Packets.DownloadAck.class, Packets.DownloadAck.SCHEMA),
            new Kind<>(Packets.GalleryRequest.class, Packets.GalleryRequest.SCHEMA),
            new Kind<>(Packets.GalleryEdit.class, Packets.GalleryEdit.SCHEMA),
            new Kind<>(Packets.GalleryUpdate.class, Packets.GalleryUpdate.SCHEMA),
            new Kind<>(Packets.Favorite.class, Packets.Favorite.SCHEMA),
            new Kind<>(Packets.EditPainting.class, Packets.EditPainting.SCHEMA),
            new Kind<>(Packets.AttackPainting.class, Packets.AttackPainting.SCHEMA),
            new Kind<>(Packets.Report.class, Packets.Report.SCHEMA),
            new Kind<>(Packets.ReviewRequest.class, Packets.ReviewRequest.SCHEMA),
            new Kind<>(Packets.Unban.class, Packets.Unban.SCHEMA),
            new Kind<>(Packets.ConfigRequest.class, Packets.ConfigRequest.SCHEMA),
            new Kind<>(Packets.ConfigChange.class, Packets.ConfigChange.SCHEMA),
            new Kind<>(Packets.EditSlides.class, Packets.EditSlides.SCHEMA),
            new Kind<>(Packets.EditTags.class, Packets.EditTags.SCHEMA),
            new Kind<>(Packets.LockPainting.class, Packets.LockPainting.SCHEMA),
            new Kind<>(Packets.MenuRequest.class, Packets.MenuRequest.SCHEMA),
            new Kind<>(Packets.WandMode.class, Packets.WandMode.SCHEMA)
    );
    private static final List<Kind<?>> TO_CLIENT = List.of(
            new Kind<>(Packets.UploadProgress.class, Packets.UploadProgress.SCHEMA),
            new Kind<>(Packets.UploadResult.class, Packets.UploadResult.SCHEMA),
            new Kind<>(Packets.FileChunk.class, Packets.FileChunk.SCHEMA),
            new Kind<>(Packets.FileGone.class, Packets.FileGone.SCHEMA),
            new Kind<>(Packets.GalleryPage.class, Packets.GalleryPage.SCHEMA),
            new Kind<>(Packets.PaintingEdited.class, Packets.PaintingEdited.SCHEMA),
            new Kind<>(Packets.OpenMenu.class, Packets.OpenMenu.SCHEMA),
            new Kind<>(Packets.FileAvailable.class, Packets.FileAvailable.SCHEMA),
            new Kind<>(Packets.ReportResult.class, Packets.ReportResult.SCHEMA),
            new Kind<>(Packets.ReviewPage.class, Packets.ReviewPage.SCHEMA),
            new Kind<>(Packets.OpenReview.class, Packets.OpenReview.SCHEMA),
            new Kind<>(Packets.ServerConfig.class, Packets.ServerConfig.SCHEMA),
            new Kind<>(Packets.TagsEdited.class, Packets.TagsEdited.SCHEMA),
            new Kind<>(Packets.Rules.class, Packets.Rules.SCHEMA),
            new Kind<>(Packets.WandModeSet.class, Packets.WandModeSet.SCHEMA)
    );

    /**
     * A packet and its content
     */
    private record Kind<T extends Packet>(Class<T> type, Schema<T> schema) {
        private byte[] encode(int id, Packet packet) {
            ByteWriter out = new ByteWriter();
            out.writeByte(id);
            schema.write(out, type.cast(packet));
            return out.toBytes();
        }
    }

    private Protocol() {
    }

    public static byte[] encode(Packet packet) {
        for (List<Kind<?>> kinds : List.of(TO_SERVER, TO_CLIENT)) {
            for (int id = 0; id < kinds.size(); id++) {
                if (kinds.get(id).type == packet.getClass()) return kinds.get(id).encode(id, packet);
            }
        }
        throw new IllegalArgumentException("The packet is not registered: " + packet.getClass().getName());
    }

    /**
     * Read a packet
     * @param toServer Whether we are the server
     * @throws IOException if it is not valid, then the other side has a bug or wants to cause trouble
     */
    public static Packet decode(byte[] data, boolean toServer) throws IOException {
        ByteReader in = new ByteReader(data);
        List<Kind<?>> kinds = toServer ? TO_SERVER : TO_CLIENT;
        int id = in.readByte();
        if (id >= kinds.size()) throw new IOException("Unknown packet");

        Packet packet = kinds.get(id).schema.read(in);
        in.finish();
        return packet;
    }
}
