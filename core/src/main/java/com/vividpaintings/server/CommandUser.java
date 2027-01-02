// `CommandUser.java`: The one who uses a command on the server, a player or the console
package com.vividpaintings.server;

import com.vividpaintings.command.CommandOutput;

import java.util.UUID;

public interface CommandUser extends CommandOutput {
    String name();

    /**
     * Get the UUID of the player, `PaintingData.NOBODY` for the console and everything else
     */
    UUID id();

    boolean hasPermission(Permission permission);

    /**
     * Get the player
     * @return the player, null for the console and everything else
     */
    User player();
}
