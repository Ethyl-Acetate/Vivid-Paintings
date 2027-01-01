// `Network.java`: Connects every packet with the code that handles it
package com.vividpaintings.network;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkEvent;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.PacketDistributor;
import net.minecraftforge.fml.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

public final class Network {
    // Has to be changed together with the packets, so different versions do not connect
    private static final String PROTOCOL = "1";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            VividPaintings.id("main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    // Every kind of packet has its own number
    private static int nextId;

    private Network() {
    }

    /**
     * Register all packets
     */
    public static void register() {
        toServer(Payloads.UploadStart.class, Payloads.UploadStart::read, (player, p) -> PaintingServer.of(player).uploads().start(player, p));
        toServer(Payloads.UploadChunk.class, Payloads.UploadChunk::read, (player, p) -> PaintingServer.of(player).uploads().receive(player, p.data()));
        toServer(Payloads.ImageRequest.class, Payloads.ImageRequest::read, (player, p) -> PaintingServer.of(player).downloads().request(player, p));
        toServer(Payloads.DownloadAck.class, Payloads.DownloadAck::read, (player, p) -> PaintingServer.of(player).downloads().acknowledge(player, p.bytes()));
        toServer(Payloads.GalleryRequest.class, Payloads.GalleryRequest::read, (player, p) -> PaintingServer.of(player).sendPage(player, p));
        toServer(Payloads.GalleryEdit.class, Payloads.GalleryEdit::read, (player, p) -> PaintingServer.of(player).editGallery(player, p));
        toServer(Payloads.EditPainting.class, Payloads.EditPainting::read, (player, p) -> PaintingServer.of(player).editPainting(player, p));
        toServer(Payloads.AttackPainting.class, Payloads.AttackPainting::read, (player, p) -> PaintingServer.of(player).attackPainting(player, p));

        // These have to stay lambdas instead of method references,
        // as a method reference would load client classes on a dedicated server
        toClient(Payloads.UploadProgress.class, Payloads.UploadProgress::read, p -> ClientNetwork.uploadProgress(p));
        toClient(Payloads.UploadResult.class, Payloads.UploadResult::read, p -> ClientNetwork.uploadResult(p));
        toClient(Payloads.ImageChunk.class, Payloads.ImageChunk::read, p -> ClientNetwork.imageChunk(p));
        toClient(Payloads.ImageGone.class, Payloads.ImageGone::read, p -> ClientNetwork.imageGone(p));
        toClient(Payloads.GalleryPage.class, Payloads.GalleryPage::read, p -> ClientNetwork.galleryPage(p));
    }

    private static <T extends Payload> void toServer(Class<T> type, Function<PacketBuffer, T> reader, BiConsumer<ServerPlayerEntity, T> handler) {
        register(type, reader, NetworkDirection.PLAY_TO_SERVER, (context, payload) -> {
            ServerPlayerEntity player = context.getSender();
            if (player != null) {
                handler.accept(player, payload);
            }
        });
    }

    private static <T extends Payload> void toClient(Class<T> type, Function<PacketBuffer, T> reader, Consumer<T> handler) {
        register(type, reader, NetworkDirection.PLAY_TO_CLIENT, (context, payload) -> handler.accept(payload));
    }

    /**
     * A helper function to register a packet, Forge receives it on a network thread, so the handler is moved to the main thread
     */
    private static <T extends Payload> void register(Class<T> type, Function<PacketBuffer, T> reader, NetworkDirection direction,
                                                     BiConsumer<NetworkEvent.Context, T> handler) {
        CHANNEL.registerMessage(nextId++, type, Payload::write, reader, (payload, supplier) -> {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> handler.accept(context, payload));
            context.setPacketHandled(true);
        }, Optional.of(direction));
    }

    public static void sendToPlayer(ServerPlayerEntity player, Payload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendToServer(Payload payload) {
        CHANNEL.sendToServer(payload);
    }
}
