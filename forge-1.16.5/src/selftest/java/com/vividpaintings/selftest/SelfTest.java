// `SelfTest.java`: Plays through the whole mod automatically, takes screenshots and measures the performance
package com.vividpaintings.selftest;

import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.TileCache;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.DirtMessageScreen;
import net.minecraft.client.gui.screen.MainMenuScreen;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.client.renderer.texture.NativeImage;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Direction;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.datafix.codec.DatapackCodec;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.EntityRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.registry.DynamicRegistries;
import net.minecraft.util.registry.Registry;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DimensionType;
import net.minecraft.world.GameRules;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.DimensionSettings;
import net.minecraft.world.gen.FlatChunkGenerator;
import net.minecraft.world.gen.FlatGenerationSettings;
import net.minecraft.world.gen.settings.DimensionGeneratorSettings;
import net.minecraft.world.server.ServerWorld;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

public final class SelfTest {
    private static final Logger LOGGER = LogManager.getLogger("SelfTest");

    // The name of the world
    private static final String WORLD = "selftest";

    // The same as the default configuration
    private static final ImageLimits LIMITS = new ImageLimits(8192, 50_000_000, 64 * 1024 * 1024);

    // The height of the ground in a flat world
    private static final int GROUND = 4;

    // While this is set, a listener of the mod loader forbids to interact with entities, like a mod that protects land
    public static volatile boolean claimed;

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
        waitUntil("title screen", () -> client.screen instanceof MainMenuScreen && client.getOverlay() == null);
        createWorld();

        // 1. The way through the menus, as a player would do it
        PaintingEntity first = place(new BlockPos(0, GROUND + 8, 0));
        look(first.position().add(0, 0, 4), 180);
        onClient(() -> {
            PaintingClient.openMenu(clientPainting(first));
            return null;
        });
        pause(1000);
        screenshot("gui_gallery_empty");
        press("vividpaintings.gui.upload");
        screenshot("gui_upload_empty");
        String pattern = images.resolve("pattern.png").toString();
        onClient(() -> {
            ((UploadMenu) PaintingClient.platform().menu()).load(pattern);
            return null;
        });
        long start = System.nanoTime();
        waitUntil("image prepared", () -> hasButton("vividpaintings.gui.upload"));
        LOGGER.info("RESULT prepare 8192x4608: {} ms", (System.nanoTime() - start) / 1000000);
        pause(1500);
        screenshot("gui_upload_loaded");
        start = System.nanoTime();
        press("vividpaintings.gui.upload");
        waitUntil("upload finished", () -> !clientPainting(first).state().artwork().isBlank());
        LOGGER.info("RESULT upload: {} ms", (System.nanoTime() - start) / 1000000);
        pause(1500);
        screenshot("gui_style");
        closeScreen();

        // 2. Compare single pixels with the original file, up close and from far away
        onServer(() -> {
            first.setState(first.state().withStyle(style(16, 9, "", true, false)));
            return null;
        });
        for (double distance : new double[]{0.4, 1.2, 6, 14}) {
            look(first.position().add(1.37, 0.61, distance), 180);
            settle();
            Vector3d camera = client.gameRenderer.getMainCamera().getPosition();
            LOGGER.info("PIXELS {} {} {} {}", distance, camera.x - first.getX(), camera.y - first.getY(), camera.z - first.getZ() - PaintingShape.THICKNESS / 2);
            screenshot("pixels_" + distance);
        }

        // 3. Big paintings have to be usable everywhere, Minecraft itself only expects small entities
        checkReach(first);

        // 4. Other formats and styles
        String[] files = {"alpha.png", "lossless.webp", "rotated.jpg", "photo_00.jpg"};
        PaintingStyle[] styles = {style(3, 3, "", false, true), style(3, 3, PaintingStyle.FRAMES.get(0), false, false),
                style(3, 3, PaintingStyle.FRAMES.get(5), false, false), style(3, 3, PaintingStyle.FRAMES.get(9), true, false)};
        List<PaintingEntity> others = new ArrayList<>();
        for (int i = 0; i < files.length; i++) {
            Artwork artwork = upload(files[i]).artwork();
            PaintingEntity painting = place(new BlockPos(-6 + i * 4, GROUND + 8, 0));
            PaintingStyle style = styles[i];
            onServer(() -> {
                painting.setState(painting.state().withArtwork(artwork).withStyle(style));
                return null;
            });
            others.add(painting);
        }
        look(new Vector3d(0.5, GROUND + 8.5, 6), 180);
        settle();
        screenshot("styles");
        look(new Vector3d(7.5, GROUND + 9.5, 2), 120);
        settle();
        screenshot("styles_side");
        onServer(() -> {
            others.forEach(PaintingEntity::remove);
            return null;
        });

