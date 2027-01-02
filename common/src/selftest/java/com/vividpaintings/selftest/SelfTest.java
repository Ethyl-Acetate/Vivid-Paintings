// `SelfTest.java`: Plays through the whole mod automatically, takes screenshots and measures the performance
package com.vividpaintings.selftest;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.Content;
import com.vividpaintings.client.Compression;
import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.client.gui.StyleMenu;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.TileCache;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public final class SelfTest {
    // All results are written to the log
    static final Logger LOGGER = LoggerFactory.getLogger("SelfTest");

    // The name of the world
    private static final String WORLD = "selftest";

    // The same as the default configuration
    static final ImageLimits LIMITS = new ImageLimits(8192, 50_000_000, 64 * 1024 * 1024);

    // The height of the ground in a flat world
    static final int GROUND = -60;

    // A listener of the mod loader forbids to interact with these entities, like a mod that protects land
    public static volatile Predicate<Entity> claimed = entity -> false;

    // Opens the settings like the list of mods would do it, each mod loader has its own one
    public static volatile UnaryOperator<Screen> configScreen = parent -> parent;

    final Minecraft client = Minecraft.getInstance();
    final Path images = Path.of(System.getProperty("vividpaintings.images"));
    private final Path output = Path.of(System.getProperty("vividpaintings.output"));

    // Frame times since the last reset, in nanoseconds
    private final List<Long> frames = new ArrayList<>();
    private long lastFrame;

    // All positions where a painting was visible since it is set here
    private volatile PaintingEntity watched;
    private final List<Double> seen = new ArrayList<>();

    // Called after each frame, null if nobody needs it
    volatile Runnable eachFrame;

    /**
     * Has to be called after each frame
     */
    public void onFrame() {
        long now = System.nanoTime();
        synchronized (frames) {
            frames.add(now - lastFrame);
        }
        lastFrame = now;

        Runnable task = eachFrame;
        if (task != null && client.level != null) {
            task.run();
        }

        // Remember where the painting was seen
        PaintingEntity painting = watched;
        if (painting != null && clientPainting(painting) != null) {
            double x = clientPainting(painting).getX();
            if (seen.isEmpty() || seen.get(seen.size() - 1) != x) {
                seen.add(x);
            }
        }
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
        // A shortcut while working on something, as the whole test takes several minutes
        String only = System.getenv("SELFTEST_ONLY");
        ModerationTest moderation = new ModerationTest(this);
        if (only == null || only.equals("config") || only.equals("moderation")) {
            moderation.photographModConfig("title");
        }
        createWorld();
        if ("look".equals(only)) {
            testLook();
            return;
        } else if ("move".equals(only)) {
            moveAlongWall();
            return;
        } else if ("search".equals(only)) {
            measureSearch();
            return;
        } else if ("items".equals(only)) {
            testItems();
            return;
        } else if ("wall".equals(only)) {
            testWall();
            return;
        } else if ("gallery".equals(only)) {
            new GalleryTest(this).run();
            return;
        } else if ("slides".equals(only)) {
            new SlideTest(this).run();
            return;
        } else if ("controls".equals(only)) {
            new ControlTest(this).run();
            return;
        } else if ("moderation".equals(only)) {
            moderation.run();
            return;
        } else if ("config".equals(only)) {
            moderation.photographModConfig("world");
            return;
        }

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
            Vec3 camera = client.gameRenderer.getMainCamera().getPosition();
            LOGGER.info("PIXELS {} {} {} {}", distance, camera.x - first.getX(), camera.y - first.getY(), camera.z - first.getZ() - PaintingShape.THICKNESS / 2);
            screenshot("pixels_" + distance);
        }

        // 3. Big paintings have to be usable everywhere, also far away from their center
        // Minecraft itself only searches for entities whose center is in a nearby section of the world, so this tests our mixin
        PaintingStyle big = first.state().style();
        for (int side : new int[]{-1, 1}) {
            for (int end : new int[]{-1, 1}) {
                Vec3 corner = first.position().add(side * (big.width() / 2.0 - 0.3), end * (big.height() / 2.0 - 0.3), 0);
                look(corner.add(0, 0, 3), 180);
                boolean hit = onClient(() -> client.hitResult instanceof EntityHitResult result && result.getEntity() == clientPainting(first));
                LOGGER.info("RESULT corner {} {} can be clicked: {}", side, end, hit ? "correct" : "WRONG");
            }
        }

        // 4. On the floor and the ceiling
        Artwork lying = upload("photo_01.jpg").artwork();
        List<PaintingEntity> flat = new ArrayList<>();
        onServer(() -> {
            fillCeiling("minecraft:stone_bricks");
            ServerLevel level = client.getSingleplayerServer().overworld();
            flat.add(new PaintingEntity(level, new BlockPos(0, GROUND, 3), Direction.UP, Direction.NORTH));
            flat.add(new PaintingEntity(level, new BlockPos(0, GROUND + 5, 3), Direction.DOWN, Direction.NORTH));
            for (PaintingEntity painting : flat) {
                painting.setState(painting.state().withArtwork(lying).withStyle(style(7, 4, PaintingStyle.FRAMES.get(0), false, false)));
                if (!painting.survives() || !level.addFreshEntity(painting)) throw new IllegalStateException("Can not place it flat");
            }
            return null;
        });
        look(new Vec3(0.5, GROUND + 3, 9), 180);
        settle();
        screenshot("floor_ceiling");
        onServer(() -> {
            flat.forEach(PaintingEntity::discard);
            fillCeiling("minecraft:air");
            return null;
        });

        // 5. Other formats and styles
        onServer(() -> {
            first.discard();
            return null;
        });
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

        // 6. Everything that can be changed about the look
        testLook();

        testItems();

        // 7. Many big pictures at once
        testWall();

        // 8. Uploading many images, organizing them and muting them
        onServer(() -> {
            // The wall is needed again
            client.getSingleplayerServer().overworld().getEntities(Content.PAINTING_ENTITY, entity -> true).forEach(Entity::discard);
            return null;
        });
        new GalleryTest(this).run();

        // 9. Many slideshows at once, and redstone
        onServer(() -> {
            client.getSingleplayerServer().overworld().getEntities(Content.PAINTING_ENTITY, entity -> true).forEach(Entity::discard);
            return null;
        });
        new SlideTest(this).run();

        // 10. The wand, the preview before placing, colors and everything else that controls a painting
        new ControlTest(this).run();

        // 11. Everything for moderators, and the settings
        moderation.run();
    }

    /**
     * Hang up many big pictures, join again, delete one of them, and check what guests can do
     */
    private void testWall() throws Exception {
        // 1. Upload all of them at once. The server only accepts a limited number per second, the list waits for it
        look(new Vec3(0, GROUND + 11, 20), 180);
        settle();
        measure("empty wall");
        List<PaintingEntity> wall = new ArrayList<>();
        List<Artwork> photos = new ArrayList<>();
        long start = System.nanoTime();
        UploadBatch batch = new UploadBatch();
        onClient(() -> {
            batch.add(IntStream.range(0, 50).mapToObj(i -> ImageSource.of(images.resolve("photo_%02d.jpg".formatted(i)).toString())).toList());
            batch.start(LIMITS, Compression.NONE, false, List.of());
            return null;
        });
        waitUntil("50 uploads", () -> !batch.isRunning());
        batch.items().forEach(item -> photos.add(item.result().artwork()));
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

        // 2. Fly towards the wall and along it, everything has to load on the way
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

        // 3. The gallery with content
        onClient(() -> {
            PaintingClient.openMenu(clientPainting(wall.get(4)));
            return null;
        });
        press("vividpaintings.gui.gallery");
        pause(3000);
        screenshot("gui_gallery");
        closeScreen();

        // 4. Leave and join again, everything has to be there again
        leave();
        long memory = onClient(() -> ClientImages.get().tiles().videoMemory());
        LOGGER.info("RESULT video memory after leaving: {}", memory);
        // Without the cache every image has to be downloaded again
        try (Stream<Path> files1 = Files.walk(client.gameDirectory.toPath().resolve("vividpaintings_cache"))) {
            for (Path path : files1.filter(Files::isRegularFile).toList()) {
                Files.delete(path);
            }
        }
        join();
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

        // 5. Delete a picture, its painting has to become blank everywhere
        List<String> hashes = photos.get(24).files();
        onServer(() -> {
            GalleryEntry entry = PaintingServer.get().gallery().search(client.player.getUUID(), true, GallerySearch.DEFAULT.withQuery("photo_24"), List.of()).get(0);
            receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.DELETE));
            return null;
        });
        pause(1500);
        screenshot("wall_deleted");
        try (Stream<Path> files1 = Files.walk(client.gameDirectory.toPath())) {
            LOGGER.info("RESULT files left of the deleted image: {}", files1.filter(path -> hashes.stream().anyMatch(path.getFileName().toString()::startsWith)).toList());
        }

        // 6. Mods that protect land have to be respected
        PaintingEntity last = place(new BlockPos(0, GROUND + 25, 0));
        look(last.position().add(0, 0, 3), 180);
        for (boolean value : new boolean[]{true, false}) {
            claimed = entity -> value;
            int width = onServer(() -> {
                receive(new Packets.EditPainting(1, last.getId(), last.block(), Optional.empty(), style(2, 2, "", false, false), false));
                return last.state().style().width();
            });
            claimed = entity -> false;
            LOGGER.info("RESULT edit while {}: {}", value ? "protected" : "not protected", width == (value ? 1 : 2) ? "correct" : "WRONG");
        }

        // 7. A cancelled upload must not leave anything behind
        Path folder = onServer(() -> new GameServer(client.getSingleplayerServer()).directory());
        long before = countFiles(folder);
        onClient(() -> {
            // Send the packets ourselves, a local server is so fast that a normal upload would already be finished
            Artwork unknown = new Artwork("0".repeat(64), "1".repeat(64), 4000, 3000, false);
            PaintingClient.send(new Packets.UploadStart(1, unknown, "cancelled", false, 1, 1, List.of(), 3_000_000, 500_000));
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
     * Use the items and check who can change a painting
     */
    private void testItems() throws Exception {
        Artwork photo = upload("photo_00.jpg").artwork();
        PaintingEntity painting = show(new BlockPos(0, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, style(3, 2, PaintingStyle.FRAMES.get(0), false, false));

        // 1. The menu only offers to glow if the painting has the upgrade
        for (boolean upgraded : new boolean[]{false, true}) {
            onServer(() -> {
                PaintingData data = painting.state().data().withOwner(client.player.getUUID(), "Owner");
                painting.setState(painting.state().withData(upgraded ? data.withUpgrade(PaintingData.Upgrade.STURDY).withUpgrade(PaintingData.Upgrade.GLOWING) : data));
                return null;
            });
            look(painting.position().add(0, 0, 3), 180);
            onClient(() -> {
                PaintingClient.openMenu(clientPainting(painting));
                return null;
            });
            LOGGER.info("RESULT checkbox for glowing, upgraded {}: {}", upgraded, onClient(() -> hasButton("vividpaintings.gui.glowing")) == upgraded ? "correct" : "WRONG");
            screenshot("gui_style_glowing_" + upgraded);
            closeScreen();
        }

        // 2. Only the owner and moderators can open the menu, everyone else gets a message
        GameProfile host = onServer(() -> client.getSingleplayerServer().getSingleplayerProfile());
        for (String who : new String[]{"moderator", "guest", "owner"}) {
            onServer(() -> {
                // Without the rights of the host the player has no permission level
                client.getSingleplayerServer().setSingleplayerProfile(who.equals("moderator") ? host : new GameProfile(UUID.randomUUID(), "SomeoneElse"));
                UUID owner = who.equals("owner") ? client.player.getUUID() : new UUID(1, 2);
                painting.setState(painting.state().withData(painting.state().data().withOwner(owner, "SomeoneElse")));
                return null;
            });
            pause(200);
            click(client.options.keyUse);
            pause(500);
            // It already has a picture, so this has to lead to its look
            boolean correct = onClient(() -> who.equals("guest") ? client.screen == null : PaintingClient.platform().menu() instanceof StyleMenu);
            LOGGER.info("RESULT right click as {}: {}", who, correct ? "correct" : "WRONG");
            closeScreen();
        }
        onServer(() -> {
            client.getSingleplayerServer().setSingleplayerProfile(host);
            return null;
        });

        // 3. Drag it with the wand, the place that was grabbed has to stay below the crosshair
        ItemStack wand = new ItemStack(Content.wandItem());
        Wand data = Wand.DEFAULT.withMode(Wand.Mode.MOVE);
        wand.set(Content.WAND_DATA, data);
        hold(wand);
        Vec3 start = painting.position();
        look(start.add(0, 0, 3), 180);
        onClient(() -> {
            client.options.keyUse.setDown(true);
            return null;
        });
        click(client.options.keyUse);
        // The game only reacts in its next tick, until then the view must not change
        waitUntil("grabbing with the wand", () -> client.player.isUsingItem());
        for (int i = 1; i <= 40; i++) {
            float angle = i / 2F;
            onClient(() -> {
                client.player.setYRot(180 + angle);
                return null;
            });
            pause(40);
        }
        pause(300);
        screenshot("wand_drag");
        onClient(() -> {
            client.options.keyUse.setDown(false);
            return null;
        });
        pause(300);
        // The surface is a bit closer than the center
        double expected = (3 - PaintingShape.THICKNESS / 2) * Math.tan(Math.toRadians(20));
        double moved = painting.getX() - start.x;
        boolean stopped = onClient(() -> !client.player.isUsingItem() && client.screen == null);
        LOGGER.info("RESULT dragging with the wand: {}, {} blocks instead of {}", Math.abs(moved - expected) <= 1.0 / PaintingStyle.STEPS && painting.getY() == start.y && stopped
                ? "correct" : "WRONG", moved, expected);

        // 4. Nothing may move after letting go
        double end = painting.getX();
        look(painting.position().add(0.5, 0, 3), 180);
        pause(300);
        LOGGER.info("RESULT after letting go: {}", painting.getX() == end ? "correct" : "WRONG");

        // 5. Pick it with the middle mouse button
        click(client.options.keyPickItem);
        pause(500);
        ItemStack picked = onServer(() -> client.getSingleplayerServer().getPlayerList().getPlayers().getFirst().getMainHandItem().copy());
        LOGGER.info("RESULT picked item: {}", PaintingItem.dataOf(picked).equals(painting.state().data().asItem(true)) && picked.is(Content.paintingItem()) ? "correct" : "WRONG");

        // 6. What the items look like
        wand.set(Content.WAND_DATA, data.withCopied(painting.state().data().asItem(true)).withMode(Wand.Mode.COPY));
        onClient(() -> {
            client.setScreen(new ItemScreen(List.of(PaintingItem.stackOf(painting.state().data().withUpgrade(PaintingData.Upgrade.STURDY).asItem(true)), wand)));
            return null;
        });
        pause(300);
        screenshot("gui_items");
        closeScreen();
        hold(ItemStack.EMPTY);
        onServer(() -> {
            painting.discard();
            return null;
        });
    }

    /**
     * Shows some items together with their tooltips
     */
    static final class ItemScreen extends Screen {
        private final List<ItemStack> items;

        ItemScreen(List<ItemStack> items) {
            super(Component.literal("Items"));
            this.items = items;
        }

        /**
         * Draws each item with its tooltip next to it
         */
        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            for (int i = 0; i < items.size(); i++) {
                // Two columns, as tooltips with an image are quite high
                int x = 20 + i % 2 * 180;
                int y = 20 + i / 2 * 120;
                graphics.renderItem(items.get(i), x, y);
                graphics.renderTooltip(font, items.get(i), x + 20, y + 10);
            }
        }
    }

    /**
     * Give an item to the player
     */
    void hold(ItemStack stack) throws Exception {
        onServer(() -> {
            client.getSingleplayerServer().getPlayerList().getPlayers().getFirst().setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
            return null;
        });
        waitUntil("item in hand", () -> ItemStack.matches(client.player.getMainHandItem(), stack));
    }

    /**
     * Pretend that the mouse is at a certain place of the menu, the real one is ignored during the test
     * @param x Position in units of the menu
     */
    void moveMouse(double x, double y) throws Exception {
        onClient(() -> {
            double scale = client.getWindow().getGuiScale();
            for (String axis : new String[]{"xpos", "ypos"}) {
                // Normally only the window can change it
                Field field = MouseHandler.class.getDeclaredField(axis);
                field.setAccessible(true);
                field.setDouble(client.mouseHandler, (axis.equals("xpos") ? x : y) * scale);
            }
            return null;
        });
    }

    /**
     * Press a key or a mouse button for a moment
     */
    void click(KeyMapping key) throws Exception {
        onClient(() -> {
            KeyMapping.click(key.getDefaultKey());
            return null;
        });
    }

    /**
     * Check everything that changes the look of a painting
     */
    private void testLook() throws Exception {
        showStyles();
        showOpenBacks();
        showMenus();
        moveAlongWall();
        useChestBehind();
        measureSearch();
    }

    /**
     * Take pictures of all alignments, rotations, offsets, blocks and filters
     */
    private void showStyles() throws Exception {
        Artwork photo = upload("photo_00.jpg").artwork();
        Artwork transparent = upload("alpha.png").artwork();
        String wood = PaintingStyle.FRAMES.get(0);

        // 1. Each row is an alignment, each column a rotation. The last two columns are mirrored
        List<PaintingEntity> paintings = new ArrayList<>();
        for (PaintingStyle.Alignment alignment : PaintingStyle.Alignment.values()) {
            for (int i = 0; i < 6; i++) {
                PaintingStyle style = style(3, 3, wood, false, false).withAlignment(alignment).withRotation(i % 4)
                        .withMirror(i < 4 ? PaintingStyle.Mirroring.NONE : i == 4 ? PaintingStyle.Mirroring.HORIZONTAL : PaintingStyle.Mirroring.VERTICAL);
                paintings.add(show(new BlockPos(-10 + i * 4, GROUND + 14 - alignment.ordinal() * 4, 0), Direction.SOUTH, Direction.UP, photo, style));
            }
        }
        photograph("style_alignments", new Vec3(0.5, GROUND + 8.5, 12), 180, 0, paintings);

        // 2. The same on the floor and the ceiling, together with an offset
        onServer(() -> {
            fillCeiling("minecraft:stone_bricks");
            return null;
        });
        for (int i = 0; i < 3; i++) {
            PaintingStyle style = style(4, 2, wood, false, false).withAlignment(PaintingStyle.Alignment.CROP).withOffset(-8 + i * 8, i * 8)
                    .withRotation(i).withMirror(i == 2 ? PaintingStyle.Mirroring.HORIZONTAL : PaintingStyle.Mirroring.NONE);
            Direction top = i == 1 ? Direction.EAST : Direction.NORTH;
            paintings.add(show(new BlockPos(-5 + i * 5, GROUND, 3), Direction.UP, top, photo, style));
            paintings.add(show(new BlockPos(-5 + i * 5, GROUND + 5, 3), Direction.DOWN, top, photo, style));
        }
        photograph("style_lying", new Vec3(0.5, GROUND + 3, 9), 180, 0, paintings);
        onServer(() -> {
            fillCeiling("minecraft:air");
            return null;
        });

        // 3. Blocks as frames and backgrounds, some of them are transparent, have a color of the biome, or are no full blocks
        String[] blocks = {"minecraft:diamond_block", "minecraft:glass", "minecraft:red_stained_glass", "minecraft:oak_leaves", "minecraft:grass_block",
                "minecraft:water", "minecraft:magma_block", "minecraft:chest", "minecraft:oak_stairs", "missing:block"};
        String[] backgrounds = {PaintingStyle.TRANSPARENT, PaintingStyle.WHITE, PaintingStyle.BLACK, "minecraft:blue_stained_glass", "minecraft:bookshelf"};
        for (int i = 0; i < 15; i++) {
            PaintingStyle style = style(4, 3, blocks[i % blocks.length], false, false).withAlignment(PaintingStyle.Alignment.FILL)
                    .withBackground(backgrounds[i % 5]);
            paintings.add(show(new BlockPos(-10 + i % 5 * 5, GROUND + 12 - i / 5 * 4, 0), Direction.SOUTH, Direction.UP, transparent, style));
        }
        photograph("style_blocks", new Vec3(0.5, GROUND + 8.5, 10), 180, 0, List.of());
        photograph("style_blocks_side", new Vec3(13, GROUND + 12.5, 2), 125, 10, paintings);

        // 4. The pixel filter, up close. The setting of the client is used for the first one
        Path file = output.resolve("pixels.png");
        int[] pixels = new int[16 * 16];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (i + i / 16) % 2 == 0 ? 0xFFFFCC00 : 0xFF2040A0;
        }
        Files.write(file, ImageCodec.encodePng(new PixelBuffer(16, 16, pixels)));
        Artwork small = upload(file.toString()).artwork();
        for (PaintingStyle.Filter filter : PaintingStyle.Filter.values()) {
            PaintingStyle style = style(2, 2, "", false, false).withFilter(filter);
            paintings.add(show(new BlockPos(-3 + filter.ordinal() * 3, GROUND + 8, 0), Direction.SOUTH, Direction.UP, small, style));
        }
        photograph("style_filters", new Vec3(0.5, GROUND + 9, 4), 180, 0, paintings);

        // 5. Stickers on glass from the front and from behind, only the right one is visible from both sides
        command("fill -4 " + (GROUND + 6) + " -1 4 " + (GROUND + 12) + " -1 minecraft:glass");
        paintings.add(show(new BlockPos(-2, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, style(3, 2, "", false, true)));
        paintings.add(show(new BlockPos(2, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, style(3, 2, "", false, true).withTwoSided(true)));
        photograph("style_sticker_front", new Vec3(0.5, GROUND + 9, 5), 180, 0, List.of());
        photograph("style_sticker_behind", new Vec3(0.5, GROUND + 9, -6), 0, 0, paintings);
        command("fill -4 " + (GROUND + 6) + " -1 4 " + (GROUND + 12) + " -1 minecraft:stone_bricks");
    }

    /**
     * Take pictures of transparent backgrounds from both sides, and compare them with the other backgrounds
     */
    private void showOpenBacks() throws Exception {
        Artwork photo = upload("photo_00.jpg").artwork();
        Artwork alpha = upload("alpha.png").artwork();
        String wood = PaintingStyle.FRAMES.get(0);
        List<PaintingEntity> paintings = new ArrayList<>();

        // 1. The background must not move the image, which is easy to see from the side
        PaintingStyle filled = style(3, 3, wood, false, false).withAlignment(PaintingStyle.Alignment.FILL);
        for (String background : new String[]{PaintingStyle.WHITE, PaintingStyle.BLACK, PaintingStyle.TRANSPARENT, "minecraft:bookshelf"}) {
            paintings.add(show(new BlockPos(0, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, filled.withBackground(background)));
            photograph("background_" + background.replace("minecraft:", ""), new Vec3(2.5, GROUND + 9, 1), 125, 0, paintings);
        }

        // 2. On glass: covers the canvas, the same one visible from behind, two with empty space or transparent parts,
        // one that is not visible from behind, and one where the background hides the back side
        command("fill -14 " + (GROUND + 6) + " -1 14 " + (GROUND + 12) + " -1 minecraft:glass");
        PaintingStyle open = style(3, 2, wood, false, false).withBackground(PaintingStyle.TRANSPARENT);
        PaintingStyle visible = open.withTwoSided(true);
        PaintingStyle[] styles = {open, visible, visible.withSize(3, 3).withAlignment(PaintingStyle.Alignment.FILL), visible.withFrame("").withSize(3, 3),
                open.withSize(3, 3), visible.withBackground(PaintingStyle.WHITE)};
        for (int i = 0; i < styles.length; i++) {
            Artwork artwork = i == 3 || i == 4 ? alpha : photo;
            paintings.add(show(new BlockPos(-10 + i * 4, GROUND + 8, 0), Direction.SOUTH, Direction.UP, artwork, styles[i]));
        }
        photograph("open_back_front", new Vec3(0.5, GROUND + 9, 9), 180, 0, List.of());
        photograph("open_back_side", new Vec3(13, GROUND + 9, 2.5), 110, 0, List.of());
        photograph("open_back_behind", new Vec3(0.5, GROUND + 9, -10), 0, 0, List.of());
        photograph("open_back_behind_side", new Vec3(13, GROUND + 9, -3.5), 70, 0, paintings);
        command("fill -14 " + (GROUND + 6) + " -1 14 " + (GROUND + 12) + " -1 minecraft:stone_bricks");

        // 3. Above and below a layer of glass, both are seen from above and from below
        onServer(() -> {
            fillCeiling("minecraft:glass");
            return null;
        });
        paintings.add(show(new BlockPos(-2, GROUND + 5, 4), Direction.DOWN, Direction.NORTH, photo, visible));
        paintings.add(show(new BlockPos(2, GROUND + 7, 4), Direction.UP, Direction.NORTH, photo, visible));
        photograph("open_back_below", new Vec3(0.5, GROUND + 2.5, 4.5), 180, -90, List.of());
        photograph("open_back_above", new Vec3(0.5, GROUND + 11, 4.5), 180, 90, paintings);
        onServer(() -> {
            fillCeiling("minecraft:air");
            return null;
        });
    }

    /**
     * Click through the menus that change the look
     */
    private void showMenus() throws Exception {
        Artwork photo = upload("photo_00.jpg").artwork();
        PaintingEntity painting = show(new BlockPos(0, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, style(4, 2, PaintingStyle.FRAMES.get(0), false, false));
        PaintingEntity neighbor = show(new BlockPos(4, GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, style(2, 2, "", false, false));
        look(new Vec3(-1, GROUND + 8.5, 5), 180);
        onClient(() -> {
            PaintingClient.openMenu(clientPainting(painting));
            return null;
        });
        screenshot("gui_style_start");

        // 1. Go through the options as a player would do it. Turning a mirrored image clockwise counts backwards
        press("vividpaintings.gui.alignment.fit");
        press("vividpaintings.gui.alignment.stretch");
        press("vividpaintings.gui.mirror.none");
        press("vividpaintings.gui.rotation");
        for (int i = 0; i < 3; i++) {
            press("\u2190");
        }
        pause(1000);
        PaintingStyle style = painting.state().style();
        LOGGER.info("RESULT buttons of the style menu: {}", style.alignment() == PaintingStyle.Alignment.FILL && style.rotation() == 3
                && style.mirror() == PaintingStyle.Mirroring.HORIZONTAL && style.offsetX() == -3 ? "correct" : "WRONG " + style);
        screenshot("gui_style_changed");

        // 2. The neighbor is one block away from the normal position, so the painting has to stop there and hangs on the next block
        double start = painting.getX() - style.offsetX() / (double) PaintingStyle.STEPS;
        for (int i = 0; i < 25; i++) {
            press("\u2192");
            pause(100);
        }
        pause(1000);
        boolean free = onServer(() -> !painting.getBoundingBox().deflate(0.001).intersects(neighbor.getBoundingBox()));
        boolean same = onClient(() -> clientPainting(painting).state().equals(painting.state()));
        LOGGER.info("RESULT moving against a neighbor: {}, {} blocks, hangs on {}", free && same && painting.getX() == start + 1 &&
                painting.getPos().getX() == 1 ? "correct" : "WRONG", painting.getX() - start, painting.getPos());
        screenshot("gui_style_neighbor");

        // 3. Choose blocks
        press("vividpaintings.gui.frame");
        screenshot("gui_frame");
        typeText("red_st");
        pause(1000);
        screenshot("gui_frame_search");
        press("block.minecraft.red_stained_glass");
        press("vividpaintings.gui.back");
        press("vividpaintings.gui.background");
        press("vividpaintings.gui.black");
        pause(1000);
        screenshot("gui_background");
        press("vividpaintings.gui.back");
        style = painting.state().style();
        LOGGER.info("RESULT chosen blocks: {}", style.frame().equals("minecraft:red_stained_glass") && style.background().equals(PaintingStyle.BLACK)
                ? "correct" : "WRONG " + style);

        // 4. Blocks in front of it
        command("setblock 0 " + (GROUND + 8) + " 0 minecraft:glass");
        pause(1000);
        screenshot("gui_covered");
        command("setblock 0 " + (GROUND + 8) + " 0 minecraft:stone");
        pause(1000);
        screenshot("gui_hidden");
        command("setblock 0 " + (GROUND + 8) + " 0 minecraft:air");
        closeScreen();
        onServer(() -> {
            painting.discard();
            neighbor.discard();
            return null;
        });
    }

    /**
     * Move a painting over several blocks with the menu, faster than the server answers
     */
    private void moveAlongWall() throws Exception {
        PaintingEntity painting = show(new BlockPos(0, GROUND + 8, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK, style(3, 2, PaintingStyle.FRAMES.get(0), false, false));
        double start = painting.getX();
        look(new Vec3(2, GROUND + 8.5, 5), 180);
        onClient(() -> {
            PaintingClient.openMenu(clientPainting(painting));
            return null;
        });
        press("vividpaintings.gui.style");

        // 1. The painting must never jump back, although it gets another block several times
        onClient(() -> {
            seen.clear();
            watched = painting;
            return null;
        });
        for (int i = 0; i < 100; i++) {
            press("\u2192");
            pause(20);
        }
        pause(1000);
        watched = null;
        boolean forward = onClient(() -> seen.stream().sorted().toList().equals(seen));
        boolean same = onClient(() -> clientPainting(painting).state().equals(painting.state()) && clientPainting(painting).block().equals(painting.block()));
        LOGGER.info("RESULT moving over several blocks: {}, {} blocks, hangs on {}, seen at {} positions", painting.getX() == start + 100 / 16.0 &&
                painting.getPos().getX() == 6 && forward && same ? "correct" : "WRONG", painting.getX() - start, painting.getPos(), onClient(seen::size));
        screenshot("gui_style_moved");

        // 2. Line it up with the blocks again
        press("4, 0");
        pause(500);
        LOGGER.info("RESULT lining up: {}", painting.getX() == start + 6 && painting.state().style().offsetX() == 0 ? "correct" : "WRONG");

        // 3. The land of someone else begins after the next half block
        claimed = entity -> entity.blockPosition().getX() >= 7;
        for (int i = 0; i < 12; i++) {
            press("\u2192");
            pause(150);
        }
        pause(500);
        claimed = entity -> false;
        LOGGER.info("RESULT moving into protected land: {}", painting.blockPosition().getX() == 6 && painting.getX() > start + 6.4 ? "correct" : "WRONG");
        closeScreen();
        onServer(() -> {
            painting.discard();
            return null;
        });
    }

    /**
     * A painting that hides a chest must open it while sneaking, and its menu otherwise
     */
    private void useChestBehind() throws Exception {
        int y = GROUND + 1;
        command("setblock 0 " + y + " -1 minecraft:chest[facing=south]");
        // It hangs at the block on the left and covers the chest
        PaintingEntity painting = show(new BlockPos(-1, y, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK, style(3, 1, "", false, false));
        command("setblock 0 " + (y + 1) + " -1 minecraft:air");
        for (boolean sneaking : new boolean[]{true, false}) {
            look(new Vec3(0.5, GROUND + 1.62, 2), 180);
            onClient(() -> {
                client.player.getAbilities().flying = false;
                client.options.keyShift.setDown(sneaking);
                return null;
            });
            pause(500);
            boolean hit = onClient(() -> client.hitResult instanceof EntityHitResult result && result.getEntity() == clientPainting(painting));
            onClient(() -> {
                KeyMapping.click(client.options.keyUse.getDefaultKey());
                return null;
            });
            pause(700);
            String screen = onClient(() -> client.screen == null ? "nothing" : client.screen instanceof ContainerScreen ? "chest" : "menu");
            LOGGER.info("RESULT right click while {}: {}", sneaking ? "sneaking" : "standing",
                    hit && screen.equals(sneaking ? "chest" : "menu") ? "correct" : "WRONG, " + screen + ", painting hit: " + hit);
            onClient(() -> {
                client.options.keyShift.setDown(false);
                if (client.screen instanceof ContainerScreen) {
                    client.player.closeContainer();
                }
                client.setScreen(null);
                return null;
            });
        }
        onServer(() -> {
            painting.discard();
            return null;
        });
        command("fill 0 " + y + " -1 0 " + (y + 1) + " -1 minecraft:stone_bricks");
    }

    /**
     * Measure how much slower the search for entities gets because of big paintings
     */
    private void measureSearch() throws Exception {
        // 1. Many mobs in front of the wall, which has to be loaded completely
        look(new Vec3(0, GROUND + 11, 20), 180);
        List<Entity> mobs = new ArrayList<>();
        onServer(() -> {
            ServerLevel level = client.getSingleplayerServer().overworld();
            for (int i = 0; i < 400; i++) {
                Entity mob = EntityType.COW.create(level);
                mob.moveTo(-10 + i % 20, GROUND, 4 + i / 20, 0, 0);
                level.addFreshEntity(mob);
                mobs.add(mob);
            }
            return null;
        });
        List<PaintingEntity> paintings = new ArrayList<>();
        // The first round is only there to warm up, as Java gets faster after a while and the mobs still have to settle
        measureSearch(mobs, paintings, "warm-up");
        for (int count : new int[]{0, 1, 10, 50}) {
            // 2. Add paintings until there are enough. Their images are not important
            while (paintings.size() < count) {
                int i = paintings.size();
                paintings.add(show(new BlockPos(-35 + i % 10 * 7, GROUND + 3 + i / 10 * 6, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK, style(6, 5, "", false, false)));
            }
            measureSearch(mobs, paintings, "normal");
        }
        // 3. Once again without paintings, to see how much the results vary
        onServer(() -> {
            paintings.forEach(PaintingEntity::discard);
            paintings.clear();
            return null;
        });
        measureSearch(mobs, paintings, "again");
        onServer(() -> {
            mobs.forEach(Entity::discard);
            return null;
        });
    }

    /**
     * A helper function to search around each mob like the game does it when they push each other
     */
    private void measureSearch(List<Entity> mobs, List<PaintingEntity> paintings, String name) throws Exception {
        // The server calculates its average from the last 100 ticks
        pause(6000);
        double tick = onServer(() -> client.getSingleplayerServer().getAverageTickTimeNanos() / 1e6);
        long time = onServer(() -> {
            ServerLevel level = client.getSingleplayerServer().overworld();
            List<Long> rounds = new ArrayList<>();
            for (int round = 0; round < 1000; round++) {
                long start = System.nanoTime();
                for (Entity mob : mobs) {
                    level.getEntities(mob, mob.getBoundingBox());
                }
                rounds.add(System.nanoTime() - start);
            }
            rounds.sort(null);
            return rounds.get(rounds.size() / 2) / mobs.size();
        });
        LOGGER.info("RESULT {} mobs and {} big paintings ({}): {} ns per search, {} ms per tick", mobs.size(), paintings.size(), name, time, "%.2f".formatted(tick));
    }

    /**
     * Helper to add a painting to the world that already shows something
     */
    PaintingEntity show(BlockPos pos, Direction facing, Direction top, Artwork artwork, PaintingStyle style) throws Exception {
        return onServer(() -> {
            ServerLevel level = client.getSingleplayerServer().overworld();
            PaintingEntity painting = new PaintingEntity(level, pos, facing, top);
            painting.setState(painting.state().withArtwork(artwork).withStyle(style));
            if (!painting.survives() || !level.addFreshEntity(painting)) throw new IllegalStateException("Can not place a painting at " + pos);
            return painting;
        });
    }

    /**
     * Helper to take a picture, and to remove the given paintings afterwards
     */
    void photograph(String name, Vec3 eye, float yaw, float pitch, List<PaintingEntity> paintings) throws Exception {
        look(eye, yaw);
        onClient(() -> {
            client.player.setXRot(pitch);
            return null;
        });
        settle();
        screenshot(name);
        onServer(() -> {
            paintings.forEach(PaintingEntity::discard);
            return null;
        });
        if (!paintings.isEmpty()) {
            paintings.clear();
        }
    }

    void command(String command) throws Exception {
        onServer(() -> {
            MinecraftServer server = client.getSingleplayerServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            return null;
        });
    }

    /**
     * Create a flat world with a wall for the paintings
     */
    private void createWorld() throws Exception {
        // Paintings of the last test would be in the way
        if (client.getLevelSource().levelExists(WORLD)) {
            try (LevelStorageSource.LevelStorageAccess access = client.getLevelSource().createAccess(WORLD)) {
                access.deleteLevel();
            }
        }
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

    /**
     * Save the world and go back to the title screen
     */
    void leave() throws Exception {
        onClient(() -> {
            client.level.disconnect();
            client.disconnect(new GenericMessageScreen(Component.literal("Leaving")));
            client.setScreen(new TitleScreen());
            return null;
        });
    }

    /**
     * Load the world again, see `leave`
     */
    void join() throws Exception {
        onClient(() -> {
            client.createWorldOpenFlows().openWorld(WORLD, () -> {
            });
            return null;
        });
        waitUntil("world loaded again", () -> client.player != null && client.screen == null);
    }

    /**
     * Build a ceiling in front of the wall or remove it, has to be called on the server
     */
    void fillCeiling(String block) {
        MinecraftServer server = client.getSingleplayerServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "fill -8 " + (GROUND + 6) + " 0 8 " + (GROUND + 6) + " 8 " + block);
    }

    private static long countFiles(Path folder) throws IOException {
        try (Stream<Path> walk = Files.walk(folder)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    /**
     * Helper to create a style with the options that are used most often
     */
    static PaintingStyle style(int width, int height, String frame, boolean glowing, boolean flat) {
        return PaintingStyle.DEFAULT.withSize(width, height).withFrame(frame).withFlat(flat)
                .withGlow(glowing ? PaintingStyle.Glow.IMAGE : PaintingStyle.Glow.OFF);
    }

    /**
     * Let the server handle a packet as if the player sent it, has to be called on the server
     */
    void receive(Packet packet) {
        ServerPlayer player = client.getSingleplayerServer().getPlayerList().getPlayers().get(0);
        PaintingServer.get().receive(new GameUser(player), Protocol.encode(packet));
    }

    /**
     * Helper to upload an image without the menu, waits until it is finished
     */
    GalleryEntry upload(String file) throws Exception {
        CompletableFuture<GalleryEntry> result = new CompletableFuture<>();
        long start = System.nanoTime();
        onClient(() -> {
            Uploader.prepare(ImageSource.of(images.resolve(file).toString()), Compression.NONE, LIMITS, prepared -> {
                LOGGER.info("{} prepared after {} ms", file, (System.nanoTime() - start) / 1000000);
                Uploader.upload(prepared, prepared.source().name(), false, 3, 3, List.of(), new Uploader.Listener() {
                    @Override
                    public void uploaded(GalleryEntry entry) {
                        result.complete(entry);
                    }

                    /**
                     * Let the test fail
                     */
                    @Override
                    public void failed(String error) {
                        result.completeExceptionally(new IOException(file + ": " + error));
                    }
                });
            }, reason -> result.completeExceptionally(new IOException(file + ": " + reason.value())));
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    private PaintingEntity place(BlockPos pos) throws Exception {
        PaintingEntity painting = onServer(() -> {
            ServerLevel level = client.getSingleplayerServer().overworld();
            PaintingEntity created = new PaintingEntity(level, pos, Direction.SOUTH, Direction.UP);
            // Otherwise it can not glow
            created.setState(created.state().withData(created.state().data().withUpgrade(PaintingData.Upgrade.GLOWING)));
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

    PaintingEntity clientPainting(PaintingEntity painting) {
        return client.level == null ? null : (PaintingEntity) client.level.getEntity(painting.getId());
    }

    /**
     * Move the player to a position and let them look in a direction
     */
    void look(Vec3 eye, float yaw) throws Exception {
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
    void settle() throws Exception {
        settle(700);
    }

    void settle(long quietTime) throws Exception {
        pause(quietTime);
        long uploaded;
        do {
            uploaded = onClient(() -> ClientImages.get().tiles().uploadedTiles());
            pause(quietTime);
        } while (uploaded != onClient(() -> ClientImages.get().tiles().uploadedTiles()));
    }

    void measure(String name) throws Exception {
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

    /**
     * Save a picture of the whole window
     */
    void screenshot(String name) throws Exception {
        pause(200);
        onClient(() -> {
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                image.writeToFile(output.resolve(name + ".png"));
            }
            return null;
        });
    }

    /**
     * Helper to check whether a button is there and enabled
     */
    boolean hasButton(String key) {
        return findButton(key) != null;
    }

    /**
     * Search for a button
     * @param key A translation key, or the text itself
     * @return    the button if found, null if not
     */
    private AbstractButton findButton(String key) {
        if (client.screen == null) return null;
        String text = Component.translatable(key).getString();
        return client.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(button -> button.active && (button.getMessage().getString().equals(text) ||
                                                    button.getMessage().getContents() instanceof TranslatableContents label && label.getKey().equals(key)))
                .findFirst().orElse(null);
    }

    /**
     * Press a button as soon as it is there
     */
    void press(String key) throws Exception {
        waitUntil("button " + key, () -> hasButton(key));
        onClient(() -> {
            findButton(key).onPress();
            return null;
        });
    }

    /**
     * Type something into the only text box of the screen
     */
    void typeText(String text) throws Exception {
        onClient(() -> {
            for (var child : client.screen.children()) {
                if (child instanceof EditBox box) {
                    box.setValue(text);
                }
            }
            return null;
        });
    }

    /**
     * Go back to the game
     */
    void closeScreen() throws Exception {
        onClient(() -> {
            client.setScreen(null);
            return null;
        });
    }

    /**
     * Run something on the thread of the game and wait for the result
     */
    <T> T onClient(Callable<T> task) throws Exception {
        return CompletableFuture.supplyAsync(() -> call(task), client).get(60, TimeUnit.SECONDS);
    }

    /**
     * Run something on the thread of the server and wait for the result
     */
    <T> T onServer(Callable<T> task) throws Exception {
        return CompletableFuture.supplyAsync(() -> call(task), client.getSingleplayerServer()).get(60, TimeUnit.SECONDS);
    }

    private static <T> T call(Callable<T> task) {
        try {
            return task.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Helper to wait for some time
     */
    static void pause(long milliseconds) throws InterruptedException {
        Thread.sleep(milliseconds);
    }

    /**
     * Wait until something happens
     * @param what Describes it in the error message
     */
    void waitUntil(String what, BooleanSupplier condition) throws Exception {
        long end = System.currentTimeMillis() + 90000;
        while (!onClient(condition::getAsBoolean)) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("Timeout while waiting for: " + what);
            pause(50);
        }
    }
}
