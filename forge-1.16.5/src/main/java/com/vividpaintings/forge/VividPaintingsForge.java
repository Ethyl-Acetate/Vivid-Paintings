// `VividPaintingsForge.java`: Entry point for Forge, used by clients and servers
package com.vividpaintings.forge;

import com.vividpaintings.Content;
import com.vividpaintings.GameLog;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.server.FMLServerStartedEvent;
import net.minecraftforge.fml.event.server.FMLServerStoppedEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod(VividPaintings.MOD_ID)
public final class VividPaintingsForge {
    /**
     * Constructor
     * <br>Registers everything, called once by Forge
     */
    public VividPaintingsForge() {
        VividPaintings.start(new GameLog(), FMLPaths.CONFIGDIR.get());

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
            event.getRegistry().register(Content.paintingItem().setRegistryName(Content.PAINTING_ID));
        }

        @SubscribeEvent
        public static void registerEntities(RegistryEvent.Register<EntityType<?>> event) {
            event.getRegistry().register(Content.PAINTING_ENTITY.setRegistryName(Content.PAINTING_ID));
        }
    }

    /**
     * Everything that happens while a server is running
     */
    public static final class Events {
        @SubscribeEvent
        public static void tick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.END && PaintingServer.get() != null) {
                PaintingServer.get().tick();
            }
        }

        @SubscribeEvent
        public static void playerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
            if (PaintingServer.get() != null) {
                PaintingServer.get().playerLeft(event.getPlayer().getUUID());
            }
        }

        @SubscribeEvent
        public static void started(FMLServerStartedEvent event) {
            PaintingServer.start(new GameServer(event.getServer()));
        }

        @SubscribeEvent
        public static void stopped(FMLServerStoppedEvent event) {
            PaintingServer.stop();
        }
    }
}
