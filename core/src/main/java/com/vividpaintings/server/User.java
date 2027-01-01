// `User.java`: A player as the server sees them
package com.vividpaintings.server;

import java.util.UUID;

public interface User {
    UUID id();

    String name();

    /**
     * Check whether the player has a permission level of Minecraft, from 0 for everyone to 4 for server operators
     */
    boolean hasPermissionLevel(int level);

    /**
     * Check whether the player is the host of a singleplayer world, then there is no network in between
     */
    boolean isLocal();

    void send(byte[] packet);

    /**
     * Show a short message above the hotbar
     * @param error The name of an error, its text is `vividpaintings.error.` followed by this name
     */
    void showError(String error);

    /**
     * Check whether a painting that uses a file is close enough to be visible
     * @param file The hash of the original or of the preview
     */
    boolean sees(String file);

    /**
     * Search for a painting in the world the player is in
     * @param entity The ID of the entity
     * @return       the painting, null if it does not exist
     */
    WorldPainting findPainting(int entity);
}