        // 5. On the floor and the ceiling
        Artwork lying = upload("photo_01.jpg").artwork();
        List<PaintingEntity> flat = new ArrayList<>();
        onServer(() -> {
            MinecraftServer server = client.getSingleplayerServer();
            server.getCommands().performCommand(server.createCommandSourceStack(), "fill -8 " + (GROUND + 6) + " 0 8 " + (GROUND + 6) + " 8 minecraft:stone_bricks");
            flat.add(new PaintingEntity(server.overworld(), new BlockPos(0, GROUND, 3), Direction.UP, Direction.NORTH));
            flat.add(new PaintingEntity(server.overworld(), new BlockPos(0, GROUND + 5, 3), Direction.DOWN, Direction.NORTH));
            for (PaintingEntity painting : flat) {
                painting.setState(painting.state().withArtwork(lying).withStyle(style(7, 4, PaintingStyle.FRAMES.get(0), false, false)));
                if (!painting.survives() || !server.overworld().addFreshEntity(painting)) throw new IllegalStateException("Can not place it flat");
            }
            return null;
        });
        look(new Vector3d(0.5, GROUND + 3, 9), 180);
        settle();
        screenshot("floor_ceiling");
        onServer(() -> {
            MinecraftServer server = client.getSingleplayerServer();
            flat.forEach(PaintingEntity::remove);
            server.getCommands().performCommand(server.createCommandSourceStack(), "fill -8 " + (GROUND + 6) + " 0 8 " + (GROUND + 6) + " 8 minecraft:air");
            return null;
        });

