// `Network.java`: Connects every packet with the code that handles it
package com.vividpaintings.network;

import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class Network {
    private Network() {
    }

    /**
     * Implemented by each mod loader, all handlers have to be called on the main thread
     */
    public interface Registrar {
        <T extends CustomPacketPayload> void toServer(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                      BiConsumer<ServerPlayer, T> handler);

        <T extends CustomPacketPayload> void toClient(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                      Consumer<T> handler);
    }

    /**
     * Register all packets
     */
    public static void register(Registrar registrar) {
        registrar.toServer(Payloads.UploadStart.TYPE, Payloads.UploadStart.CODEC, (player, p) -> PaintingServer.of(player).uploads().start(player, p));
        registrar.toServer(Payloads.UploadChunk.TYPE, Payloads.UploadChunk.CODEC, (player, p) -> PaintingServer.of(player).uploads().receive(player, p.data()));
        registrar.toServer(Payloads.ImageRequest.TYPE, Payloads.ImageRequest.CODEC, (player, p) -> PaintingServer.of(player).downloads().request(player, p));
        registrar.toServer(Payloads.DownloadAck.TYPE, Payloads.DownloadAck.CODEC, (player, p) -> PaintingServer.of(player).downloads().acknowledge(player, p.bytes()));
        registrar.toServer(Payloads.GalleryRequest.TYPE, Payloads.GalleryRequest.CODEC, (player, p) -> PaintingServer.of(player).sendPage(player, p));
        registrar.toServer(Payloads.GalleryEdit.TYPE, Payloads.GalleryEdit.CODEC, (player, p) -> PaintingServer.of(player).editGallery(player, p));
        registrar.toServer(Payloads.EditPainting.TYPE, Payloads.EditPainting.CODEC, (player, p) -> PaintingServer.of(player).editPainting(player, p));

        // These have to stay lambdas instead of method references,
        // as a method reference would load client classes on a dedicated server
        registrar.toClient(Payloads.UploadProgress.TYPE, Payloads.UploadProgress.CODEC, p -> ClientNetwork.uploadProgress(p));
        registrar.toClient(Payloads.UploadResult.TYPE, Payloads.UploadResult.CODEC, p -> ClientNetwork.uploadResult(p));
        registrar.toClient(Payloads.ImageChunk.TYPE, Payloads.ImageChunk.CODEC, p -> ClientNetwork.imageChunk(p));
        registrar.toClient(Payloads.ImageGone.TYPE, Payloads.ImageGone.CODEC, p -> ClientNetwork.imageGone(p));
        registrar.toClient(Payloads.GalleryPage.TYPE, Payloads.GalleryPage.CODEC, p -> ClientNetwork.galleryPage(p));
    }
}
