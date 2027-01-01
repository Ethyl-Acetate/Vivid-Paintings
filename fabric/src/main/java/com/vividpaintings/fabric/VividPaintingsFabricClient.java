// `VividPaintingsFabricClient.java`: Entry point for Fabric that is only used by clients
package com.vividpaintings.fabric;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.client.render.PaintingRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.function.Consumer;

public final class VividPaintingsFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(VividPaintings.PAINTING_ENTITY, PaintingRenderer::new);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientNetwork.disconnected());
    }

    static void send(CustomPacketPayload payload) {
        ClientPlayNetworking.send(payload);
    }

    static <T extends CustomPacketPayload> void receive(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
        ClientPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(payload));
    }
}
