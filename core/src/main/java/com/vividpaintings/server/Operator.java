// `Operator.java`: The one who does something that has to be written to the log
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.painting.GalleryEntry;

import java.util.UUID;

/**
 * Describes a player, or the console of the server
 * @param id `PaintingData.NOBODY` for the console
 */
record Operator(String name, UUID id) {
    /**
     * Constructor
     * <br>Names of players can contain anything, but the log must stay readable
     */
    Operator {
        name = Names.clean(name, Names.MAX_PLAYER);
    }

    static Operator of(User user) {
        return new Operator(user.name(), user.id());
    }

    /**
     * Write to the log what happened to a picture. Names can change and can be faked, so the UUIDs and the hash are always included
     * @param action What was done, such as `deleted`
     */
    void log(String action, GalleryEntry entry) {
        VividPaintings.LOGGER.info("{} ({}) {} picture '{}' of {} ({}), image {}", name, id, action, entry.name(),
                entry.ownerName(), entry.owner(), entry.artwork().hash());
    }
}
