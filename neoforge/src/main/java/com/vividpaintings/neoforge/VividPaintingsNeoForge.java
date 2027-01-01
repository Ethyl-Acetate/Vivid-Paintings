// `VividPaintingsNeoForge.java`: Entry point for NeoForge, used by clients and servers
package com.vividpaintings.neoforge;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@Mod(VividPaintings.MOD_ID)
public final class VividPaintingsNeoForge {
    // Has to be changed together with the packets, so different versions do not connect
    private static final String PROTOCOL = "1";

    /**
     * The implementation of `Platform` for NeoForge
     */
    private static final class NeoForgePlatform implements Platform {
        @Override
        public Path configDirectory() {
            return FMLPaths.CONFIGDIR.get();
        }

        @Override
        public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayer(player, payload);
        }

        @Override
        public void sendToServer(CustomPacketPayload payload) {
            PacketDistributor.sendToServer(payload);
        }
    }

    /**
     * Constructor
     * <br>Registers everything, called once by NeoForge
     */
    public VividPaintingsNeoForge(IEventBus modBus) {
        Platform.set(new NeoForgePlatform());
        Config.load();

        // Item, entity and network
        modBus.addListener(RegisterEvent.class, event -> {
            event.register(Registries.ITEM, VividPaintings.PAINTING_ID, VividPaintings::paintingItem);
            event.register(Registries.ENTITY_TYPE, VividPaintings.PAINTING_ID, () -> VividPaintings.PAINTING_ENTITY);
        });
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.insertAfter(new ItemStack(Items.PAINTING), new ItemStack(VividPaintings.paintingItem()), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
        });
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> Network.register(new Registrar(event.registrar(PROTOCOL))));

        // Events
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> PaintingServer.tick(event.getServer()));
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                PaintingServer.playerLeft(player);
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> PaintingServer.stopped(event.getServer()));
    }

    /**
     * Registers packets, NeoForge calls all handlers on the main thread
     */
    private record Registrar(PayloadRegistrar registrar) implements Network.Registrar {
        @Override
        public <T extends CustomPacketPayload> void toServer(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                             BiConsumer<ServerPlayer, T> handler) {
            registrar.playToServer(type, codec, (payload, context) -> handler.accept((ServerPlayer) context.player(), payload));
        }

        @Override
        public <T extends CustomPacketPayload> void toClient(CustomPacketPayload.Type<T> type, StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                                             Consumer<T> handler) {
            registrar.playToClient(type, codec, (payload, context) -> handler.accept(payload));
        }
    }
}
