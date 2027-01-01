// `VividPaintings.java`: The name of this mod and its log, shared by all Minecraft versions
package com.vividpaintings;

import java.nio.file.Path;

public final class VividPaintings {
    // The ID of this mod
    public static final String MOD_ID = "vividpaintings";

    public static final String MOD_NAME = "Vivid Paintings";

    // Prints to the console until the game sets its own log, this is only the case in unit tests
    public static Log LOGGER = new ConsoleLog();

    private VividPaintings() {
    }

    /**
     * Prepare the shared code, has to be called first when the game starts
     * @param log             Where messages are written to
     * @param configDirectory The folder for configuration files
     */
    public static void start(Log log, Path configDirectory) {
        LOGGER = log;
        Config.load(configDirectory.resolve(MOD_ID + ".json"));
    }
}
