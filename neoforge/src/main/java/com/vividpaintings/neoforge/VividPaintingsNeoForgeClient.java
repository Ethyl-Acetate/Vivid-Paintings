// `VividPaintingsNeoForgeClient.java`: Entry point for NeoForge that is only used by clients
package com.vividpaintings.neoforge;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ConfigScreens;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.gui.ImageTooltip;
import com.vividpaintings.client.render.PaintingGhost;
import com.vividpaintings.client.render.PaintingRenderer;
import com.vividpaintings.client.render.TranslucentPaintings;
import com.vividpaintings.command.GameCommands;
import com.vividpaintings.entity.PaintingImage;
import com.vividpaintings.network.Network;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = VividPaintings.MOD_ID, dist = Dist.CLIENT)
public final class VividPaintingsNeoForgeClient {
    /**
     * Constructor
     * <br>Registers everything that only exists on clients, called once by NeoForge
     */
    public VividPaintingsNeoForgeClient(IEventBus modBus, ModContainer container) {
        PaintingClient.start(new GameClient(VividPaintingsNeoForgeClient::blockLayer));
        modBus.addListener(EntityRenderersEvent.RegisterRenderers.class,
                event -> event.registerEntityRenderer(Content.PAINTING_ENTITY, PaintingRenderer::new));
        modBus.addListener(RegisterClientTooltipComponentFactoriesEvent.class, event -> event.register(PaintingImage.class, ImageTooltip::new));
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(GameClient.MUTE_KEY));
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                PaintingGhost.draw(event.getCamera());
            } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                TranslucentPaintings.draw(event.getCamera());
            }
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> PaintingClient.disconnected());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Pre.class, event -> GameClient.tick());
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event -> event.getDispatcher().register(
                GameCommands.<CommandSourceStack>client(source -> new GameCommands.Output(text -> source.sendSuccess(() -> text, false), source::sendFailure))));

        // The button in the list of mods
        boolean configured = ModList.get().isLoaded(ConfigScreens.CONFIGURED);
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> ConfigScreens.create(parent, configured));
        // `Configured` can not wait until the settings of the server arrive, so ask for them right away
        if (configured) {
            NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> PaintingClient.requestServerConfig());
        }
    }

    static boolean canSend() {
        return Minecraft.getInstance().getConnection().hasChannel(Network.ToServer.TYPE);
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
