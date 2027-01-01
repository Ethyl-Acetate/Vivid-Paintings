// `SelfTest.java`: Plays through the whole mod automatically, takes screenshots and measures the performance
package com.vividpaintings.selftest;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.Artwork;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.client.gui.UploadScreen;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.TileCache;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import com.vividpaintings.server.Gallery;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

public final class SelfTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("SelfTest");

    // The name of the world
    private static final String WORLD = "selftest";

    // The height of the ground in a flat world
    private static final int GROUND = -60;

    private final Minecraft client = Minecraft.getInstance();
    private final Path images = Path.of(System.getProperty("vividpaintings.images"));
    private final Path output = Path.of(System.getProperty("vividpaintings.output"));

    // Frame times since the last reset, in nanoseconds
    private final List<Long> frames = new ArrayList<>();
    private long lastFrame;

    /**
     * Has to be called after each frame
     */
    public void onFrame() {
        long now = System.nanoTime();
        synchronized (frames) {
            frames.add(now - lastFrame);
        }
        lastFrame = now;
    }

    /**
     * Start the test in the background, closes the game at the end
     */
    public void start() {
        Thread.ofPlatform().daemon().name("Self test").start(() -> {
            try {
                run();
                LOGGER.info("RESULT finished");
            } catch (Throwable e) {
                LOGGER.error("RESULT failed", e);
                try {
                    screenshot("failed");
                } catch (Exception e1) {
                    LOGGER.error("No screenshot", e1);
                }
            }
            client.execute(client::stop);
        });
    }

    private void run() throws Exception {
        waitUntil("title screen", () -> client.screen instanceof TitleScreen && client.getOverlay() == null);
        createWorld();

        // 1. The way through the menus, as a player would do it
        PaintingEntity first = place(new BlockPos(0, GROUND + 8, 0));
        look(first.position().add(0, 0, 4), 180);
        onClient(() -> {
            ClientNetwork.openGallery(clientPainting(first));
            return null;
        });
        pause(1000);
        screenshot("gui_gallery_empty");
        press("vividpaintings.gui.upload");
        screenshot("gui_upload_empty");
        String pattern = images.resolve("pattern.png").toString();
        onClient(() -> {
            ((UploadScreen) client.screen).load(pattern);
            return null;
        });
        long start = System.nanoTime();
        waitUntil("image prepared", () -> hasButton("vividpaintings.gui.upload"));
        LOGGER.info("RESULT prepare 8192x4608: {} ms", (System.nanoTime() - start) / 1000000);
        pause(1500);
        screenshot("gui_upload_loaded");
        start = System.nanoTime();
        press("vividpaintings.gui.upload");
        waitUntil("upload finished", () -> !clientPainting(first).getArtwork().isBlank());
        LOGGER.info("RESULT upload: {} ms", (System.nanoTime() - start) / 1000000);
        pause(1500);
        screenshot("gui_style");
        closeScreen();

        // 2. Compare single pixels with the original file, up close and from far away
        onServer(() -> {
            first.setStyle(new PaintingStyle(16, 9, "", true, false));
            return null;
        });
        for (double distance : new double[]{0.4, 1.2, 6, 14}) {
            look(first.position().add(1.37, 0.61, distance), 180);
            settle();
            Vec3 camera = client.gameRenderer.getMainCamera().getPosition();
            LOGGER.info("PIXELS {} {} {} {}", distance, camera.x - first.getX(), camera.y - first.getY(), camera.z - first.getZ() - PaintingEntity.THICKNESS / 2);
            screenshot("pixels_" + distance);
        }

        // 3. Other formats and styles
        onServer(() -> {
            first.discard();
            return null;
        });
        String[] files = {"alpha.png", "lossless.webp", "rotated.jpg", "photo_00.jpg"};
        PaintingStyle[] styles = {new PaintingStyle(3, 3, "", false, true), new PaintingStyle(3, 3, PaintingStyle.FRAMES.get(0), false, false),
                new PaintingStyle(3, 3, PaintingStyle.FRAMES.get(5), false, false), new PaintingStyle(3, 3, PaintingStyle.FRAMES.get(9), true, false)};
        List<PaintingEntity> others = new ArrayList<>();
        for (int i = 0; i < files.length; i++) {
            Artwork artwork = upload(files[i]).artwork();
            PaintingEntity painting = place(new BlockPos(-6 + i * 4, GROUND + 8, 0));
            PaintingStyle style = styles[i];
            onServer(() -> {
                painting.setArtwork(artwork);
                painting.setStyle(style);
                return null;
            });
            others.add(painting);
        }
        look(new Vec3(0.5, GROUND + 8.5, 6), 180);
        settle();
        screenshot("styles");
        look(new Vec3(7.5, GROUND + 9.5, 2), 120);
        settle();
        screenshot("styles_side");
        onServer(() -> {
            others.forEach(PaintingEntity::discard);
            return null;
        });

        // 4. Many big pictures at once
        look(new Vec3(0, GROUND + 11, 20), 180);
        settle();
        measure("empty wall");
        List<PaintingEntity> wall = new ArrayList<>();
        List<Artwork> photos = new ArrayList<>();
        start = System.nanoTime();
        for (int i = 0; i < 50; i++) {
            photos.add(upload("photo_%02d.jpg".formatted(i)).artwork());
        }
        LOGGER.info("RESULT 50 uploads of 3840x2160: {} ms", (System.nanoTime() - start) / 1000000);
        for (int i = 0; i < 50; i++) {
            wall.add(place(new BlockPos(-22 + i % 10 * 5, GROUND + 3 + i / 10 * 4, 0)));
        }
        onServer(() -> {
            for (int i = 0; i < 50; i++) {
                int[] blocks = PaintingStyle.fitBlocks(3840, 2160, 4);
                wall.get(i).setArtwork(photos.get(i));
                wall.get(i).setStyle(new PaintingStyle(blocks[0], blocks[1], PaintingStyle.FRAMES.get(i % 8), false, false));
            }
            return null;
        });
        settle();
        measure("50 pictures");
        screenshot("wall");

        // 5. Fly towards the wall and along it, everything has to load on the way
        synchronized (frames) {
            frames.clear();
        }
        for (int i = 0; i <= 300; i++) {
            double t = i / 300.0;
            Vec3 position = new Vec3(-20 + 40 * t, GROUND + 11 - 4 * t, 20 - 17.5 * Math.min(1, t * 2));
            onClient(() -> {
                client.player.moveTo(position.x, position.y - client.player.getEyeHeight(), position.z, 180, 0);
                return null;
            });
            Thread.sleep(20);
        }
        report("flight");
        look(wall.get(4).position().add(0, 0, 1.5), 180);
        settle();
        measure("close to one picture");
        screenshot("close");

        // 6. The gallery with content
        onClient(() -> {
            ClientNetwork.openGallery(clientPainting(wall.get(4)));
            return null;
        });
        pause(3000);
        screenshot("gui_gallery");
        closeScreen();

        // 7. Leave and join again, everything has to be there again
        onClient(() -> {
            client.level.disconnect();
            client.disconnect(new GenericMessageScreen(Component.literal("Leaving")));
            client.setScreen(new TitleScreen());
            return null;
        });
        long memory = onClient(() -> ClientImages.get().tiles().videoMemory());
        LOGGER.info("RESULT video memory after leaving: {}", memory);
        // Without the cache every image has to be downloaded again
        try (Stream<Path> files1 = Files.walk(client.gameDirectory.toPath().resolve("vividpaintings_cache"))) {
            for (Path path : files1.filter(Files::isRegularFile).toList()) {
                Files.delete(path);
            }
        }
        onClient(() -> {
            client.createWorldOpenFlows().openWorld(WORLD, () -> {
            });
            return null;
        });
        waitUntil("world loaded again", () -> client.player != null && client.screen == null);
        // Pretend to be a guest, so the limits for other players apply
        GameProfile owner = onServer(() -> {
            GameProfile previous = client.getSingleplayerServer().getSingleplayerProfile();
            client.getSingleplayerServer().setSingleplayerProfile(new GameProfile(UUID.randomUUID(), "SomeoneElse"));
            return previous;
        });
        look(new Vec3(0, GROUND + 11, 20), 180);
        synchronized (frames) {
            frames.clear();
        }
        start = System.nanoTime();
        settle(4000);
        LOGGER.info("RESULT download of 50 previews: {} ms", (System.nanoTime() - start) / 1000000 - 4000);
        report("while downloading");
        screenshot("wall_reloaded");
        look(clientEntityAt(wall.get(4).position()).add(0, 0, 1.5), 180);
        settle(4000);
        screenshot("close_reloaded");
        // The world only closes when its owner leaves
        onServer(() -> {
            client.getSingleplayerServer().setSingleplayerProfile(owner);
            return null;
        });
        look(new Vec3(0, GROUND + 11, 20), 180);

        // 8. Delete a picture, its painting has to become blank everywhere
        String hash = photos.get(24).hash();
        onServer(() -> {
            MinecraftServer server = client.getSingleplayerServer();
            GalleryEntry entry = Gallery.of(server).search(client.player.getUUID(), true, false, "photo_24").getFirst();
            PaintingServer.of(server).editGallery(server.getPlayerList().getPlayers().getFirst(),
                    new Payloads.GalleryEdit(entry.id(), Payloads.GalleryEdit.Action.DELETE));
            return null;
        });
        pause(1500);
        screenshot("wall_deleted");
        try (Stream<Path> files1 = Files.walk(client.gameDirectory.toPath())) {
            LOGGER.info("RESULT files left of the deleted image: {}", files1.filter(path -> path.getFileName().toString().startsWith(hash)).toList());
        }
    }

    /**
     * Create a flat world with a wall for the paintings
     */
    private void createWorld() throws Exception {
        onClient(() -> {
            LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
            client.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(1, false, false),
                    registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(), client.screen);
            return null;
        });
        waitUntil("world loaded", () -> client.player != null && client.screen == null);
        onServer(() -> {
            for (String command : new String[]{"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                    "time set 6000", "gamemode creative @a", "fill -40 " + GROUND + " -1 40 " + (GROUND + 30) + " -1 minecraft:stone_bricks"}) {
                client.getSingleplayerServer().getCommands().performPrefixedCommand(client.getSingleplayerServer().createCommandSourceStack(), command);
            }
            return null;
        });
        onClient(() -> {
            client.options.hideGui = true;
            return null;
        });
        pause(3000);
    }

    private GalleryEntry upload(String file) throws Exception {
        CompletableFuture<GalleryEntry> result = new CompletableFuture<>();
        long start = System.nanoTime();
        onClient(() -> {
            Uploader.prepare(images.resolve(file).toString(), 8192, 64 * 1024 * 1024, prepared -> {
                LOGGER.info("{} prepared after {} ms", file, (System.nanoTime() - start) / 1000000);
                Uploader.upload(prepared, prepared.name(), false, 3, 3, new Uploader.Listener() {
                    @Override
                    public void uploaded(GalleryEntry entry) {
                        result.complete(entry);
                    }

                    @Override
                    public void failed(Component reason) {
                        result.completeExceptionally(new IOException(file + ": " + reason.getString()));
                    }
                });
            }, reason -> result.completeExceptionally(new IOException(file + ": " + reason.getString())));
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    private PaintingEntity place(BlockPos pos) throws Exception {
        PaintingEntity painting = onServer(() -> {
            ServerLevel level = client.getSingleplayerServer().overworld();
            PaintingEntity created = new PaintingEntity(level, pos, Direction.SOUTH, Direction.UP);
            if (!created.survives() || !level.addFreshEntity(created)) throw new IllegalStateException("Can not place a painting at " + pos);
            return created;
        });
        waitUntil("painting visible", () -> clientPainting(painting) != null);
        return painting;
    }

    /**
     * Entities get new IDs after loading a world, so search for the position
     */
    private Vec3 clientEntityAt(Vec3 position) throws Exception {
        return onClient(() -> client.level.getEntitiesOfClass(PaintingEntity.class, AABB.ofSize(position, 1, 1, 1)).getFirst().position());
    }

    private PaintingEntity clientPainting(PaintingEntity painting) {
        return client.level == null ? null : (PaintingEntity) client.level.getEntity(painting.getId());
    }

    private void look(Vec3 eye, float yaw) throws Exception {
        onClient(() -> {
            client.player.getAbilities().flying = true;
            client.player.setDeltaMovement(Vec3.ZERO);
            return null;
        });
        // The server does not allow guests to move that far by themselves
        onServer(() -> {
            ServerPlayer player = client.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
            player.connection.teleport(eye.x, eye.y - player.getEyeHeight(), eye.z, yaw, 0);
            return null;
        });
        pause(300);
    }

    /**
     * Wait until no more tiles are loading
     */
    private void settle() throws Exception {
        settle(700);
    }

    private void settle(long quietTime) throws Exception {
        pause(quietTime);
        long uploaded;
        do {
            uploaded = onClient(() -> ClientImages.get().tiles().uploadedTiles());
            pause(quietTime);
        } while (uploaded != onClient(() -> ClientImages.get().tiles().uploadedTiles()));
    }

    private void measure(String name) throws Exception {
        synchronized (frames) {
            frames.clear();
        }
        pause(4000);
        report(name);
    }

    private void report(String name) throws Exception {
        List<Long> sorted;
        synchronized (frames) {
            sorted = frames.stream().skip(1).sorted().toList();
        }
        double total = sorted.stream().mapToLong(Long::longValue).sum();
        TileCache tiles = ClientImages.get().tiles();
        String memory = onClient(() -> tiles.residentTiles() + " tiles, " + tiles.videoMemory() / 1024 / 1024 + " MB");
        LOGGER.info("RESULT {}: {} fps, 99% {} ms, worst {} ms, {}", name, Math.round(sorted.size() / total * 1e9),
                sorted.get(sorted.size() * 99 / 100) / 1e6, sorted.getLast() / 1e6, memory);
    }

    private void screenshot(String name) throws Exception {
        pause(200);
        onClient(() -> {
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                image.writeToFile(output.resolve(name + ".png"));
            }
            return null;
        });
    }

    private boolean hasButton(String key) {
        return findButton(key) != null;
    }

    private Button findButton(String key) {
        if (client.screen == null) return null;
        String text = Component.translatable(key).getString();
        return client.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.active && button.getMessage().getString().equals(text)).findFirst().orElse(null);
    }

    private void press(String key) throws Exception {
        waitUntil("button " + key, () -> hasButton(key));
        onClient(() -> {
            findButton(key).onPress();
            return null;
        });
    }

    private void closeScreen() throws Exception {
        onClient(() -> {
            client.setScreen(null);
            return null;
        });
    }

    private <T> T onClient(Callable<T> task) throws Exception {
        return CompletableFuture.supplyAsync(() -> call(task), client).get(60, TimeUnit.SECONDS);
    }

    private <T> T onServer(Callable<T> task) throws Exception {
        return CompletableFuture.supplyAsync(() -> call(task), client.getSingleplayerServer()).get(60, TimeUnit.SECONDS);
    }

    private static <T> T call(Callable<T> task) {
        try {
            return task.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void pause(long milliseconds) throws InterruptedException {
        Thread.sleep(milliseconds);
    }

    private void waitUntil(String what, BooleanSupplier condition) throws Exception {
        long end = System.currentTimeMillis() + 90000;
        while (!onClient(condition::getAsBoolean)) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("Timeout while waiting for: " + what);
            pause(50);
        }
    }
}
