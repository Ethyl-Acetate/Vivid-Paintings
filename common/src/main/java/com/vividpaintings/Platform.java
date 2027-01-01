// `Platform.java`: The few things that work differently on each mod loader
package com.vividpaintings;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;

public interface Platform {
    /**
     * Get the folder for configuration files
     */
    Path configDirectory();

    /**
     * Send a packet to a player, called on the server
     */
    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    /**
     * Send a packet to the server, called on the client
     */
    void sendToServer(CustomPacketPayload payload);

    static Platform get() {
        return Holder.instance;
    }

    /**
     * Set the implementation, has to be called first by each mod loader
     */
    static void set(Platform platform) {
        Holder.instance = platform;
    }

    /**
     * Interfaces can not have mutable fields, so the instance is stored here
     */
    final class Holder {
        private static Platform instance;

        private Holder() {
        }
    }
}
