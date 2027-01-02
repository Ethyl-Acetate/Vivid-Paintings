// `ServerPlatform.java`: What the shared code needs from a running Minecraft server
package com.vividpaintings.server;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * All methods of the server side are called on the main thread, unless something else is mentioned
 */
public interface ServerPlatform {
    /**
     * Get the folder for our files, which belongs to the world
     */
    Path directory();

    /**
     * Get the folder with images that the author of a modpack added to the game, it does not have to exist
     */
    Path presets();

    /**
     * Get all paintings in chunks that are loaded, in all dimensions
     */
    default Collection<FoundPainting> paintings() {
        return Collections.emptyList();
    }

    /**
     * Get the IDs of all blocks that a painting can be made of, including the ones of other mods
     */
    List<String> blocks();

    /**
     * Run something on the main thread, can be called from any thread
     */
    void execute(Runnable task);

    /**
     * Get all players that are online
     */
    Collection<? extends User> users();

    /**
     * Has to do what depends on the settings, such as telling players which commands they can use now
     */
    default void settingsChanged() {
    }

    /**
     * Get the current time, only the difference between two calls has a meaning
     */
    default long nanoTime() {
        return System.nanoTime();
    }
}
