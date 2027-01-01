// `Network.java`: Connects the packets of the shared code with the network of the game
package com.vividpaintings.network;

import com.vividpaintings.Content;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.server.GameUser;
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
import java.util.function.Function;

/**
 * For Minecraft there are only two kinds of packets, one for each direction. Their content is up to `Protocol`
 */
public final class Network {
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            Content.id("main"), () -> Protocol.CHANNEL, Protocol.CHANNEL::equals, Protocol.CHANNEL::equals);

    /**
     * A packet from a client to the server
     */
    private record ToServer(byte[] data) {
    }

    /**
     * A packet from the server to a client
     */
    private record ToClient(byte[] data) {
    }

    private Network() {
    }

    /**
     * Register both kinds of packets
     */
    public static void register() {
        register(0, ToServer.class, ToServer::data, ToServer::new, NetworkDirection.PLAY_TO_SERVER, (context, packet) -> {
            ServerPlayerEntity player = context.getSender();
            PaintingServer server = PaintingServer.get();
            if (player != null && server != null) {
                server.receive(new GameUser(player), packet.data);
            }
        });
        register(1, ToClient.class, ToClient::data, ToClient::new, NetworkDirection.PLAY_TO_CLIENT, (context, packet) -> PaintingClient.receive(packet.data));
    }

    /**
     * A helper function to register a packet, Forge receives it on a network thread, so the handler is moved to the main thread
     */
    private static <T> void register(int id, Class<T> type, Function<T, byte[]> getter, Function<byte[], T> constructor, NetworkDirection direction,
                                     BiConsumer<NetworkEvent.Context, T> handler) {
        BiConsumer<T, PacketBuffer> writer = (packet, buffer) -> buffer.writeBytes(getter.apply(packet));
        CHANNEL.registerMessage(id, type, writer, buffer -> {
            // Minecraft already limits the size
            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            return constructor.apply(data);
        }, (packet, supplier) -> {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> handler.accept(context, packet));
            context.setPacketHandled(true);
        }, Optional.of(direction));
    }

    public static void sendToPlayer(ServerPlayerEntity player, byte[] data) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ToClient(data));
    }

    public static void sendToServer(byte[] data) {
        CHANNEL.sendToServer(new ToServer(data));
    }
}
