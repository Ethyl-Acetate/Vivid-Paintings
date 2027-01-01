// `Permission.java`: Everything that a server can allow or forbid its players
package com.vividpaintings.server;

import com.vividpaintings.Config;

/**
 * Mods like LuckPerms decide about these by their names. Without such a mod the permission level of Minecraft counts
 */
public enum Permission {
    UPLOAD("upload"),
    EDIT_OWN("edit.own"), // Change paintings that the player hung up
    EDIT_OTHERS("edit.others"), // Change paintings of other players
    DELETE_OTHERS("delete.others"), // Delete images of other players, everyone can delete their own ones
    MODERATE("moderate"); // See hidden images of other players, hide or show them, and change their names and other information

    private final String path;

    Permission(String path) {
        this.path = path;
    }

    /**
     * Get the name without the ID of this mod, which always comes first
     */
    public String path() {
        return path;
    }

    /**
     * Get the permission level that is needed if no other mod decides about it, from 0 for everyone to 4
     */
    public int level() {
        Config.Server config = Config.server();
        return switch (this) {
            case UPLOAD -> config.uploadPermissionLevel;
            case EDIT_OWN -> config.editOwnPermissionLevel;
            case EDIT_OTHERS -> config.editOthersPermissionLevel;
            case DELETE_OTHERS -> config.deleteOthersPermissionLevel;
            case MODERATE -> config.moderatorPermissionLevel;
        };
    }
}
