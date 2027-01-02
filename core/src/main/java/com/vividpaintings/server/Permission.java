// `Permission.java`: Everything that a server can allow or forbid its players
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;

/**
 * Mods like LuckPerms decide about these by their names. Without such a mod the permission level of Minecraft counts
 */
public enum Permission {
    UPLOAD("upload", "uploadPermissionLevel"),
    EDIT_OWN("edit.own", "editOwnPermissionLevel"), // Change paintings that the player hung up
    EDIT_OTHERS("edit.others", "editOthersPermissionLevel"), // Change paintings of other players
    DELETE_OTHERS("delete.others", "deleteOthersPermissionLevel"), // Delete and ban images of other players, everyone can delete their own ones
    MODERATE("moderate", "moderatorPermissionLevel"), // See hidden images of other players, change their information, and take care of reviews and reports
    CONFIGURE("configure", "configurePermissionLevel"); // Change the settings of the server

    private final String path;
    private final ConfigOption option;

    /**
     * Constructor
     * @param option The name of the setting with the permission level
     */
    Permission(String path, String option) {
        this.path = path;
        this.option = ConfigOption.find(ConfigOption.SERVER, option);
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
        return (Integer) option.get(Config.current());
    }

    /**
     * Get the setting with the permission level
     */
    public ConfigOption option() {
        return option;
    }
}
