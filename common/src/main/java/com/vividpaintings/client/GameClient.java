// `GameClient.java`: Connects the shared code with the Minecraft client
package com.vividpaintings.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.Platform;
import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.MenuScreen;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.network.Network;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

public final class GameClient implements ClientPlatform {
    private final Minecraft minecraft = Minecraft.getInstance();

    @Override
    public Path gameDirectory() {
        return minecraft.gameDirectory.toPath();
    }

    @Override
    public String serverAddress() {
        if (minecraft.getSingleplayerServer() != null) {
            return "world " + minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        }
        ServerData server = minecraft.getCurrentServer();
        if (server != null) return "server " + server.ip.toLowerCase(Locale.ROOT);
        // Some ways to join a server do not remember its address
        return "connection " + minecraft.getConnection().getConnection().getRemoteAddress();
    }

    @Override
    public UUID playerId() {
        return minecraft.player.getUUID();
    }

    @Override
    public void execute(Runnable task) {
        minecraft.execute(task);
    }

    /**
     * Minecraft runs recorded render calls when a frame is finished, this way we need no event of the mod loader
     */
    @Override
    public void afterFrame(Runnable task) {
        RenderSystem.recordRenderCall(task::run);
    }

    @Override
    public void send(byte[] packet) {
        // Menus are also closed when the connection is already gone
        if (minecraft.getConnection() != null) {
            Platform.get().sendToServer(new Network.ToServer(packet));
        }
    }

    @Override
    public AtlasTexture createTexture(int index, int size, boolean smooth) {
        return new PageTexture(index, size, smooth);
    }

    @Override
    public void open(Menu menu) {
        minecraft.setScreen(menu == null ? null : new MenuScreen(menu));
    }

    @Override
    public Menu menu() {
        return minecraft.screen instanceof MenuScreen screen ? screen.menu() : null;
    }

    @Override
    public boolean hasBlock(String id) {
        return BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id));
    }

    @Override
    public Text blockName(String id) {
        return Text.vanilla(block(id).getDescriptionId());
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    /**
     * Get the texture of a block
     */
    public static TextureAtlasSprite sprite(String id) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(block(id).defaultBlockState());
    }
}
