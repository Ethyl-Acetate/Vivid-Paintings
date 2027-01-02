// `Config.java`: The settings, stored as a JSON file in the config folder
package com.vividpaintings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.vividpaintings.data.Json;
import com.vividpaintings.image.ImageLimits;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Config instance = new Config();
    private static Path file; // Null in unit tests
    private static boolean damaged; // Whether the file could not be read, then it is kept for the player

    // Called after every change, the client has to adapt to some of them
    private static Runnable listener = () -> {
    };

    public Server server = new Server();
    public Client client = new Client();

    /**
     * Settings that are used by the server, or by the host of a singleplayer world
     */
    public static final class Server {
        public boolean reviewUploads = false; // Whether a moderator has to approve new images before others can see them
        // How many of the 64 bits of a `PerceptualHash` can be different until a new image does not look like a banned one anymore.
        // Images that do have to be approved first, 0 allows all of them
        public int bannedImageTolerance = 8;
        public int maxImageSide = 8192; // In pixels
        public int maxMegapixels = 50; // Width times height, in millions
        public int maxFileMegabytes = 64;
        public int maxImagesPerPlayer = 1000;
        public int maxMegabytesPerPlayer = 1024; // All images of a player together
        public int maxMegabytesTotal = 10240; // All images on this server together
        public int uploadPermissionLevel = 0; // 0 allows everyone
        public int editOwnPermissionLevel = 0;
        public int editOthersPermissionLevel = 2;
        public int deleteOthersPermissionLevel = 2;
        public int moderatorPermissionLevel = 2;
        public int configurePermissionLevel = 2; // For changing these settings in the game
        public double megabytesPerSecondPerPlayer = 4;
        public double megabytesPerSecondTotal = 20;
        public int maxAvoidBlocks = 2; // How far a painting is moved to find enough space for a new size
        public int minSlideTicks = 5; // The shortest time between two images of a slideshow, in game ticks

        /**
         * Get the limits for a single image
         */
        public ImageLimits limits() {
            return new ImageLimits(maxImageSide, maxMegapixels * 1_000_000, maxFileMegabytes * 1024 * 1024);
        }
    }

    /**
     * Settings that only affect the own computer
     */
    public static final class Client {
        public int videoMemoryMegabytes = 512;
        public int diskCacheMegabytes = 4096;
        public int tileUploadsPerFrame = 4;
        public boolean smoothCloseUp = false; // Whether pixels are blended when standing very close
    }

    public static Server server() {
        return instance.server;
    }

    public static Client client() {
        return instance.client;
    }

    /**
     * Get all settings, only needed together with a `ConfigOption`
     */
    public static Config current() {
        return instance;
    }

    /**
     * Set what has to happen after every change
     */
    public static void onChange(Runnable task) {
        listener = task;
    }

    /**
     * Change settings and save them
     * <br>In singleplayer worlds the client and the server could do this at the same time
     */
    public static synchronized void change(Map<ConfigOption, Object> values) {
        values.forEach((option, value) -> option.set(instance, value));
        save();
        listener.run();
    }

    /**
     * Get the path of another file with settings
     * @param name Added to the name of this mod
     * @return     the path, null if nothing can be saved because the game is not running
     */
    public static Path file(String name) {
        return file == null ? null : file.resolveSibling(VividPaintings.MOD_ID + "_" + name + ".json");
    }

    /**
     * Load the settings, missing ones are added to the file
     */
    static void load(Path path) {
        file = path;
        try {
            if (Files.exists(path)) {
                Config loaded = GSON.fromJson(Files.readString(path), Config.class);
                if (loaded != null) {
                    instance = loaded;
                }
            }
            instance.repair();
            save();
        } catch (JsonParseException e) {
            // Do not overwrite the file, so the player can fix the typo
            VividPaintings.LOGGER.error("The config file {} is damaged, using default settings", path, e);
            instance = new Config();
            damaged = true;
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not access the config file {}", path, e);
        }
    }

    /**
     * A helper function to write the file, this is so small that it does not have to happen in the background
     */
    private static void save() {
        if (file == null) return;

        try {
            // Someone changed a setting in the game, so it has to be saved. But they can still repair the old file
            if (damaged) {
                Files.move(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
                damaged = false;
            }
            Json.replace(file, GSON.toJson(instance));
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not save the config file {}", file, e);
        }
    }

    /**
     * A helper function to replace missing or impossible values
     */
    private void repair() {
        if (server == null) {
            server = new Server();
        }
        if (client == null) {
            client = new Client();
        }
        for (List<ConfigOption> options : List.of(ConfigOption.SERVER, ConfigOption.CLIENT)) {
            options.forEach(option -> option.set(this, option.get(this)));
        }
    }
}
