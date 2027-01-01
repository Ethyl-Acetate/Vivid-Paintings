// `Config.java`: The settings, stored as a JSON file in the config folder
package com.vividpaintings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // The hardest limit for the side length of an image, bigger ones do not fit into a Java array
    private static final int MAX_SIDE = 32768;

    private static Config instance = new Config();

    public Server server = new Server();
    public Client client = new Client();

    /**
     * Settings that are used by the server, or by the host of a singleplayer world
     */
    public static final class Server {
        public int maxImageSide = 8192; // In pixels
        public int maxFileMegabytes = 64;
        public int maxImagesPerPlayer = 1000;
        public int uploadPermissionLevel = 0; // 0 allows everyone
        public int moderatorPermissionLevel = 2;
        public double megabytesPerSecondPerPlayer = 4;
        public double megabytesPerSecondTotal = 20;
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
     * Load the settings, missing ones are added to the file
     */
    public static void load() {
        Path path = Platform.get().configDirectory().resolve(VividPaintings.MOD_ID + ".json");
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
        server.maxImageSide = Math.clamp(server.maxImageSide, 16, MAX_SIDE);
        server.maxFileMegabytes = Math.clamp(server.maxFileMegabytes, 1, 1024);
        server.maxImagesPerPlayer = Math.max(server.maxImagesPerPlayer, 0);
        server.megabytesPerSecondPerPlayer = Math.max(server.megabytesPerSecondPerPlayer, 0.05);
        server.megabytesPerSecondTotal = Math.max(server.megabytesPerSecondTotal, 0.05);
        client.videoMemoryMegabytes = Math.clamp(client.videoMemoryMegabytes, 64, 8192);
        client.diskCacheMegabytes = Math.max(client.diskCacheMegabytes, 64);
        client.tileUploadsPerFrame = Math.clamp(client.tileUploadsPerFrame, 1, 64);
    }
}
