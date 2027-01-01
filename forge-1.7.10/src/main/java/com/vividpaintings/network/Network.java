// `Network.java`: Connects the packets of the shared code with the network of the game
package com.vividpaintings.network;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLEventChannel;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;

/**
 * Forge calls both handlers on the main thread in this version
 */
public final class Network {
    // Must not be longer than 20 characters
    private static final String NAME = VividPaintings.MOD_ID + "|" + Protocol.CHANNEL;

    private static FMLEventChannel channel;

    private Network() {
    }

    public static void register() {
        channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(NAME);
        channel.register(new Network());
    }

    @SubscribeEvent
    public void receive(FMLNetworkEvent.ServerCustomPacketEvent event) {
        EntityPlayerMP player = ((NetHandlerPlayServer) event.handler).playerEntity;
        if (PaintingServer.get() != null) {
            PaintingServer.get().receive(new GameUser(player), read(event.packet));
        }
    }

    @SubscribeEvent
    public void receive(FMLNetworkEvent.ClientCustomPacketEvent event) {
        PaintingClient.receive(read(event.packet));
    }

    private static byte[] read(FMLProxyPacket packet) {
        ByteBuf buffer = packet.payload();
        byte[] data = new byte[buffer.readableBytes()];
        buffer.readBytes(data);
        return data;
    }

    public static void sendToPlayer(EntityPlayerMP player, byte[] data) {
        channel.sendTo(new FMLProxyPacket(Unpooled.wrappedBuffer(data), NAME), player);
    }

    public static void sendToServer(byte[] data) {
        channel.sendToServer(new FMLProxyPacket(Unpooled.wrappedBuffer(data), NAME));
    }
}
