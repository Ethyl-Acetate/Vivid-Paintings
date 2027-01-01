// `ClientProxy.java`: Everything that only exists on clients
package com.vividpaintings.forge;

import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.render.PaintingRenderer;
import com.vividpaintings.entity.PaintingEntity;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;

public final class ClientProxy extends Proxy {
    private final GameClient client = new GameClient();

    @Override
    public void registerClient() {
        PaintingClient.start(client);
        RenderingRegistry.registerEntityRenderingHandler(PaintingEntity.class, new PaintingRenderer());
        FMLCommonHandler.instance().bus().register(this);
    }

    @SubscribeEvent
    public void frame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            client.frameFinished();
        }
    }

    @SubscribeEvent
    public void disconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        PaintingClient.disconnected();
    }
}
