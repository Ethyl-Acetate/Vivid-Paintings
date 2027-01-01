// `VividPaintingsNeoForgeClient.java`: Entry point for NeoForge that is only used by clients
package com.vividpaintings.neoforge;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.render.PaintingRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = VividPaintings.MOD_ID, dist = Dist.CLIENT)
public final class VividPaintingsNeoForgeClient {
    /**
     * Constructor
     * <br>Registers everything that only exists on clients, called once by NeoForge
     */
    public VividPaintingsNeoForgeClient(IEventBus modBus) {
        PaintingClient.start(new GameClient(VividPaintingsNeoForgeClient::blockLayer));
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerEntityRenderer(Content.PAINTING_ENTITY, PaintingRenderer::new));
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(GameClient.MUTE_KEY));
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> PaintingClient.disconnected());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> GameClient.tick());
    }

    /**
     * A helper function to choose the layer of a block
     * <br>On NeoForge this is a part of the model, which can also use several layers at once
     */
    private static RenderType blockLayer(BlockState state) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        ChunkRenderTypeSet types = model.getRenderTypes(state, RandomSource.create(0), ModelData.EMPTY);
        // Take the one with the most transparency
        if (types.contains(RenderType.translucent())) return RenderType.translucent();
        return types.contains(RenderType.cutout()) || types.contains(RenderType.cutoutMipped()) ? RenderType.cutout() : RenderType.solid();
    }
}
