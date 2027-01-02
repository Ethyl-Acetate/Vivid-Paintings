// `VividPaintingsFabric.java`: Entry point for Fabric, used by clients and servers
package com.vividpaintings.fabric;

import com.vividpaintings.Content;
import com.vividpaintings.Platform;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.command.GameCommands;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.QuotaLimit;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;

import java.util.OptionalInt;

public final class VividPaintingsFabric implements ModInitializer {
    /**
     * The implementation of `Platform` for Fabric
     */
    private static final class FabricPlatform implements Platform {
        @Override
        public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
            // Not everyone in the list of players is a client with this mod, other mods can add players without one
            if (ServerPlayNetworking.canSend(player, payload.type())) {
                ServerPlayNetworking.send(player, payload);
            }
        }

        @Override
        public void sendToServer(CustomPacketPayload payload) {
            VividPaintingsFabricClient.send(payload);
        }

        @Override
        public boolean canSendToServer() {
            return VividPaintingsFabricClient.canSend();
        }

        @Override
        public boolean allowsInteraction(ServerPlayer player, Entity entity) {
            // Every other result means that a mod stopped the interaction
            return UseEntityCallback.EVENT.invoker().interact(player, player.level(), InteractionHand.MAIN_HAND, entity, null) == InteractionResult.PASS;
        }

        /**
         * Ask the permission mod if there is one
         */
        @Override
        public boolean hasPermission(ServerPlayer player, Permission permission) {
            return FabricPermissions.get(player, VividPaintings.MOD_ID + "." + permission.path()).orElseGet(() -> Platform.hasLevel(player, permission));
        }

        /**
         * Ask the mod for permissions, without one nobody has an own limit
         */
        @Override
        public OptionalInt findLimit(ServerPlayer player, QuotaLimit limit) {
            return FabricPermissions.getNumber(player, VividPaintings.MOD_ID + "." + limit.path());
        }
    }

    @Override
    public void onInitialize() {
        Platform.start(new FabricPlatform(), FabricLoader.getInstance().getConfigDir());

        // Items, entity and recipes
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Content.PAINTING_ID, Content.PAINTING_DATA);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Content.WAND_ID, Content.WAND_DATA);
        Registry.register(BuiltInRegistries.ITEM, Content.PAINTING_ID, Content.paintingItem());
        Registry.register(BuiltInRegistries.ITEM, Content.WAND_ID, Content.wandItem());
        Registry.register(BuiltInRegistries.ENTITY_TYPE, Content.PAINTING_ID, Content.PAINTING_ENTITY);
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Content.COPY_RECIPE_ID, Content.COPY_RECIPE);
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Content.UPGRADE_RECIPE_ID, Content.UPGRADE_RECIPE);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
                .register(entries -> entries.addAfter(Items.PAINTING, Content.paintingItem(), Content.wandItem()));

        // Network, Fabric calls all handlers on the main thread
        PayloadTypeRegistry.playC2S().register(Network.ToServer.TYPE, Network.ToServer.CODEC);
        PayloadTypeRegistry.playS2C().register(Network.ToClient.TYPE, Network.ToClient.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Network.ToServer.TYPE, (packet, context) -> Network.receive(context.player(), packet));

        // Commands
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(GameCommands.server()));

        // Events
        ServerLifecycleEvents.SERVER_STARTED.register(server -> PaintingServer.start(new GameServer(server)));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PaintingServer.stop());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (PaintingServer.get() != null) {
                PaintingServer.get().tick();
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (PaintingServer.get() != null) {
                PaintingServer.get().playerJoined(new GameUser(handler.player));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (PaintingServer.get() != null) {
                PaintingServer.get().playerLeft(handler.player.getUUID());
            }
        });
    }
}
