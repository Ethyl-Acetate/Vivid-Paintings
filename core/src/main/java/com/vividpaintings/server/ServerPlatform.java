// `ServerPlatform.java`: What the shared code needs from a running Minecraft server
package com.vividpaintings.server;

import java.nio.file.Path;
import java.util.Collection;

/**
 * All methods of the server side are called on the main thread, unless something else is mentioned
 */
public interface ServerPlatform {
    /**
     * Get the folder for our files, which belongs to the world
     */
    Path directory();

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
