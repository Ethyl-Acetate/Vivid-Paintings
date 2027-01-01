// `VividPaintingsForge.java`: Entry point for Forge, used by clients and servers
package com.vividpaintings.forge;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.server.FMLServerStoppedEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.server.ServerLifecycleHooks;

@Mod(VividPaintings.MOD_ID)
public final class VividPaintingsForge {
    /**
     * Constructor
     * <br>Registers everything, called once by Forge
     */
    public VividPaintingsForge() {
        Config.load();

        // Forge finds the kind of event by the parameter of each method, this does not work with lambdas for registries
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.register(Registration.class);
        Network.register();
        MinecraftForge.EVENT_BUS.register(Events.class);

        // These classes do not exist on a dedicated server
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> VividPaintingsForgeClient::register);
    }

    /**
     * Registers the item and the entity
     */
    public static final class Registration {
        @SubscribeEvent
        public static void registerItems(RegistryEvent.Register<Item> event) {
            event.getRegistry().register(VividPaintings.paintingItem().setRegistryName(VividPaintings.PAINTING_ID));
        }

        @SubscribeEvent
        public static void registerEntities(RegistryEvent.Register<EntityType<?>> event) {
            event.getRegistry().register(VividPaintings.PAINTING_ENTITY.setRegistryName(VividPaintings.PAINTING_ID));
        }
    }

    /**
     * Everything that happens while a server is running
     */
    public static final class Events {
        @SubscribeEvent
        public static void tick(TickEvent.ServerTickEvent event) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (event.phase == TickEvent.Phase.END && server != null) {
                PaintingServer.tick(server);
            }
        }

        @SubscribeEvent
        public static void playerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
            if (event.getPlayer() instanceof ServerPlayerEntity player) {
                PaintingServer.playerLeft(player);
            }
        }

        @SubscribeEvent
        public static void stopped(FMLServerStoppedEvent event) {
            PaintingServer.stopped(event.getServer());
        }
    }
}
