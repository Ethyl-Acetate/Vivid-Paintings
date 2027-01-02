// `ControlTest.java`: Uses the wand, clicks through slideshows, and checks the preview, the colors, the tooltip and preset images
package com.vividpaintings.selftest;

import com.vividpaintings.Content;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.gui.CropMenu;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.MuteMenu;
import com.vividpaintings.client.gui.SlideMenu;
import com.vividpaintings.client.gui.StyleMenu;
import com.vividpaintings.client.gui.WandMenu;
import com.vividpaintings.client.render.PaintingGhost;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.entity.WandItem;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.CropWindow;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class ControlTest {
    // The translation keys of all buttons start with this
    private static final String GUI = "vividpaintings.gui.";

    // The height of the eyes of someone who stands on the ground
    private static final double EYE = SelfTest.GROUND + 1.62;

    // The name of the image that a modpack brings with it
    private static final String PRESET = "Preset picture";

    // The settings of paintings where they are not important
    private static final Slideshow TIMER = Slideshow.of(Slideshow.Mode.TIMER, 40);

    private final SelfTest test;
    private final Minecraft client;
    private Artwork photo;
    private Artwork alpha; // Has transparent parts
    private final List<Slide> slides = new ArrayList<>();

    /**
     * Constructor
     * @param test Runs everything that needs the game
     */
    ControlTest(SelfTest test) {
        this.test = test;
        this.client = test.client;
    }

    /**
     * Run all parts one after another, an empty wall is needed
     */
    void run() throws Exception {
        for (int i = 0; i < 4; i++) {
            slides.add(Slide.of(test.upload("photo_%02d.jpg".formatted(40 + i))));
        }
        photo = slides.getFirst().artwork();
        alpha = test.upload("alpha.png").artwork();
        // The preview and the messages above the hotbar are a part of it
        setGui(true);
        useWand();
        scale();
        useStylePages();
        turnPages();
        showTooltips();
        placePaintings();
        setGui(false);
        showColors();
        showTranslucent();
        usePresets();
    }

    /**
     * Helper to write the result of a check to the log
     */
    private static void check(String name, boolean correct) {
        SelfTest.LOGGER.info("RESULT {}: {}", name, correct ? "correct" : "WRONG");
    }

    /**
     * Helper to show or to hide everything in front of the world
     */
    private void setGui(boolean visible) throws Exception {
        test.onClient(() -> {
            client.options.hideGui = !visible;
            return null;
        });
    }

    /**
     * Helper to look somewhere, the player can stand on the ground or fly
     * @param pitch Above 0 to look down
     */
    private void look(Vec3 eye, float yaw, float pitch, boolean flying) throws Exception {
        test.look(eye, yaw);
        test.onClient(() -> {
            client.player.getAbilities().flying = flying;
            client.player.setXRot(pitch);
            return null;
        });
        SelfTest.pause(200);
    }

    /**
     * Helper to press or release the key for sneaking
     */
    private void sneak(boolean sneaking) throws Exception {
        test.onClient(() -> {
            client.options.keyShift.setDown(sneaking);
            return null;
        });
        test.waitUntil("sneaking " + sneaking, () -> client.player.isShiftKeyDown() == sneaking);
        // The server has to know it as well
        SelfTest.pause(200);
    }

    /**
     * Turn the mouse wheel by one step, this goes the same way as a real one
     * @param steps Above 0 to turn it up
     * @return      what the item in the hand remembers right after it
     */
    private Wand scroll(double steps) throws Exception {
        return test.onClient(() -> {
            // Normally only the window can call it
            Method method = MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
            method.setAccessible(true);
            method.invoke(client.mouseHandler, client.getWindow().getWindow(), 0.0, steps);
            return WandItem.dataOf(client.player.getMainHandItem());
        });
    }

    /**
     * Helper to get what the wand in the hand of the player remembers
     */
    private Wand wand(boolean server) throws Exception {
        if (!server) return test.onClient(() -> WandItem.dataOf(client.player.getMainHandItem()));
        return test.onServer(() -> WandItem.dataOf(player().getMainHandItem()));
    }

    /**
     * Get the player, has to be called on the server
     */
    private ServerPlayer player() {
        return client.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
    }

    /**
     * Turn the wheel until the wand has a certain mode
     */
    private void switchTo(Wand.Mode mode) throws Exception {
        sneak(true);
        for (int i = 0; i < Wand.Mode.values().length && wand(false).mode() != mode; i++) {
            scroll(-1);
        }
        sneak(false);
        check("server knows the mode " + mode, wand(true).mode() == mode);
    }

    /**
     * Helper to remove a painting
     */
    private void remove(PaintingEntity painting) throws Exception {
        test.onServer(() -> {
            painting.discard();
            return null;
        });
    }

    /**
     * Helper to change the content of a painting
     */
    private void change(PaintingEntity painting, PaintingData data) throws Exception {
        test.onServer(() -> {
            painting.setState(painting.state().withData(data));
            return null;
        });
        SelfTest.pause(200);
    }

    /**
     * Switch through all modes with the wheel and with the menu, then lock a painting and open its menu
     */
    private void useWand() throws Exception {
        PaintingEntity painting = test.show(new BlockPos(0, SelfTest.GROUND + 1, 0), Direction.SOUTH, Direction.UP, photo,
                SelfTest.style(3, 2, PaintingStyle.FRAMES.get(0), false, false));
        Wand remembered = Wand.DEFAULT.withMode(Wand.Mode.FRAME).withBlock("minecraft:gold_block").withCopied(painting.state().data().asItem(true));
        ItemStack stack = new ItemStack(Content.wandItem());
        WandItem.setData(stack, remembered);
        test.hold(stack);
        look(painting.position().add(0, 0, 3).with(Direction.Axis.Y, EYE), 180, 0, false);

        // 1. The wheel while sneaking, in both directions
        int slot = test.onClient(() -> client.player.getInventory().selected);
        Wand.Mode[] modes = Wand.Mode.values();
        sneak(true);
        for (int direction : new int[]{-1, 1}) {
            boolean correct = true;
            for (int i = 1; i <= modes.length; i++) {
                // The server answers in between, but this must not bring an older mode back
                Wand.Mode expected = remembered.mode().next(-direction * i);
                correct &= scroll(direction).equals(remembered.withMode(expected));
                SelfTest.pause(30);
                if (direction < 0 && i == 1) {
                    SelfTest.pause(300);
                    test.screenshot("control_wheel");
                }
            }
            check("mouse wheel in direction " + direction, correct && test.onClient(() -> client.player.getInventory().selected) == slot);
        }
        scroll(-1);
        SelfTest.pause(300);
        check("mode on the server", wand(true).equals(remembered.withMode(remembered.mode().next(1))));
        // Right after switching, the server replaces the wand for another reason. This one must not get the chosen mode
        scroll(-1);
        SelfTest.pause(200);
        Wand other = Wand.DEFAULT.withMode(Wand.Mode.SCALE);
        test.onServer(() -> {
            ItemStack replaced = new ItemStack(Content.wandItem());
            WandItem.setData(replaced, other);
            player().setItemInHand(InteractionHand.MAIN_HAND, replaced);
            return null;
        });
        SelfTest.pause(500);
        check("another wand keeps its mode", wand(true).equals(other) && wand(false).equals(other));
        sneak(false);
        test.hold(stack);

        // 2. Without sneaking, and without a wand in the hand, it still selects another slot
        scroll(-1);
        boolean moved = test.onClient(() -> client.player.getInventory().selected) == (slot + 1) % 9;
        sneak(true);
        scroll(1);
        scroll(1);
        boolean back = test.onClient(() -> client.player.getInventory().selected) == slot;
        // The last step already has the wand in the hand again, so the next one would change its mode
        check("mouse wheel of the hotbar", moved && back);

        // 3. The menu
        look(new Vec3(0.5, EYE, 6), 0, -20, false);
        test.click(client.options.keyUse);
        test.waitUntil("menu of the wand", () -> PaintingClient.platform().menu() instanceof WandMenu);
        sneak(false);
        test.screenshot("control_wand_menu");
        test.press("vividpaintings.wand.lock");
        SelfTest.pause(300);
        check("menu of the wand", wand(true).equals(remembered.withMode(Wand.Mode.LOCK)) && test.onClient(() -> client.screen == null));

        // 4. Lock the painting, then it can not be edited anymore
        look(painting.position().add(0, 0, 3).with(Direction.Axis.Y, EYE), 180, 0, false);
        test.click(client.options.keyUse);
        SelfTest.pause(300);
        check("locking with the wand", painting.state().data().locked());
        test.screenshot("control_locked");
        openMute();
        check("locked painting can not be edited from the other menu", !test.onClient(() -> test.hasButton(GUI + "edit_painting")));
        test.screenshot("control_mute_locked");
        test.closeScreen();
        switchTo(Wand.Mode.EDIT);
        test.click(client.options.keyUse);
        SelfTest.pause(500);
        check("locked painting does not open its menu", test.onClient(() -> client.screen == null));

        // 5. Unlock it, now both ways lead to the menu
        switchTo(Wand.Mode.LOCK);
        test.click(client.options.keyUse);
        SelfTest.pause(300);
        check("unlocking with the wand", !painting.state().data().locked());
        switchTo(Wand.Mode.EDIT);
        test.click(client.options.keyUse);
        test.waitUntil("menu opened by the wand", () -> PaintingClient.platform().menu() instanceof StyleMenu);
        test.closeScreen();
        openMute();
        test.press(GUI + "edit_painting");
        test.waitUntil("menu opened by the other menu", () -> PaintingClient.platform().menu() instanceof StyleMenu);
        test.closeScreen();
        remove(painting);
    }

    /**
     * Press the key that opens the menu for muting
     */
    private void openMute() throws Exception {
        test.click(GameClient.MUTE_KEY);
        test.waitUntil("menu for muting", () -> PaintingClient.platform().menu() instanceof MuteMenu);
    }

    /**
     * Drag the right edge of a painting with the wand, and then its lower left corner
     */
    private void scale() throws Exception {
        PaintingEntity painting = test.show(new BlockPos(0, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo,
                SelfTest.style(3, 2, PaintingStyle.FRAMES.get(0), false, false).withAlignment(PaintingStyle.Alignment.CROP));
        ItemStack stack = new ItemStack(Content.wandItem());
        WandItem.setData(stack, Wand.DEFAULT.withMode(Wand.Mode.SCALE));
        test.hold(stack);
        AABB before = painting.getBoundingBox();
        Vec3 eye = painting.position().add(0, 0, 3);

        // 1. One block to the right
        drag(eye, new Vec3(before.maxX - 0.1, painting.getY(), before.maxZ), new Vec3(before.maxX + 0.95, painting.getY(), before.maxZ));
        AABB wider = painting.getBoundingBox();
        check("scaling an edge", painting.state().style().width() == 4 && painting.state().style().height() == 2 &&
                                 Math.abs(wider.minX - before.minX) < 0.001 && wider.minY == before.minY);
        test.screenshot("control_scaled");

        // 2. Two blocks to the left and one down
        drag(eye, new Vec3(wider.minX + 0.1, wider.minY + 0.1, wider.maxZ), new Vec3(wider.minX - 1.95, wider.minY - 0.95, wider.maxZ));
        AABB bigger = painting.getBoundingBox();
        check("scaling a corner", painting.state().style().width() == 6 && painting.state().style().height() == 3 &&
                                  Math.abs(bigger.maxX - wider.maxX) < 0.001 && Math.abs(bigger.maxY - wider.maxY) < 0.001);
        remove(painting);
    }

    /**
     * Helper to press the right mouse button, to look from one point to another, and to release it
     */
    private void drag(Vec3 eye, Vec3 from, Vec3 to) throws Exception {
        float[] start = angles(eye, from);
        float[] end = angles(eye, to);
        look(eye, start[0], start[1], true);
        test.onClient(() -> {
            client.options.keyUse.setDown(true);
            return null;
        });
        test.click(client.options.keyUse);
        test.waitUntil("grabbing with the wand", () -> client.player.isUsingItem());
        for (int i = 1; i <= 20; i++) {
            float part = i / 20F;
            test.onClient(() -> {
                client.player.setYRot(start[0] + (end[0] - start[0]) * part);
                client.player.setXRot(start[1] + (end[1] - start[1]) * part);
                return null;
            });
            SelfTest.pause(40);
        }
        SelfTest.pause(300);
        test.onClient(() -> {
            client.options.keyUse.setDown(false);
            return null;
        });
        SelfTest.pause(300);
    }

    /**
     * Helper to get the yaw and the pitch for looking at a point north of the player
     */
    private static float[] angles(Vec3 eye, Vec3 point) {
        Vec3 way = point.subtract(eye);
        return new float[]{(float) Math.toDegrees(Math.atan2(way.x, -way.z)) + 180, (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()))};
    }

    /**
     * Use the pages for the crop window and the colors, and lock the painting there
     */
    private void useStylePages() throws Exception {
        PaintingEntity painting = test.show(new BlockPos(1, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo,
                SelfTest.style(4, 4, PaintingStyle.FRAMES.get(0), false, false).withAlignment(PaintingStyle.Alignment.CROP));
        test.hold(ItemStack.EMPTY);
        look(painting.position().add(-2, 0, 5), 180, 0, true);
        test.click(client.options.keyUse);
        test.waitUntil("style menu", () -> PaintingClient.platform().menu() instanceof StyleMenu);
        test.settle();
        test.screenshot("control_style");

        // 1. Zoom with the wheel and drag the window to the upper left corner
        test.press(GUI + "crop");
        test.waitUntil("crop page", () -> PaintingClient.platform().menu() instanceof CropMenu);
        test.onClient(() -> {
            // The image is above the slider, and it is as wide as the menu
            double x = 93;
            double y = 20 + Math.min(170, client.screen.height - 94) / 2.0;
            for (int i = 0; i < 5; i++) {
                client.screen.mouseScrolled(x, y, 0, 1);
            }
            client.screen.mouseClicked(x, y, 0);
            client.screen.mouseDragged(x - 200, y - 200, 0, -200, -200);
            client.screen.mouseReleased(x - 200, y - 200, 0);
            return null;
        });
        SelfTest.pause(700);
        test.screenshot("control_crop");
        CropWindow window = painting.state().style().window();
        check("crop window", window.zoom() == 200 && window.x() < CropWindow.EDGE / 2 && window.y() < CropWindow.EDGE / 2);
        test.press(GUI + "back");

        // 2. The first slider changes the brightness, the second one the opacity
        test.press(GUI + "coloring");
        test.onClient(() -> {
            List<AbstractSliderButton> sliders = client.screen.children().stream().filter(AbstractSliderButton.class::isInstance)
                    .map(AbstractSliderButton.class::cast).toList();
            for (AbstractSliderButton slider : sliders) {
                client.screen.mouseClicked(slider.getX() + slider.getWidth() * 0.6, slider.getY() + 5, 0);
                client.screen.mouseReleased(slider.getX() + slider.getWidth() * 0.6, slider.getY() + 5, 0);
            }
            return null;
        });
        SelfTest.pause(700);
        test.screenshot("control_coloring");
        Coloring coloring = painting.state().style().coloring();
        check("sliders for the colors", Math.abs(coloring.brightness() - 60) <= 2 && Math.abs(coloring.opacity() - 64) <= 2);
        test.press(GUI + "back");

        // 3. The button for the lock closes the menu, and a click does not open it again
        test.press(GUI + "lock");
        SelfTest.pause(500);
        boolean locked = painting.state().data().locked() && test.onClient(() -> client.screen == null);
        test.click(client.options.keyUse);
        SelfTest.pause(500);
        check("locking in the menu", locked && test.onClient(() -> client.screen == null));
        remove(painting);
    }

    /**
     * Click through a slideshow with an empty hand
     */
    private void turnPages() throws Exception {
        PaintingEntity painting = test.show(new BlockPos(1, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo, SelfTest.style(4, 3, "", false, false));
        PaintingData data = painting.state().data().withUpgrade(PaintingData.Upgrade.SLIDESHOW);
        change(painting, data.withSlides(slides, Slideshow.of(Slideshow.Mode.STILL, 20)));
        look(painting.position().add(-2, 0, 4), 180, 0, true);
        test.settle();

        // 1. Each click shows the next image, also on the client
        boolean correct = true;
        for (int i = 1; i <= 5; i++) {
            Slide expected = slides.get(i % 4);
            test.click(client.options.keyUse);
            test.waitUntil("page " + i, () -> {
                PaintingEntity seen = test.clientPainting(painting);
                return seen.slides().visible(seen).equals(expected);
            });
            correct &= painting.page() == i % 4 && test.onClient(() -> client.screen == null);
            SelfTest.pause(400);
        }
        check("turning pages", correct);

        // 2. A random order with a timer, client and server must always show the same
        change(painting, data.withSlides(slides, Slideshow.of(Slideshow.Mode.TIMER, 10).withShuffle(true)));
        int different = 0;
        for (int i = 0; i < 20; i++) {
            Slide client = test.onClient(() -> test.clientPainting(painting).slides().visible(test.clientPainting(painting)));
            Slide server = test.onServer(() -> painting.state().data().slides().get(painting.page()));
            different += client.equals(server) ? 0 : 1;
            SelfTest.pause(130);
        }
        SelfTest.LOGGER.info("RESULT random order: {}, {} of 20 looks were different", different <= 6 ? "correct" : "WRONG", different);

        // 3. The menu is still available
        openMute();
        test.press(GUI + "edit_painting");
        test.press(GUI + "slides");
        test.waitUntil("slideshow menu", () -> PaintingClient.platform().menu() instanceof SlideMenu);
        SelfTest.pause(700);
        test.screenshot("control_slides");
        test.closeScreen();

        // 4. Without the permission to turn pages a click opens the menu again
        change(painting, data.withSlides(slides, Slideshow.of(Slideshow.Mode.STILL, 20).withClickable(false)));
        test.click(client.options.keyUse);
        test.waitUntil("menu instead of the next page", () -> PaintingClient.platform().menu() instanceof StyleMenu);
        test.closeScreen();
        remove(painting);
    }

    /**
     * Show the tooltips of a single image, a slideshow, a muted image and an old item without a name
     */
    private void showTooltips() throws Exception {
        PaintingData slideshow = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW);
        Slide muted = slides.get(3);
        Slide unnamed = new Slide(slides.get(1).artwork(), Slide.NOBODY, "", "");
        List<ItemStack> items = new ArrayList<>();
        for (PaintingData data : List.of(
                PaintingData.DEFAULT.withSlides(slides.subList(0, 1), TIMER),
                slideshow.withSlides(slides, TIMER),
                PaintingData.DEFAULT.withSlides(List.of(unnamed), TIMER),
                PaintingData.DEFAULT.withSlides(List.of(muted), TIMER))) {
            items.add(PaintingItem.stackOf(data));
        }
        test.onClient(() -> {
            MuteList.get().setImage(muted.artwork().hash(), "Muted", true);
            client.setScreen(new SelfTest.ItemScreen(items));
            return null;
        });
        test.settle();
        test.screenshot("control_tooltips");
        test.onClient(() -> {
            MuteList.get().setImage(muted.artwork().hash(), "Muted", false);
            return null;
        });
        test.closeScreen();
    }

    /**
     * Compare the preview with the painting after it was placed
     */
    private void placePaintings() throws Exception {
        PaintingData data = PaintingData.DEFAULT.withSlides(slides.subList(0, 1), TIMER)
                .withStyle(SelfTest.style(4, 3, PaintingStyle.FRAMES.get(0), false, false).withOffset(3, 0));
        test.hold(PaintingItem.stackOf(data));
        int y = SelfTest.GROUND + 8;

        // 1. In the middle of the wall, and next to another painting, where it has to move to the side
        place("on the wall", new Vec3(0.5, y + 0.5, 4), 180, 0, true);
        PaintingEntity neighbor = test.show(new BlockPos(3, y, 0), Direction.SOUTH, Direction.UP, slides.get(1).artwork(), SelfTest.style(2, 3, "", false, false));
        place("next to another painting", new Vec3(0.5, y + 0.5, 4), 180, 0, true);

        // 2. An image the player does not want to see, only its shape is visible
        test.onClient(() -> {
            MuteList.get().setImage(photo.hash(), "Muted", true);
            return null;
        });
        place("with a muted image", new Vec3(-9.5, y + 0.5, 4), 180, 0, true);
        test.onClient(() -> {
            MuteList.get().setImage(photo.hash(), "Muted", false);
            return null;
        });
        remove(neighbor);

        // 3. On the floor and on the ceiling, from different directions
        place("on the floor", new Vec3(0.5, EYE + 1, 7), 180, 50, true);
        place("on the floor from the side", new Vec3(-3.5, EYE + 1, 5), 270, 50, true);
        test.onServer(() -> {
            test.fillCeiling("minecraft:stone_bricks");
            return null;
        });
        place("on the ceiling", new Vec3(0.5, EYE + 1, 7), 180, -50, true);
        test.onServer(() -> {
            test.fillCeiling("minecraft:air");
            return null;
        });

        // 4. Between two high paintings there is not enough space
        List<PaintingEntity> pillars = new ArrayList<>();
        for (int x : new int[]{-1, 1}) {
            pillars.add(test.show(new BlockPos(x, y, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK, SelfTest.style(1, 13, "", false, false)));
        }
        place("without enough space", new Vec3(0.5, y + 0.5, 4), 180, 0, false);
        for (PaintingEntity pillar : pillars) {
            remove(pillar);
        }

        // 5. Other items show nothing, and a painting without an image does not either
        look(new Vec3(0.5, y + 0.5, 4), 180, 0, true);
        for (ItemStack stack : List.of(new ItemStack(Content.paintingItem()), new ItemStack(Content.wandItem()), ItemStack.EMPTY)) {
            test.hold(stack);
            SelfTest.pause(200);
            check("no preview for " + stack.getHoverName().getString(), test.onClient(PaintingGhost::visible) == null);
        }
    }

    /**
     * Look somewhere, compare the preview with the real painting, and remove it again
     * @param possible Whether there is enough space
     */
    private void place(String name, Vec3 eye, float yaw, float pitch, boolean possible) throws Exception {
        look(eye, yaw, pitch, true);
        test.settle();
        PaintingEntity ghost = test.onClient(PaintingGhost::visible);
        test.screenshot("control_preview_" + name.replace(' ', '_'));
        List<PaintingEntity> before = test.onServer(this::paintings);
        test.click(client.options.keyUse);
        SelfTest.pause(500);
        List<PaintingEntity> after = new ArrayList<>(test.onServer(this::paintings));
        after.removeAll(before);
        test.screenshot("control_placed_" + name.replace(' ', '_'));
        boolean correct = possible ? ghost != null && after.size() == 1 : ghost == null && after.isEmpty();
        if (correct && possible) {
            // The owner is only known after placing it
            PaintingEntity placed = after.getFirst();
            PaintingState expected = ghost.state();
            correct = placed.getBoundingBox().equals(ghost.getBoundingBox()) && placed.block().equals(ghost.block()) &&
                      placed.state().withData(expected.data()).equals(expected) && placed.state().style().equals(expected.style());
        }
        check("preview " + name, correct);
        for (PaintingEntity painting : after) {
            remove(painting);
        }
        SelfTest.pause(300);
    }

    /**
     * Get all paintings near the wall, has to be called on the server
     */
    private List<PaintingEntity> paintings() {
        return List.copyOf(client.getSingleplayerServer().overworld().getEntitiesOfClass(PaintingEntity.class,
                new AABB(-40, SelfTest.GROUND - 1, -2, 40, SelfTest.GROUND + 40, 20)));
    }

    /**
     * Take pictures of different colors and crop windows, they must not change the frame and the background
     */
    private void showColors() throws Exception {
        test.hold(ItemStack.EMPTY);
        PaintingStyle base = SelfTest.style(3, 3, PaintingStyle.FRAMES.get(0), false, false);
        PaintingStyle filled = base.withAlignment(PaintingStyle.Alignment.FILL).withBackground("minecraft:bookshelf");
        PaintingStyle cropped = base.withAlignment(PaintingStyle.Alignment.CROP);
        Coloring normal = Coloring.DEFAULT;
        // The window is in the upper left quarter of the image
        CropWindow corner = CropWindow.DEFAULT.withZoom(250).withCenter(0.25, 0.25);
        PaintingStyle[] styles = {
                filled, filled.withColoring(normal.withBrightness(50)), filled.withColoring(normal.withBrightness(0)),
                filled.withColoring(normal.withTint(0xFF4040)), filled.withColoring(normal.withTint(0x4060FF)), filled.withColoring(normal.withOpacity(50)),
                filled.withColoring(new Coloring(70, 0x40FF40, 40)), filled.withColoring(normal.withOpacity(50)).withBackground(PaintingStyle.TRANSPARENT),
                filled.withColoring(normal.withOpacity(50)).withBackground(PaintingStyle.WHITE), base.withFlat(true).withColoring(normal.withOpacity(50)),
                filled.withColoring(normal.withOpacity(10)), filled.withColoring(normal.withBrightness(50)).withGlow(PaintingStyle.Glow.IMAGE),
                cropped, cropped.withWindow(corner), cropped.withWindow(corner).withRotation(1), cropped.withWindow(corner).withRotation(2),
                cropped.withWindow(corner).withMirror(PaintingStyle.Mirroring.HORIZONTAL), cropped.withWindow(corner).withMirror(PaintingStyle.Mirroring.VERTICAL)};
        List<PaintingEntity> paintings = new ArrayList<>();
        for (int i = 0; i < styles.length; i++) {
            paintings.add(test.show(new BlockPos(-10 + i % 6 * 4, SelfTest.GROUND + 12 - i / 6 * 4, 0), Direction.SOUTH, Direction.UP, photo, styles[i]));
        }
        test.photograph("control_colors", new Vec3(0.5, SelfTest.GROUND + 8.5, 11), 180, 0, paintings);
    }

    /**
     * Take pictures of half transparent paintings in front of glass, behind glass and behind water
     */
    private void showTranslucent() throws Exception {
        int y = SelfTest.GROUND + 8;
        // 1. The left half of the wall is made of stained glass with something bright behind it
        test.command("fill -12 " + (y - 3) + " -1 -1 " + (y + 4) + " -1 minecraft:light_blue_stained_glass");
        test.command("fill -12 " + (y - 3) + " -4 -1 " + (y + 4) + " -4 minecraft:gold_block");
        // There is water behind the first painting
        test.command("fill -13 " + (y - 4) + " -3 -8 " + (y + 4) + " -2 minecraft:glass");
        test.command("fill -12 " + (y - 3) + " -3 -9 " + (y + 4) + " -2 minecraft:water");
        // 2. In front of the right half is glass, and water between glass
        test.command("fill 1 " + (y - 3) + " 2 5 " + (y + 4) + " 2 minecraft:red_stained_glass");
        test.command("fill 7 " + (y - 3) + " 2 12 " + (y + 4) + " 4 minecraft:glass");
        test.command("fill 8 " + (y - 2) + " 3 11 " + (y + 4) + " 3 minecraft:water");
        Coloring half = Coloring.DEFAULT.withOpacity(50);
        PaintingStyle open = SelfTest.style(3, 2, PaintingStyle.FRAMES.get(0), false, false).withBackground(PaintingStyle.TRANSPARENT);
        PaintingStyle[] styles = {open.withColoring(half), open.withFlat(true).withFrame("").withColoring(half), open.withSize(3, 3).withAlignment(PaintingStyle.Alignment.FILL),
                open.withColoring(half), open.withColoring(half)};
        int[] columns = {-10, -6, -2, 3, 9};
        List<PaintingEntity> paintings = new ArrayList<>();
        for (int i = 0; i < styles.length; i++) {
            paintings.add(test.show(new BlockPos(columns[i], y, 0), Direction.SOUTH, Direction.UP, i == 2 ? alpha : photo, styles[i]));
        }

        // 3. The normal graphics, and the best ones, which sort everything on their own
        GraphicsStatus previous = test.onClient(() -> client.options.graphicsMode().get());
        for (GraphicsStatus graphics : new GraphicsStatus[]{GraphicsStatus.FANCY, GraphicsStatus.FABULOUS}) {
            test.onClient(() -> {
                client.options.graphicsMode().set(graphics);
                client.levelRenderer.allChanged();
                return null;
            });
            SelfTest.pause(1500);
            String name = "control_translucent_" + graphics.name().toLowerCase(Locale.ROOT);
            test.photograph(name, new Vec3(0.5, y + 1, 10), 180, 0, List.of());
            test.photograph(name + "_side", new Vec3(-13, y + 1, 4), 230, 0, List.of());
            test.photograph(name + "_water_in_front", new Vec3(9.5, y + 1, 8), 180, 0, List.of());
            test.photograph(name + "_water_behind", new Vec3(-7.5, y + 1, 5), 180, 0, List.of());
        }
        test.onClient(() -> {
            client.options.graphicsMode().set(previous);
            client.levelRenderer.allChanged();
            return null;
        });
        test.onServer(() -> {
            paintings.forEach(PaintingEntity::discard);
            return null;
        });
        test.command("fill -13 " + (y - 4) + " -4 12 " + (y + 4) + " -2 minecraft:air");
        test.command("fill -12 " + (y - 3) + " 2 12 " + (y + 4) + " 4 minecraft:air");
        test.command("fill -12 " + (y - 3) + " -1 12 " + (y + 4) + " -1 minecraft:stone_bricks");
    }

    /**
     * Put an image into the folder of a modpack, and check what is still there after loading the world again
     */
    private void usePresets() throws Exception {
        // 1. A painting with everything that is new, the world has to remember all of it
        PaintingEntity painting = test.show(new BlockPos(0, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, photo,
                SelfTest.style(3, 3, "", false, false).withAlignment(PaintingStyle.Alignment.CROP)
                        .withColoring(new Coloring(80, 0xFFD000, 70)).withWindow(CropWindow.DEFAULT.withZoom(150).withCenter(0.4, 0.4)));
        change(painting, painting.state().data().withUpgrade(PaintingData.Upgrade.SLIDESHOW)
                .withSlides(slides, Slideshow.of(Slideshow.Mode.STILL, 20).withShuffle(true)).withLocked(true));
        test.onServer(() -> painting.showPage(2));
        PaintingState state = painting.state();
        UUID id = painting.getUUID();

        // 2. The file is only found when the world is loaded
        Path folder = client.gameDirectory.toPath().resolve("vividpaintings").resolve("presets").resolve("selftest");
        Path file = folder.resolve(PRESET + ".jpg");
        Files.createDirectories(folder);
        Files.copy(test.images.resolve("photo_49.jpg"), file, StandardCopyOption.REPLACE_EXISTING);
        try {
            test.leave();
            test.join();
            test.waitUntil("preset image", () -> presets() == 1);
            PaintingEntity loaded = test.onServer(() -> (PaintingEntity) client.getSingleplayerServer().overworld().getEntity(id));
            check("painting after loading the world", loaded != null && loaded.state().equals(state) && loaded.page() == 2);
            test.onClient(() -> {
                PaintingClient.platform().open(new GalleryMenu(test.clientPainting(loaded)));
                return null;
            });
            test.waitUntil("gallery page", () -> PaintingClient.platform().menu() instanceof GalleryMenu menu && menu.content() != null);
            test.typeText("preset");
            SelfTest.pause(1000);
            test.settle();
            test.screenshot("control_preset");
            test.closeScreen();

            // 3. A moderator deletes it, then it must not come back
            test.onServer(() -> {
                GalleryEntry entry = PaintingServer.get().gallery().all().stream().filter(GalleryEntry::isPreset).findFirst().orElseThrow();
                test.receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.DELETE));
                return null;
            });
            test.leave();
            test.join();
            SelfTest.pause(3000);
            check("deleted preset image stays away", presets() == 0);
            remove(test.onServer(() -> (PaintingEntity) client.getSingleplayerServer().overworld().getEntity(id)));
        } finally {
            // Other parts of the test would find it as well
            Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
        }
    }

    /**
     * Helper to count the images that belong to the server
     */
    private static long presets() {
        PaintingServer server = PaintingServer.get();
        return server == null ? 0 : server.gallery().all().stream().filter(GalleryEntry::isPreset).count();
    }
}
