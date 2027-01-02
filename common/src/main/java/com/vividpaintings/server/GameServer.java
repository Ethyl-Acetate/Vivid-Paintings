// `GameServer.java`: Connects the shared code with the Minecraft server
package com.vividpaintings.server;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingBlocks;
import com.vividpaintings.entity.PaintingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public record GameServer(MinecraftServer server) implements ServerPlatform {
    @Override
    public Path directory() {
        return server.getWorldPath(LevelResource.ROOT).resolve(VividPaintings.MOD_ID);
    }

    /**
     * It belongs to the game and not to the world, this way authors of modpacks can put images into it
     */
    @Override
    public Path presets() {
        return server.getServerDirectory().resolve(VividPaintings.MOD_ID).resolve("presets");
    }

    @Override
    public List<FoundPainting> paintings() {
        List<FoundPainting> found = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            String world = level.dimension().location().toString();
            for (PaintingEntity painting : level.getEntities(Content.PAINTING_ENTITY, painting -> true)) {
                found.add(new FoundPainting(world, painting.block(), painting.state().data()));
            }
        }
        return found;
    }

    @Override
    public List<String> blocks() {
        return PaintingBlocks.ids();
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
