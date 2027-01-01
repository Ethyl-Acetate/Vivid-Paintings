// `Config.java`: The settings, stored as a JSON file in the config folder
package com.vividpaintings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.vividpaintings.image.ImageLimits;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // More would take too long, as all positions around the painting are checked
    private static final int MAX_AVOID_BLOCKS = 8;

    private static Config instance = new Config();
    private static Path directory; // Null in unit tests

    public Server server = new Server();
    public Client client = new Client();

    /**
     * Settings that are used by the server, or by the host of a singleplayer world
     */
    public static final class Server {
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
        public double megabytesPerSecondPerPlayer = 4;
        public double megabytesPerSecondTotal = 20;
        public int maxAvoidBlocks = 2; // How far a painting is moved to find enough space for a new size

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
     * Get the path of another file with settings
     * @param name Added to the name of this mod
     * @return     the path, null if nothing can be saved because the game is not running
     */
    public static Path file(String name) {
        return directory == null ? null : directory.resolve(VividPaintings.MOD_ID + "_" + name + ".json");
    }

    /**
     * Load the settings, missing ones are added to the file
     */
    static void load(Path path) {
        directory = path.getParent();
        try {
            if (Files.exists(path)) {
                Config loaded = GSON.fromJson(Files.readString(path), Config.class);
                if (loaded != null) {
                    instance = loaded;
                }
            }
            instance.repair();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(instance));
        } catch (JsonParseException e) {
            // Do not overwrite the file, so the player can fix the typo
            VividPaintings.LOGGER.error("The config file {} is damaged, using default settings", path, e);
            instance = new Config();
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not access the config file {}", path, e);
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
        server.maxImageSide = Math.clamp(server.maxImageSide, 16, ImageLimits.MAX_SIDE);
        server.maxFileMegabytes = Math.clamp(server.maxFileMegabytes, 1, 1024);
        server.maxMegapixels = Math.clamp(server.maxMegapixels, 1, 1000);
        server.maxMegabytesPerPlayer = Math.max(server.maxMegabytesPerPlayer, 1);
        server.maxMegabytesTotal = Math.max(server.maxMegabytesTotal, 1);
        server.maxImagesPerPlayer = Math.max(server.maxImagesPerPlayer, 0);
        server.megabytesPerSecondPerPlayer = Math.max(server.megabytesPerSecondPerPlayer, 0.05);
        server.megabytesPerSecondTotal = Math.max(server.megabytesPerSecondTotal, 0.05);
        server.maxAvoidBlocks = Math.clamp(server.maxAvoidBlocks, 0, MAX_AVOID_BLOCKS);
        client.videoMemoryMegabytes = Math.clamp(client.videoMemoryMegabytes, 64, 8192);
        client.diskCacheMegabytes = Math.max(client.diskCacheMegabytes, 64);
        client.tileUploadsPerFrame = Math.clamp(client.tileUploadsPerFrame, 1, 64);
    }
}
