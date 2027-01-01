// `GameClient.java`: Connects the shared code with the Minecraft client
package com.vividpaintings.client;

import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.MenuScreen;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.network.Network;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class GameClient implements ClientPlatform {
    private final Minecraft minecraft = Minecraft.getMinecraft();
    private List<Runnable> afterFrame = new ArrayList<>();
    private static long frame;

    /**
     * Has to be called after each frame
     */
    public void frameFinished() {
        frame++;
        // The tasks can add new ones for the next frame
        List<Runnable> tasks = afterFrame;
        afterFrame = new ArrayList<>();
        tasks.forEach(Runnable::run);
    }

    /**
     * Get the number of the current frame
     */
    public static long frame() {
        return frame;
    }

    @Override
    public Path gameDirectory() {
        return minecraft.mcDataDir.toPath();
    }

    @Override
    public String serverAddress() {
        if (minecraft.getIntegratedServer() != null) {
            return "world " + minecraft.getIntegratedServer().getFolderName();
        }
        ServerData server = minecraft.func_147104_D();
        if (server != null) return "server " + server.serverIP.toLowerCase(Locale.ROOT);
        // Some ways to join a server do not remember its address
        return "connection " + minecraft.getNetHandler().getNetworkManager().getSocketAddress();
    }

    @Override
    public UUID playerId() {
        return minecraft.thePlayer.getUniqueID();
    }

    @Override
    public void execute(Runnable task) {
        minecraft.func_152344_a(task);
    }

    @Override
    public void afterFrame(Runnable task) {
        afterFrame.add(task);
    }

    @Override
    public void send(byte[] packet) {
        // Menus are also closed when the connection is already gone
        if (minecraft.getNetHandler() != null) {
            Network.sendToServer(packet);
        }
    }

    @Override
    public AtlasTexture createTexture(int index, int size, boolean smooth) {
        return new PageTexture(size, smooth);
    }

    @Override
    public void open(Menu menu) {
        minecraft.displayGuiScreen(menu == null ? null : new MenuScreen(menu));
    }

    @Override
    public Menu menu() {
        return minecraft.currentScreen instanceof MenuScreen screen ? screen.menu() : null;
    }

    @Override
    public boolean hasBlock(String id) {
        return BlockLook.exists(id);
    }

    @Override
    public Text blockName(String id) {
        return Text.literal(BlockLook.name(id));
    }
}
