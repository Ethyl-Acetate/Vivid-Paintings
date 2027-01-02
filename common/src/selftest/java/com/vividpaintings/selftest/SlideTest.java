// `SlideTest.java`: The part of the self-test that shows many slideshows at once, and controls them with redstone
package com.vividpaintings.selftest;

import com.vividpaintings.client.Compression;
import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.SlideMenu;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

final class SlideTest {
    // The number of pictures and of paintings
    private static final int COUNT = 50;

    // The translation keys of all buttons start with this
    private static final String GUI = "vividpaintings.gui.";

    private final SelfTest test;
    private final Minecraft client;
    private final List<Slide> photos = new ArrayList<>();

    // Everything below is only used by the thread of the game
    private final Set<PaintingEntity> visible = new HashSet<>(); // All paintings that already showed an image
    private final Map<PaintingEntity, Slide> last = new HashMap<>(); // What was visible in the previous frame
    private int emptyFrames;
    private int switches;

    /**
     * Constructor
     * @param test Runs everything that needs the game
     */
    SlideTest(SelfTest test) {
        this.test = test;
        this.client = test.client;
    }

    /**
     * Run all parts one after another, an empty wall is needed
     */
    void run() throws Exception {
        upload();
        useMenus();
        measure();
        useRedstone();
    }

    /**
     * Helper to write the result of a check to the log
     */
    private static void check(String name, boolean correct) {
        SelfTest.LOGGER.info("RESULT {}: {}", name, correct ? "correct" : "WRONG");
    }

    /**
     * Upload all pictures
     */
    private void upload() throws Exception {
        UploadBatch batch = new UploadBatch();
        test.onClient(() -> {
            batch.add(IntStream.range(0, COUNT).mapToObj(i -> ImageSource.of(test.images.resolve("photo_%02d.jpg".formatted(i)).toString())).toList());
            batch.start(SelfTest.LIMITS, Compression.NONE, false, List.of());
            return null;
        });
        test.waitUntil("uploads for the slideshows", () -> !batch.isRunning());
        batch.items().forEach(item -> photos.add(Slide.of(item.result())));
    }

    /**
     * Hang up a painting with the upgrade
     * @param first The number of its first picture
     * @param count The number of its pictures
     */
    private PaintingEntity hangUp(BlockPos pos, PaintingStyle style, int first, int count, Slideshow.Mode mode, int interval) throws Exception {
        PaintingEntity painting = test.show(pos, Direction.SOUTH, Direction.UP, Artwork.BLANK, style);
        change(painting, first, count, mode, interval);
        return painting;
    }