        // 6. Many big pictures at once
        look(new Vector3d(0, GROUND + 11, 20), 180);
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
                wall.get(i).setState(wall.get(i).state().withArtwork(photos.get(i))
                        .withStyle(style(blocks[0], blocks[1], PaintingStyle.FRAMES.get(i % 8), false, false)));
            }
            return null;
        });
        settle();
        measure("50 pictures");
        screenshot("wall");

        // 7. Fly towards the wall and along it, everything has to load on the way
        synchronized (frames) {
            frames.clear();
        }
        for (int i = 0; i <= 300; i++) {
            double t = i / 300.0;
            Vector3d position = new Vector3d(-20 + 40 * t, GROUND + 11 - 4 * t, 20 - 17.5 * Math.min(1, t * 2));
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

        // 8. The gallery with content
        onClient(() -> {
            PaintingClient.openMenu(clientPainting(wall.get(4)));
            return null;
        });
        pause(3000);
        screenshot("gui_gallery");
        closeScreen();

        // 9. Leave and join again, everything has to be there again
        onClient(() -> {
            client.level.disconnect();
            client.clearLevel(new DirtMessageScreen(new StringTextComponent("Leaving")));
            client.setScreen(new MainMenuScreen());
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
            client.loadLevel(WORLD);
            return null;
        });
        waitUntil("world loaded again", () -> client.player != null && client.screen == null);
        // Pretend to be a guest, so the limits for other players apply
        String owner = onServer(() -> {
            String previous = client.getSingleplayerServer().getSingleplayerName();
            client.getSingleplayerServer().setSingleplayerName("SomeoneElse");
            return previous;
        });
        look(new Vector3d(0, GROUND + 11, 20), 180);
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
            client.getSingleplayerServer().setSingleplayerName(owner);
            return null;
        });
        look(new Vector3d(0, GROUND + 11, 20), 180);

        // 10. Delete a picture, its painting has to become blank everywhere
        List<String> hashes = photos.get(24).files();
        onServer(() -> {
            GalleryEntry entry = PaintingServer.get().gallery().search(client.player.getUUID(), true, false, "photo_24").get(0);
            receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.DELETE));
            return null;
        });
        pause(1500);
        screenshot("wall_deleted");
        try (Stream<Path> files1 = Files.walk(client.gameDirectory.toPath())) {
            LOGGER.info("RESULT files left of the deleted image: {}", files1.filter(path -> hashes.stream().anyMatch(path.getFileName().toString()::startsWith)).toList());
        }

        // 11. Mods that protect land have to be respected
        PaintingEntity last = place(new BlockPos(0, GROUND + 25, 0));
        look(last.position().add(0, 0, 3), 180);
        for (boolean value : new boolean[]{true, false}) {
            claimed = value;
            int width = onServer(() -> {
                receive(new Packets.EditPainting(last.getId(), Optional.empty(), style(2, 2, "", false, false)));
                return last.state().style().width();
            });
            claimed = false;
            LOGGER.info("RESULT edit while {}: {}", value ? "protected" : "not protected", width == (value ? 1 : 2) ? "correct" : "WRONG");
        }

        // 12. A cancelled upload must not leave anything behind
        Path folder = onServer(() -> new GameServer(client.getSingleplayerServer()).directory());
        long before = countFiles(folder);
        onClient(() -> {
            // Send the packets ourselves, a local server is so fast that a normal upload would already be finished
            Artwork unknown = new Artwork("0".repeat(64), "1".repeat(64), 4000, 3000, false);
            PaintingClient.send(new Packets.UploadStart(1, unknown, "cancelled", false, 1, 1, 3_000_000, 500_000));
            return null;
        });
        // The server ignores everything that is sent before it is ready
        pause(500);
        onClient(() -> {
            for (int i = 0; i < 10; i++) {
                PaintingClient.send(new Packets.UploadChunk(new byte[Packets.CHUNK]));
            }
            return null;
        });
        pause(500);
        long during = countFiles(folder);
        onClient(() -> {
            PaintingClient.send(new Packets.UploadCancel());
            return null;
        });
        pause(1000);
        LOGGER.info("RESULT cancelled upload: {}", during == before + 1 && countFiles(folder) == before ? "correct" : "WRONG");
    }

    /**
     * Look at the far corners of a big painting, click on them, and break the painting from there
     */
    private void checkReach(PaintingEntity painting) throws Exception {
        PaintingStyle style = painting.state().style();
        for (int side : new int[]{-1, 1}) {
            for (int end : new int[]{-1, 1}) {
                Vector3d corner = painting.position().add(side * (style.width() / 2.0 - 0.3), end * (style.height() / 2.0 - 0.3), 0);
                look(corner.add(0, 0, 3), 180);
                boolean hit = onClient(() -> client.hitResult instanceof EntityRayTraceResult result && result.getEntity() == clientPainting(painting));
                LOGGER.info("RESULT corner {} {} can be clicked: {}", side, end, hit);
                if (!hit) throw new IllegalStateException("The corner of a big painting can not be clicked");
            }
        }

        // Too far away for the server
        look(painting.position().add(style.width() / 2.0 - 0.3, 0, 9), 180);
        onClient(() -> {
            client.gameMode.attack(client.player, clientPainting(painting));
            return null;
        });
        pause(500);
        if (!onServer(painting::isAlive)) throw new IllegalStateException("The painting was broken from too far away");

        // Close to the edge, but far away from the center
        look(painting.position().add(style.width() / 2.0 - 0.3, 0, 3), 180);
        onClient(() -> {
            client.gameMode.attack(client.player, ((EntityRayTraceResult) client.hitResult).getEntity());
            return null;
        });
        waitUntil("big painting broken", () -> clientPainting(painting) == null);
        LOGGER.info("RESULT big painting broken at its edge");
    }

    /**
     * Create a flat world with a wall for the paintings
     */
    private void createWorld() throws Exception {
        onClient(() -> {
            DynamicRegistries.Impl registries = DynamicRegistries.builtin();
            Registry<Biome> biomes = registries.registryOrThrow(Registry.BIOME_REGISTRY);
            Registry<DimensionType> types = registries.registryOrThrow(Registry.DIMENSION_TYPE_REGISTRY);
            Registry<DimensionSettings> noises = registries.registryOrThrow(Registry.NOISE_GENERATOR_SETTINGS_REGISTRY);
            WorldSettings settings = new WorldSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), DatapackCodec.DEFAULT);
            client.createLevel(WORLD, settings, registries, new DimensionGeneratorSettings(1, false, false,
                    DimensionGeneratorSettings.withOverworld(types, DimensionType.defaultDimensions(types, biomes, noises, 1),
                            new FlatChunkGenerator(FlatGenerationSettings.getDefault(biomes)))));
            return null;
        });
        waitUntil("world loaded", () -> client.player != null && client.screen == null);
        onServer(() -> {
            // The spawn of a flat world can be hundreds of blocks away from the origin in this version
            for (String command : new String[]{"tp @a 0 " + (GROUND + 8) + " 4", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                    "time set 6000", "gamemode creative @a",
                    "forceload add -40 -16 40 16", "fill -40 " + GROUND + " -1 40 " + (GROUND + 30) + " -1 minecraft:stone_bricks"}) {
                client.getSingleplayerServer().getCommands().performCommand(client.getSingleplayerServer().createCommandSourceStack(), command);
            }
            return null;
        });
        onClient(() -> {
            client.options.hideGui = true;
            return null;
        });
        pause(3000);
    }

    private static long countFiles(Path folder) throws IOException {
        try (Stream<Path> walk = Files.walk(folder)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    private static PaintingStyle style(int width, int height, String frame, boolean glowing, boolean flat) {
        return PaintingStyle.DEFAULT.withSize(width, height).withFrame(frame).withFlat(flat)
                .withGlow(glowing ? PaintingStyle.Glow.IMAGE : PaintingStyle.Glow.OFF);
    }

    /**
     * Let the server handle a packet as if the player sent it, has to be called on the server
     */
    private void receive(Packet packet) {
        ServerPlayerEntity player = client.getSingleplayerServer().getPlayerList().getPlayers().get(0);
        PaintingServer.get().receive(new GameUser(player), Protocol.encode(packet));
    }

    private GalleryEntry upload(String file) throws Exception {
        CompletableFuture<GalleryEntry> result = new CompletableFuture<>();
        long start = System.nanoTime();
        onClient(() -> {
            Uploader.prepare(images.resolve(file).toString(), LIMITS, prepared -> {
                LOGGER.info("{} prepared after {} ms", file, (System.nanoTime() - start) / 1000000);
                Uploader.upload(prepared, prepared.name(), false, 3, 3, new Uploader.Listener() {
                    @Override
                    public void uploaded(GalleryEntry entry) {
                        result.complete(entry);
                    }

                    @Override
                    public void failed(Text reason) {
                        result.completeExceptionally(new IOException(file + ": " + reason.value()));
                    }
                });
            }, reason -> result.completeExceptionally(new IOException(file + ": " + reason.value())));
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    private PaintingEntity place(BlockPos pos) throws Exception {
        PaintingEntity painting = onServer(() -> {
            ServerWorld level = client.getSingleplayerServer().overworld();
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
    private Vector3d clientEntityAt(Vector3d position) throws Exception {
        return onClient(() -> client.level.getEntitiesOfClass(PaintingEntity.class, AxisAlignedBB.ofSize(1, 1, 1).move(position)).getFirst().position());
    }

    private PaintingEntity clientPainting(PaintingEntity painting) {
        return client.level == null ? null : (PaintingEntity) client.level.getEntity(painting.getId());
    }

    private void look(Vector3d eye, float yaw) throws Exception {
        onClient(() -> {
            client.player.abilities.flying = true;
            client.player.setDeltaMovement(Vector3d.ZERO);
            return null;
        });
        // The server does not allow guests to move that far by themselves
        onServer(() -> {
            ServerPlayerEntity player = client.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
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
            try (NativeImage image = ScreenShotHelper.takeScreenshot(client.getWindow().getWidth(), client.getWindow().getHeight(), client.getMainRenderTarget())) {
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
        String text = new TranslationTextComponent(key).getString();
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
        long end = System.currentTimeMillis() + 30000;
        while (!onClient(condition::getAsBoolean)) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("Timeout while waiting for: " + what);
            pause(50);
        }
    }
}
