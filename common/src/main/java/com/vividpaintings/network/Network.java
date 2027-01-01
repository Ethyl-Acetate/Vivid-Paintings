// `Network.java`: Connects the packets of the shared code with the network of the game
package com.vividpaintings.network;

import com.vividpaintings.Content;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Function;

/**
 * For Minecraft there are only two kinds of packets, one for each direction. Their content is up to `Protocol`
 */
public final class Network {
    private Network() {
    }

    /**
     * A packet from a client to the server
     */
    public record ToServer(byte[] data) implements CustomPacketPayload {
        // The version is part of the name, so different versions of this mod never misunderstand each other
        public static final Type<ToServer> TYPE = new Type<>(Content.id(Protocol.CHANNEL + "/to_server"));

        public static final StreamCodec<FriendlyByteBuf, ToServer> CODEC = codec(ToServer::data, ToServer::new);

        @Override
        public Type<ToServer> type() {
            return TYPE;
        }
    }

    /**
     * A packet from the server to a client
     */
    public record ToClient(byte[] data) implements CustomPacketPayload {
        public static final Type<ToClient> TYPE = new Type<>(Content.id(Protocol.CHANNEL + "/to_client"));

        public static final StreamCodec<FriendlyByteBuf, ToClient> CODEC = codec(ToClient::data, ToClient::new);

        @Override
        public Type<ToClient> type() {
            return TYPE;
        }
    }

    /**
     * A helper function to describe a packet that only consists of our bytes, Minecraft already limits its size
     */
    private static <T> StreamCodec<FriendlyByteBuf, T> codec(Function<T, byte[]> getter, Function<byte[], T> constructor) {
        return StreamCodec.of((buffer, packet) -> buffer.writeBytes(getter.apply(packet)), buffer -> {
            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            return constructor.apply(data);
        });
    }

    /**
     * Handle a packet on the server, has to be called on the main thread
     */
    public static void receive(ServerPlayer player, ToServer packet) {
        PaintingServer server = PaintingServer.get();
        if (server != null) {
            server.receive(new GameUser(player), packet.data);
        }
    }

    /**
     * Handle a packet on the client, has to be called on the main thread
     */
    public static void receive(ToClient packet) {
        PaintingClient.receive(packet.data);
    }
}
