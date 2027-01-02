// `VividPaintingsFabricClient.java`: Entry point for Fabric that is only used by clients
package com.vividpaintings.fabric;

import com.vividpaintings.Content;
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
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public final class VividPaintingsFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        PaintingClient.start(new GameClient(ItemBlockRenderTypes::getChunkRenderType));
        EntityRendererRegistry.register(Content.PAINTING_ENTITY, PaintingRenderer::new);
        TooltipComponentCallback.EVENT.register(data -> data instanceof PaintingImage image ? new ImageTooltip(image) : null);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> PaintingGhost.draw(context.camera()));
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context -> TranslucentPaintings.draw(context.camera()));
        ClientPlayNetworking.registerGlobalReceiver(Network.ToClient.TYPE, (packet, context) -> Network.receive(packet));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PaintingClient.disconnected());
        KeyBindingHelper.registerKeyBinding(GameClient.MUTE_KEY);
        ClientTickEvents.START_CLIENT_TICK.register(client -> GameClient.tick());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                GameCommands.client(source -> new GameCommands.Output(source::sendFeedback, source::sendError))));

        // `Configured` can not wait until the settings of the server arrive, so ask for them right away
        if (FabricLoader.getInstance().isModLoaded(ConfigScreens.CONFIGURED)) {
            ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> PaintingClient.requestServerConfig());
        }
    }

    static void send(CustomPacketPayload payload) {
        ClientPlayNetworking.send(payload);
    }

    static boolean canSend() {
        return ClientPlayNetworking.canSend(Network.ToServer.TYPE);
    }
}
