// `VividPaintingsFabric.java`: Entry point for Fabric, used by clients and servers
package com.vividpaintings.fabric;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.PaintingServer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class VividPaintingsFabric implements ModInitializer {
    /**
     * The implementation of `Platform` for Fabric
     */
    private static final class FabricPlatform implements Platform {
        @Override
        public Path configDirectory() {
            return FabricLoader.getInstance().getConfigDir();
        }

        @Override
        public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
            ServerPlayNetworking.send(player, payload);
        }

        @Override
        public void sendToServer(CustomPacketPayload payload) {
            VividPaintingsFabricClient.send(payload);
        }
    }

    @Override
    public void onInitialize() {
        Platform.set(new FabricPlatform());
        Config.load();

        // Item and entity
        Registry.register(BuiltInRegistries.ITEM, VividPaintings.PAINTING_ID, VividPaintings.paintingItem());
        Registry.register(BuiltInRegistries.ENTITY_TYPE, VividPaintings.PAINTING_ID, VividPaintings.PAINTING_ENTITY);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
                .register(entries -> entries.addAfter(Items.PAINTING, VividPaintings.paintingItem()));

        // Network
        Network.register(new Registrar());

        // Events
        ServerTickEvents.END_SERVER_TICK.register(PaintingServer::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PaintingServer.playerLeft(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(PaintingServer::stopped);
    }

    /**
     * Registers packets, Fabric calls all handlers on the main thread
     */
    private static final class Registrar implements Network.Registrar {
        @Override
        public <T extends CustomPacketPayload> void toServer(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                             BiConsumer<ServerPlayer, T> handler) {
            PayloadTypeRegistry.playC2S().register(type, codec);
            ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) -> handler.accept(context.player(), payload));
        }

        @Override
        public <T extends CustomPacketPayload> void toClient(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                             Consumer<T> handler) {
            PayloadTypeRegistry.playS2C().register(type, codec);
            // The classes for receiving do not exist on a dedicated server
            if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
                VividPaintingsFabricClient.receive(type, handler);
            }
        }
    }
}
