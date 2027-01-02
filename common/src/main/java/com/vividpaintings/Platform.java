// `Platform.java`: The few things that work differently on each mod loader
package com.vividpaintings;

import com.vividpaintings.entity.BigPaintings;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.QuotaLimit;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.OptionalInt;

public interface Platform {
    /**
     * Send a packet to a player, called on the server
     * <br>Does nothing if the client of the player does not know our packets
     */
    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    /**
     * Send a packet to the server, called on the client
     */
    void sendToServer(CustomPacketPayload payload);

    /**
     * Check whether the server has the same version of this mod, called on the client while the player is in a world
     */
    boolean canSendToServer();

    /**
     * Ask all other mods whether a player may interact with an entity, by firing the event of the mod loader for it
     */
    boolean allowsInteraction(ServerPlayer player, Entity entity);

    /**
     * Ask the mod that manages permissions, or check the permission level if there is none
     */
    boolean hasPermission(ServerPlayer player, Permission permission);

    /**
     * Ask the mod that manages permissions for a number that is attached to a player or to the group of the player
     * @return the limit, empty if there is none or if there is no such mod
     */
    OptionalInt findLimit(ServerPlayer player, QuotaLimit limit);

    /**
     * Check the permission level of a player, used if no other mod decides about a permission
     * <br>The host of a world has no level if cheats are disabled, but all files of the world belong to them anyway
     */
    static boolean hasLevel(ServerPlayer player, Permission permission) {
        return player.server.isSingleplayerOwner(player.getGameProfile()) ||
               player.server.getProfilePermissions(player.getGameProfile()) >= permission.level();
    }

    static Platform get() {
        return Holder.instance;
    }

    /**
     * Prepare everything, has to be called first by each mod loader
     * @param configDirectory The folder for configuration files
     */
    static void start(Platform platform, Path configDirectory) {
        Holder.instance = platform;
        BigPaintings.check();
        VividPaintings.start(new GameLog(LoggerFactory.getLogger(VividPaintings.MOD_ID)), configDirectory);
    }

    /**
     * Interfaces can not have mutable fields, so the instance is stored here
     */
    final class Holder {
        private static Platform instance;

        private Holder() {
        }
    }

    /**
     * Writes our messages to the log of the game
     */
    record GameLog(Logger logger) implements Log {
        @Override
        public void info(String message, Object... arguments) {
            logger.info(message, arguments);
        }

        @Override
        public void warn(String message, Object... arguments) {
            logger.warn(message, arguments);
        }

        @Override
        public void error(String message, Object... arguments) {
            logger.error(message, arguments);
        }
    }
}
