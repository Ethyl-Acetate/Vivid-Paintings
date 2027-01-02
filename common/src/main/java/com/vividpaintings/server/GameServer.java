// `GameServer.java`: Connects the shared code with the Minecraft server
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.List;

public record GameServer(MinecraftServer server) implements ServerPlatform {
    @Override
    public Path directory() {
        return server.getWorldPath(LevelResource.ROOT).resolve(VividPaintings.MOD_ID);
    }

    @Override
    public void execute(Runnable task) {
        server.execute(task);
    }

    /**
     * Players only see the commands they are allowed to use, this depends on the permission levels
     */
    @Override
    public void settingsChanged() {
        server.getPlayerList().getPlayers().forEach(server.getCommands()::sendCommands);
    }

    @Override
    public List<GameUser> users() {
        return server.getPlayerList().getPlayers().stream().map(GameUser::new).toList();
    }
}
