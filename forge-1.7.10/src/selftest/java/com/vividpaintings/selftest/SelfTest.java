// `SelfTest.java`: Hangs up a painting, uploads images to it and takes screenshots, all automatically
package com.vividpaintings.selftest;

import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.gui.MenuScreen;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.forge.VividPaintingsForge;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class SelfTest implements Runnable {
    private static final Logger LOGGER = LogManager.getLogger("SelfTest");

    // The name of the world
    private static final String WORLD = "selftest";

    // The longest time to wait for something, in milliseconds
    private static final long TIMEOUT = 30000;

    // The side of a block that looks to the south, as Minecraft counts them
    private static final int SOUTH = 3;

    // While this is set, interacting with paintings is forbidden, like with a mod that protects land
    static volatile boolean claimed;

    private final Minecraft client = Minecraft.getMinecraft();
    private final Path images = Path.of(System.getProperty("vividpaintings.images"));
    private final Path output = Path.of(System.getProperty("vividpaintings.output"));
    private final Queue<FutureTask<?>> serverActions = new ConcurrentLinkedQueue<>();

    /**
     * Run everything the test wants to do on the server, has to be called on the server thread
     */
    void runServerActions() {
        FutureTask<?> action;
        while ((action = serverActions.poll()) != null) {
            action.run();
        }
    }

    /**
     * Run all checks and close the game
     */
    @Override
    public void run() {
        try {
            Files.createDirectories(output);
            play();
            LOGGER.info("RESULT finished");
        } catch (Throwable e) {
            LOGGER.error("RESULT failed", e);
            try {
                screenshot("failed");
            } catch (Exception e1) {
                LOGGER.error("No screenshot", e1);
            }
        }
        client.shutdown();
    }

    private void play() throws Exception {
        openWorld();

        // 1. Use the item on a wall, as a player would do it
        onServer(() -> {
            ItemStack stack = new ItemStack(VividPaintingsForge.paintingItem());
            return stack.tryPlaceItemIntoWorld(player(), world(), 0, 8, -1, SOUTH, 0.5F, 0.5F, 1);
        });
        waitUntil("painting visible", () -> clientPainting() != null);
        LOGGER.info("RESULT painting placed");
        look(0.5, 8.5, 4, 180);
        pause(500);
        screenshot("blank");

        // 2. Upload an image with the menu
        onClient(() -> {
            PaintingClient.openMenu(clientPainting());
            return null;
        });
        pause(1000);
        screenshot("gui_gallery_empty");
        press("vividpaintings.gui.upload");
        onClient(() -> {
            ((UploadMenu) PaintingClient.platform().menu()).load(images.resolve("photo_00.jpg").toString());
            return null;
        });
        waitUntil("image prepared", () -> findButton("vividpaintings.gui.upload") != null);
        pause(1500);
        screenshot("gui_upload");
        press("vividpaintings.gui.upload");
        waitUntil("upload finished", () -> !clientPainting().state().artwork().isBlank());
        LOGGER.info("RESULT image uploaded");
        pause(1500);
        screenshot("gui_style");
        press("vividpaintings.gui.frame");
        pause(500);
        screenshot("gui_frame");
        press("vividpaintings.gui.back");

        // 3. Look at the painting in different ways
        edit(PaintingStyle.DEFAULT.withSize(7, 4).withFrame(PaintingStyle.FRAMES.get(0)));
        look(0.5, 8.5, 6, 180);
        settle();
        screenshot("painting");
        look(4.5, 9.5, 2, 130);
        settle();
        screenshot("painting_side");
        // Each of them uses something else that was added later, the last one has a transparent frame
        PaintingStyle[] styles = {
                PaintingStyle.DEFAULT.withSize(4, 4).withAlignment(PaintingStyle.Alignment.FILL).withRotation(1).withBackground(PaintingStyle.WHITE)
                        .withFrame("minecraft:leaves").withOffset(8, 4),
                PaintingStyle.DEFAULT.withSize(4, 4).withAlignment(PaintingStyle.Alignment.CROP).withMirror(PaintingStyle.Mirroring.HORIZONTAL)
                        .withFilter(PaintingStyle.Filter.SHARP),
                PaintingStyle.DEFAULT.withSize(4, 4).withAlignment(PaintingStyle.Alignment.FILL).withBackground("minecraft:bookshelf")
                        .withFrame("minecraft:red_stained_glass")
        };
        for (int i = 0; i < styles.length; i++) {
            edit(styles[i]);
            look(0.5, 8.5, 5, 180);
            settle();
            screenshot("look_" + i);
        }
        edit(PaintingStyle.DEFAULT.withSize(16, 9).withGlow(PaintingStyle.Glow.IMAGE));
        look(1, 9, 1.2, 180);
        settle();
        screenshot("close");

        // 4. Mods that protect land have to be respected
        for (boolean value : new boolean[]{true, false}) {
            claimed = value;
            edit(PaintingStyle.DEFAULT.withSize(3, 2));
            claimed = false;
            int width = onServer(() -> serverPainting().state().style().width());
            LOGGER.info("RESULT edit while {}: {}", value ? "protected" : "not protected", width == (value ? 16 : 3) ? "correct" : "WRONG");
        }

        // 5. Everything has to be there again after leaving and joining
        PaintingState before = onServer(() -> serverPainting().state());
        closeWorld();
        long memory = onClient(() -> ClientImages.get().tiles().videoMemory());
        LOGGER.info("RESULT video memory after leaving: {}", memory);
        openWorld();
        waitUntil("painting loaded", () -> clientPainting() != null);
        LOGGER.info("RESULT painting after loading: {}", onClient(() -> clientPainting().state().equals(before)) ? "correct" : "WRONG");
        look(0.5, 8.5, 4, 180);
        settle();
        screenshot("reloaded");

        // 6. Break it
        onClient(() -> {
            client.playerController.attackEntity(client.thePlayer, clientPainting());
            return null;
        });
        waitUntil("painting broken", () -> clientPainting() == null);
        LOGGER.info("RESULT painting broken");
    }

    /**
     * Let the server handle an edit as if the player sent it
     */
    private void edit(PaintingStyle style) throws Exception {
        onServer(() -> {
            PaintingServer.get().receive(new GameUser(player()),
                    Protocol.encode(new Packets.EditPainting(1, serverPainting().getEntityId(), Optional.empty(), style, false)));
            return null;
        });
        pause(500);
    }

    /**
     * Open the world, it is created if it does not exist yet
     */
    private void openWorld() throws Exception {
        boolean exists = client.getSaveLoader().canLoadWorld(WORLD);
        onClient(() -> {
            client.gameSettings.pauseOnLostFocus = false;
            WorldSettings settings = new WorldSettings(1, WorldSettings.GameType.CREATIVE, false, false, WorldType.FLAT);
            client.launchIntegratedServer(WORLD, WORLD, exists ? null : settings);
            return null;
        });
        waitUntil("world loaded", () -> client.thePlayer != null && client.theWorld != null);
        pause(1500);
        closeScreen();
        onServer(() -> {
            world().getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            world().getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            world().setWorldTime(6000);
            return null;
        });
        look(0.5, 8.5, 4, 180);

        // A wall for the painting
        onServer(() -> {
            for (int x = -12; x <= 12; x++) {
                for (int y = 4; y <= 20; y++) {
                    world().setBlock(x, y, -1, Blocks.stonebrick);
                }
            }
            return null;
        });
        onClient(() -> {
            client.gameSettings.hideGUI = true;
            return null;
        });
        pause(2000);
    }

    private void closeWorld() throws Exception {
        MinecraftServer server = MinecraftServer.getServer();
        onClient(() -> {
            client.theWorld.sendQuittingDisconnectingPacket();
            client.loadWorld((WorldClient) null);
            client.displayGuiScreen(new GuiMainMenu());
            return null;
        });
        waitUntil("world closed", () -> server.isServerStopped() && client.theWorld == null);
    }

    private PaintingEntity clientPainting() {
        return client.theWorld == null ? null : find(client.theWorld.loadedEntityList);
    }

    private static PaintingEntity serverPainting() {
        return find(world().loadedEntityList);
    }

    /**
     * Helper to search for our only painting
     * @return the painting, null if there is none
     */
    private static PaintingEntity find(List<?> entities) {
        for (Object entity : new ArrayList<>(entities)) {
            if (entity instanceof PaintingEntity painting && !painting.isDead) return painting;
        }
        return null;
    }

    /**
     * Move the eyes of the player
     */
    private void look(double x, double y, double z, float yaw) throws Exception {
        closeScreen();
        onServer(() -> {
            player().playerNetServerHandler.setPlayerLocation(x, y - player().getEyeHeight(), z, yaw, 0);
            // The client stops flying as soon as the player touches the ground, so start again each time
            player().capabilities.isFlying = true;
            player().sendPlayerAbilities();
            return null;
        });
        pause(500);
    }

    private void closeScreen() throws Exception {
        onClient(() -> {
            client.displayGuiScreen(new EmptyScreen());
            return null;
        });
    }

    /**
     * Wait until no more tiles are loading
     */
    private void settle() throws Exception {
        long uploaded;
        pause(700);
        do {
            uploaded = onClient(() -> ClientImages.get().tiles().uploadedTiles());
            pause(700);
        } while (uploaded != onClient(() -> ClientImages.get().tiles().uploadedTiles()));
    }

    /**
     * Search for a button of the current menu that can be pressed
     * @return the button if found, null if not
     */
    private GuiButton findButton(String key) {
        if (!(client.currentScreen instanceof MenuScreen screen)) return null;

        for (Object button : buttons(screen)) {
            if (((GuiButton) button).enabled && ((GuiButton) button).displayString.equals(I18n.format(key))) return (GuiButton) button;
        }
        return null;
    }

    /**
     * A helper function to get the buttons of a menu, which are not public
     */
    private static List<?> buttons(MenuScreen screen) {
        // The second name is the one outside of the development environment
        return ReflectionHelper.getPrivateValue(GuiScreen.class, screen, "buttonList", "field_146292_n");
    }

    /**
     * Click on a button with the same method the game calls for the mouse
     */
    private void press(String key) throws Exception {
        waitUntil("button " + key, () -> findButton(key) != null);
        onClient(() -> {
            GuiButton button = findButton(key);
            Method method = ReflectionHelper.findMethod(GuiScreen.class, client.currentScreen, new String[]{"mouseClicked", "func_73864_a"},
                    int.class, int.class, int.class);
            method.invoke(client.currentScreen, button.xPosition + 5, button.yPosition + 5, 0);
            return null;
        });
    }

    private void screenshot(String name) throws Exception {
        pause(200);
        onClient(() -> ScreenShotHelper.saveScreenshot(client.mcDataDir, name + ".png", client.displayWidth, client.displayHeight, client.getFramebuffer()));
        Files.move(new File(client.mcDataDir, "screenshots/" + name + ".png").toPath(), output.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
    }

    private <T> T onServer(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        serverActions.add(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private <T> T onClient(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        client.func_152344_a(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static void pause(long milliseconds) throws InterruptedException {
        Thread.sleep(milliseconds);
    }

    private void waitUntil(String what, Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + TIMEOUT;
        while (!onClient(condition)) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("Timeout while waiting for: " + what);
            pause(50);
        }
    }

    private static WorldServer world() {
        return MinecraftServer.getServer().worldServerForDimension(0);
    }

    private static EntityPlayerMP player() {
        return (EntityPlayerMP) world().playerEntities.get(0);
    }
}
