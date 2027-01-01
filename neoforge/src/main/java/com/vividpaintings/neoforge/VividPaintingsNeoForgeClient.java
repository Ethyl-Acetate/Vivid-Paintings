// `VividPaintingsNeoForgeClient.java`: Entry point for NeoForge that is only used by clients
package com.vividpaintings.neoforge;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.render.PaintingRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = VividPaintings.MOD_ID, dist = Dist.CLIENT)
public final class VividPaintingsNeoForgeClient {
    /**
     * Constructor
     * <br>Registers everything that only exists on clients, called once by NeoForge
     */
    public VividPaintingsNeoForgeClient(IEventBus modBus) {
        PaintingClient.start(new GameClient());
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerEntityRenderer(Content.PAINTING_ENTITY, PaintingRenderer::new));
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> PaintingClient.disconnected());
    }
}
