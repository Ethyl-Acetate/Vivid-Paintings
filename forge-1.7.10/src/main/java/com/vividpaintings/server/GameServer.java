// `GameServer.java`: Connects the shared code with the Minecraft server
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class GameServer implements ServerPlatform {
    private final MinecraftServer server = MinecraftServer.getServer();

    // The server can not run tasks from other threads in this version, so we have our own queue
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();

    @Override
    public Path directory() {
        return server.worldServers[0].getSaveHandler().getWorldDirectory().toPath().resolve(VividPaintings.MOD_ID);
    }

    @Override
    public void execute(Runnable task) {
        tasks.add(task);
    }

    /**
     * Run all tasks that are waiting, has to be called in every tick
     */
    public void runTasks() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
    }

    @Override
    public Collection<GameUser> users() {
        List<GameUser> users = new ArrayList<>();
        for (Object player : server.getConfigurationManager().playerEntityList) {
            users.add(new GameUser((EntityPlayerMP) player));
        }
        return users;
    }
}