    /**
     * Helper to change the pictures of a painting, see `hangUp`
     */
    private void change(PaintingEntity painting, int first, int count, Slideshow.Mode mode, int interval) throws Exception {
        List<Slide> slides = IntStream.range(first, first + count).mapToObj(i -> photos.get(i % COUNT)).toList();
        test.onServer(() -> {
            PaintingData data = painting.state().data().withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, Slideshow.of(mode, interval));
            painting.setState(painting.state().withData(data));
            return null;
        });
    }

    /**
     * Helper to remove paintings
     */
    private void remove(List<PaintingEntity> paintings) throws Exception {
        test.onServer(() -> {
            paintings.forEach(PaintingEntity::discard);
            return null;
        });
    }

    /**
     * Click through the menus as a player would do it
     */
    private void useMenus() throws Exception {
        PaintingEntity painting = hangUp(new BlockPos(0, SelfTest.GROUND + 8, 0), SelfTest.style(5, 3, PaintingStyle.FRAMES.get(0), false, false),
                0, 3, Slideshow.Mode.TIMER, 40);
        test.look(painting.position().add(-1.5, 0, 5), 180);
        test.onClient(() -> {
            PaintingClient.openMenu(test.clientPainting(painting));
            return null;
        });
        SelfTest.pause(1000);
        test.screenshot("slides_style");
        test.press(GUI + "slides");
        SelfTest.pause(1000);
        test.screenshot("slides_menu");

        // 1. Add two more pictures, the gallery stays open
        test.press(GUI + "add_slides");
        test.waitUntil("gallery page", () -> PaintingClient.platform().menu() instanceof GalleryMenu menu && menu.content() != null);
        for (int i = 1; i <= 2; i++) {
            int expected = 3 + i;
            test.onClient(() -> {
                // The upper left corner of the grid is always a picture
                int gridWidth = Math.min(client.screen.width - 40, 480);
                return client.screen.mouseClicked((client.screen.width - gridWidth) / 2.0 + 10, 80, 0);
            });
            test.waitUntil("another slide", () -> painting.state().data().slideCount() == expected);
        }
        SelfTest.pause(1000);
        test.screenshot("slides_add");
        test.press(GUI + "back");

        // 2. Change the order and the mode
        test.press(GUI + "slide_mode.timer");
        test.press("\u2192");
        test.press("\u2192");
        test.press(GUI + "remove");
        test.waitUntil("changes of the slideshow", () -> painting.state().data().slideCount() == 4);
        SelfTest.pause(500);
        List<Slide> slides = painting.state().data().slides();
        check("slide menu", painting.state().data().slideshow().mode() == Slideshow.Mode.PULSE && PaintingClient.platform().menu() instanceof SlideMenu &&
                            slides.subList(0, 2).equals(photos.subList(1, 3)));
        test.press(GUI + "slide_mode.pulse");
        SelfTest.pause(500);
        test.screenshot("slides_menu_signal");
        test.closeScreen();
        remove(List.of(painting));
    }

    /**
     * Compare many slideshows with the same number of normal paintings
     */
    private void measure() throws Exception {
        // 1. Normal paintings
        test.look(new Vec3(0, SelfTest.GROUND + 11, 20), 180);
        List<PaintingEntity> wall = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            BlockPos pos = new BlockPos(-22 + i % 10 * 5, SelfTest.GROUND + 3 + i / 10 * 4, 0);
            wall.add(hangUp(pos, SelfTest.style(4, 3, PaintingStyle.FRAMES.get(i % 8), false, false), i, 1, Slideshow.Mode.TIMER, 1));
        }
        test.settle();
        test.measure("50 normal paintings");

        // 2. Download everything again while the images already change as fast as possible
        boolean[] cleared = new boolean[1];
        test.onClient(() -> {
            ClientImages.get().clearCache(size -> cleared[0] = true);
            return null;
        });
        test.waitUntil("empty cache", () -> cleared[0]);
        for (int i = 0; i < COUNT; i++) {
            change(wall.get(i), i, Slideshow.MAX_SLIDES, Slideshow.Mode.TIMER, 1);
        }
        test.eachFrame = () -> watch(wall);
        test.measure("50 fast slideshows while downloading");
        test.screenshot("slides_wall_loading");
        SelfTest.pause(10_000);
        test.measure("50 fast slideshows");
        test.screenshot("slides_wall");

        // 3. The normal speed
        for (int i = 0; i < COUNT; i++) {
            change(wall.get(i), i, Slideshow.MAX_SLIDES, Slideshow.Mode.TIMER, 40);
        }
        SelfTest.pause(2000);
        test.measure("50 slow slideshows");

        // 4. A big one up close, which needs most of its pixels
        remove(wall.subList(1, COUNT));
        PaintingEntity big = hangUp(new BlockPos(0, SelfTest.GROUND + 12, 0), SelfTest.style(16, 9, "", false, false), 0, Slideshow.MAX_SLIDES, Slideshow.Mode.TIMER, 20);
        test.look(big.position().add(0, 0, 6), 180);
        SelfTest.pause(20_000);
        test.measure("a big slideshow up close");
        test.screenshot("slides_big");
        test.eachFrame = null;
        int[] results = test.onClient(() -> new int[]{emptyFrames, switches});
        SelfTest.LOGGER.info("RESULT empty frames: {}, {} of them after {} changes", results[0] == 0 && results[1] > 500 ? "correct" : "WRONG", results[0], results[1]);
        remove(List.of(wall.get(0), big));
    }

    /**
     * Has to be called after each frame, counts how often a painting had an image before and is empty now
     */
    private void watch(List<PaintingEntity> paintings) {
        for (PaintingEntity painting : paintings) {
            PaintingEntity seen = test.clientPainting(painting);
            if (seen == null || seen.isRemoved()) continue;

            // 1. Check whether its coarsest tile is there, which covers the whole image
            Slide slide = seen.slides().visible(seen);
            ClientImages images = ClientImages.get();
            ClientImage image = images.use(slide.artwork());
            int top = Pyramid.topLevel(slide.artwork().width(), slide.artwork().height());
            boolean ready = image.finestLevel() >= 0 && images.tiles().want(image, top, 0, 0, 0, images.frame()).isReady();
            if (ready) {
                visible.add(seen);
            } else if (visible.contains(seen)) {
                emptyFrames++;
            }

            // 2. Count the changes, so we know that something happened at all
            if (!slide.equals(last.put(seen, slide))) {
                switches++;
            }
        }
    }

    /**
     * Use a lever, and check what the client shows
     */
    private void useRedstone() throws Exception {
        BlockPos pos = new BlockPos(0, SelfTest.GROUND + 8, 0);
        PaintingEntity painting = hangUp(pos, SelfTest.style(4, 3, "", false, false), 0, 4, Slideshow.Mode.PULSE, 20);
        test.look(painting.position().add(0, 0, 5), 180);
        test.settle();
        boolean correct = true;
        for (int i = 1; i <= 5; i++) {
            Slide expected = photos.get(i % 4);
            String lever = "setblock 0 " + pos.getY() + " -2 minecraft:lever[face=wall,facing=north,powered=";
            test.command(lever + "true]");
            long start = System.nanoTime();
            test.waitUntil("slide " + i, () -> {
                PaintingEntity seen = test.clientPainting(painting);
                return seen.slides().visible(seen).equals(expected);
            });
            SelfTest.LOGGER.info("RESULT time until the next slide: {} ms", (System.nanoTime() - start) / 1000000);
            test.command(lever + "false]");
            SelfTest.pause(300);
            correct &= painting.page() == i % 4;
        }
        check("slides with a lever", correct);
        test.screenshot("slides_redstone");
        test.command("setblock 0 " + pos.getY() + " -2 minecraft:air");
        remove(List.of(painting));
    }
}
