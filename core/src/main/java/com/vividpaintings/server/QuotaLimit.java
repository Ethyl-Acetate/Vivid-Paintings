// `QuotaLimit.java`: The limits for the uploads of a single player, which can be different for each group of players
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.painting.Quota;

import java.util.OptionalInt;

/**
 * Mods like LuckPerms can attach a number with one of these names to a player or to a group (metadata).
 * Without such a number the setting of the server counts
 */
public enum QuotaLimit {
    IMAGES("max-images", "maxImagesPerPlayer"),
    MEGABYTES("max-megabytes", "maxMegabytesPerPlayer");

    private final String path;
    private final ConfigOption option;

    /**
     * Constructor
     * @param option The name of the setting for everyone else
     */
    QuotaLimit(String path, String option) {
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
     * Get the limit for everyone who has no own one
     */
    public int fallback() {
        return (Integer) option.get(Config.current());
    }

    /**
     * Get the limit for a player
     */
    int of(User user) {
        OptionalInt own = user.findLimit(this);
        // A negative number makes no sense, so it is the same as no number
        return own.isPresent() && own.getAsInt() >= 0 ? own.getAsInt() : fallback();
    }

    /**
     * Read a limit that was set as a text
     * @return the limit, empty if it is not a valid number
     */
    public static OptionalInt parse(String text) {
        try {
            return OptionalInt.of(Integer.parseInt(text.trim()));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    /**
     * Get everything that counts for the uploads of a player
     */
    static Quota quotaOf(Gallery gallery, User user) {
        return new Quota(gallery.countOf(user.id()), gallery.sizeOf(user.id()), IMAGES.of(user), MEGABYTES.of(user));
    }
}
