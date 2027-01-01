// `Platform.java`: The few things that work differently on each mod loader and Minecraft version
package com.vividpaintings;

import com.vividpaintings.network.Network;
import com.vividpaintings.network.Payload;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Path;

/**
 * There is only one mod loader for this Minecraft version, so this needs no interface.
 * <br>The methods have to stay the same as in the other versions, as `core` uses them
 */
public final class Platform {
    private static final Platform INSTANCE = new Platform();

    private Platform() {
    }

    public static Platform get() {
        return INSTANCE;
    }

    /**
     * Get the folder for configuration files
     */
    public Path configDirectory() {
        return FMLPaths.CONFIGDIR.get();
    }

    /**
     * Send a packet to a player, called on the server
     */
    public void sendToPlayer(ServerPlayerEntity player, Payload payload) {
        Network.sendToPlayer(player, payload);
    }

    /**
     * Send a packet to the server, called on the client
     */
    public void sendToServer(Payload payload) {
        Network.sendToServer(payload);
    }
}
