// `VividPaintingsForgeClient.java`: Entry point for Forge that is only used by clients
package com.vividpaintings.forge;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.client.render.PaintingRenderer;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

public final class VividPaintingsForgeClient {
    private VividPaintingsForgeClient() {
    }

    /**
     * Register everything that only exists on clients
     */
    public static void register() {
        FMLJavaModLoadingContext.get().getModEventBus().register(Setup.class);
        MinecraftForge.EVENT_BUS.register(Events.class);
    }

    /**
     * Events while the game starts
     */
    public static final class Setup {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            RenderingRegistry.registerEntityRenderingHandler(VividPaintings.PAINTING_ENTITY, PaintingRenderer::new);
        }
    }

    /**
     * Events while the game is running
     */
    public static final class Events {
        @SubscribeEvent
        public static void disconnected(ClientPlayerNetworkEvent.LoggedOutEvent event) {
            ClientNetwork.disconnected();
        }
    }
}
