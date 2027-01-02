// `MenuLayoutTest.java`: Tests that all widgets fit on the screen without covering each other, also on the smallest one
package com.vividpaintings.client.gui;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.ClientPlatform;
import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.TestClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.ImageReport;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuLayoutTest {
    // The first one is the smallest screen of Minecraft
    static final int[][] SCREENS = {{320, 240}, {427, 240}, {480, 270}, {640, 360}, {1920, 1080}};

    // What the server accepts
    static final ImageLimits LIMITS = new ImageLimits(8192, 50_000_000, 1 << 26);

    // Large numbers need more space
    static final Quota QUOTA = new Quota(1999, 8_500_000_000L, 2000, 8192);

    /**
     * Check the menu that is open
     */
    static void check(TestClient client, int width, int height) {
        List<TestHost.Widget> widgets = client.host().widgets();
        for (TestHost.Widget a : widgets) {
            assertTrue(a.x >= 0 && a.y >= 0 && a.x + a.width <= width && a.y + a.height <= height, a + " is not on the screen");
            for (TestHost.Widget b : widgets) {
                boolean apart = a == b || a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y;
                assertTrue(apart, a + " covers " + b);
            }
        }
        client.host().draw();
    }

    /**
     * Helper to create a picture of the gallery
     */
    static GalleryEntry entry(int number, List<String> tags) {
        Artwork artwork = new Artwork(Hash.of(new byte[number + 1]), "", 300, 200, false);
        return new GalleryEntry(new UUID(0, number), artwork, "picture " + number, new UUID(7, number), "Bob", false, number % 2 == 1, 3, 2, tags, number, 10, 0, "");
    }

    /**
     * Open all menus of the gallery with different screen sizes
     */
    @Test
    void galleryMenusFit(@TempDir Path directory) {
        List<String> tags = new ArrayList<>();
        for (int i = 0; i < Packets.GalleryPage.MAX_TAGS; i++) {
            tags.add("tag " + i);
        }
        List<GalleryEntry> entries = new ArrayList<>();
        for (int i = 0; i < Packets.GalleryPage.SIZE; i++) {
            entries.add(entry(i, tags.subList(0, GalleryEntry.MAX_TAGS)));
        }
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            ClientPainting painting = new TestClient.Painting(entries.get(0).artwork());

            // 1. Look through the gallery
            GalleryMenu gallery = new GalleryMenu(painting);
            client.open(gallery);
            check(client, screen[0], screen[1]);
            gallery.show(new Packets.GalleryPage(entries, Collections.singletonList(entries.get(3).id()), tags, 1, 3, true, true, true, 12, LIMITS, QUOTA));
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains("\u2605"));
            assertTrue(client.host().draw().contains("vividpaintings.gui.pending"));

            // 2. Choose a tag, there are several pages of them
            client.host().find("all_tags").click();
            for (int i = 0; i < 20; i++) {
                client.menu().scroll(1);
                check(client, screen[0], screen[1]);
            }
            client.host().widgets().stream().filter(widget -> widget.label.equals("tag 199")).findFirst().orElseThrow(AssertionError::new).click();
            assertNotNull(client.host().find("tag"));
            GalleryMenu.reset();

            // 3. All menus of a single picture
            EntryMenu entryMenu = new EntryMenu(painting, entries.get(0), false, true, true);
            client.open(entryMenu);
            check(client, screen[0], screen[1]);
            client.host().find("action.delete").click();
            check(client, screen[0], screen[1]);
            assertTrue(client.host().find("action.ban").enabled());
            client.host().find("cancel").click();
            client.host().find("edit_info").click();
            check(client, screen[0], screen[1]);
            client.host().find("cancel").click();
            assertEquals(entryMenu, client.menu());

            // 4. Players who can not change it can report it
            client.open(new EntryMenu(painting, entries.get(1), false, false, false));
            check(client, screen[0], screen[1]);
            assertFalse(client.host().find("action.delete").enabled());
            client.host().find("report").click();
            assertInstanceOf(ReportMenu.class, client.menu());
            client.close();
        }
    }

    /**
     * Helper to create a painting that shows a picture
     */
    private static ClientPainting painting(Artwork artwork, PaintingStyle style, PaintingData.Upgrade... upgrades) {
        PaintingData data = PaintingData.DEFAULT.withArtwork(artwork).withStyle(style);
        for (PaintingData.Upgrade upgrade : upgrades) {
            data = data.withUpgrade(upgrade);
        }
        return new TestClient.Painting(new TestClient.Painting(Artwork.BLANK).state().withData(data));
    }

    /**
     * Open the menu of a painting, its upgrades are shown in the corner
     */
    @Test
    void styleMenuFits(@TempDir Path directory) {
        Artwork artwork = entry(0, Collections.emptyList()).artwork();
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);

            // 1. Blank paintings need a picture first, all others start with their look
            PaintingClient.openMenu(new TestClient.Painting(Artwork.BLANK));
            assertInstanceOf(GalleryMenu.class, client.menu());
            PaintingClient.openMenu(painting(artwork, PaintingStyle.DEFAULT));
            assertInstanceOf(StyleMenu.class, client.menu());
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().stream().noneMatch(text -> text.startsWith("minecraft:")));

            // 2. All upgrades, the last one is next to the right edge
            PaintingClient.openMenu(painting(artwork, PaintingStyle.DEFAULT, PaintingData.Upgrade.values()));
            check(client, screen[0], screen[1]);
            List<String> texts = client.host().draw();
            assertTrue(texts.containsAll(Arrays.asList("minecraft:iron_ingot", "minecraft:glowstone_dust", "minecraft:redstone_torch")));
            assertFalse(texts.contains("vividpaintings.gui.upgrade.slideshow"));
            assertTrue(client.host().draw(StyleMenu.PANEL - StyleMenu.MARGIN - 9, 9).contains("vividpaintings.gui.upgrade.slideshow"));
            assertTrue(client.host().draw(StyleMenu.PANEL - StyleMenu.MARGIN - 45, 9).contains("vividpaintings.gui.upgrade.sturdy"));

            // 3. The back side can only be visible if nothing is behind the image
            assertFalse(client.host().find("two_sided").enabled());
            for (PaintingStyle style : new PaintingStyle[]{PaintingStyle.DEFAULT.withFlat(true), PaintingStyle.DEFAULT.withBackground(PaintingStyle.TRANSPARENT)}) {
                PaintingClient.openMenu(painting(artwork, style));
                assertTrue(client.host().find("two_sided").enabled());
            }
            client.close();
        }
    }

    /**
     * Helper to hang up a slideshow
     */
    static TestClient.Painting slideshow(int count) {
        List<Slide> slides = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            slides.add(Slide.of(entry(i, Collections.emptyList())));
        }
        PaintingData data = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, Slideshow.of(Slideshow.Mode.TIMER, 100));
        return new TestClient.Painting(PaintingState.DEFAULT.withData(data));
    }

    /**
     * Helper to get the numbers of the images that the server knows, see `entry`
     */
    private static List<Integer> numbers(TestClient.Painting painting) {
        return painting.state().data().slides().stream().map(slide -> (int) slide.uploader().getLeastSignificantBits()).toList();
    }

    /**
     * Helper to click on one of the images in the menu
     */
    private static void select(TestClient client, String number) {
        client.host().widgets().stream().filter(widget -> widget.label.equals(number)).findFirst().orElseThrow(AssertionError::new).click();
    }

    /**
     * Change a slideshow and wait until the server did it
     */
    @Test
    void slideMenuFits(@TempDir Path directory) {
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);

            // 1. It needs the upgrade and a first image
            PaintingClient.openMenu(painting(entry(0, Collections.emptyList()).artwork(), PaintingStyle.DEFAULT));
            assertFalse(client.host().find("slides").enabled());
            client.open(new StyleMenu(new StyleEditor(painting(Artwork.BLANK, PaintingStyle.DEFAULT, PaintingData.Upgrade.SLIDESHOW))));
            assertFalse(client.host().find("slides").enabled());

            // 2. The maximum number of images
            TestClient.Painting painting = slideshow(Slideshow.MAX_SLIDES);
            client.hangUp(painting);
            PaintingClient.openMenu(painting);
            client.host().find("slides").click();
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains("16 / 16"));
            assertFalse(client.host().find("add_slides").enabled());

            // 3. Move and remove some of them
            select(client, "3");
            client.host().widgets().stream().filter(widget -> widget.label.equals("\u2190")).findFirst().orElseThrow(AssertionError::new).click();
            client.waitFor(() -> numbers(painting).subList(0, 4).equals(List.of(0, 2, 1, 3)));
            client.host().find("remove").click();
            client.waitFor(() -> numbers(painting).subList(0, 4).equals(List.of(0, 1, 3, 4)));
            assertEquals(Slideshow.MAX_SLIDES - 1, painting.state().data().slideCount());

            // 4. The interval is only important for the timer, and the server limits it
            client.host().find("slide_seconds").slide(0);
            client.waitFor(() -> painting.state().data().slideshow().interval() == painting.fastestSlides);
            client.host().find("slide_mode.timer").click();
            assertFalse(client.host().find("slide_seconds").enabled());
            client.host().find("slide_mode.pulse").click();
            client.waitFor(() -> painting.state().data().slideshow().mode() == Slideshow.Mode.SIGNAL);
            check(client, screen[0], screen[1]);

            // 5. One image always stays
            select(client, "0");
            for (int i = painting.state().data().slideCount(); i > 1; i--) {
                client.host().find("remove").click();
                check(client, screen[0], screen[1]);
            }
            assertFalse(client.host().find("remove").enabled());
            client.host().find("back").click();
            assertInstanceOf(StyleMenu.class, client.menu());
            client.waitFor(() -> painting.state().data().slideCount() == 1);
            client.close();
        }
    }

    /**
     * Choose several pictures in the gallery, every menu on the way still has to know what they are for
     */
    @Test
    void slidesAreAddedFromTheGallery(@TempDir Path directory) {
        TestClient client = new TestClient(directory, 640, 360);
        for (int i = 0; i < 6; i++) {
            client.server().gallery().put(entry(i, List.of("tag")).withPending(false));
        }
        TestClient.Painting painting = slideshow(Slideshow.MAX_SLIDES - 3);
        client.hangUp(painting);
        List<Slide> before = painting.state().data().slides();
        PaintingClient.openMenu(painting);
        client.host().find("slides").click();
        client.host().find("add_slides").click();
        GalleryMenu gallery = assertInstanceOf(GalleryMenu.class, client.menu());
        client.waitFor(() -> gallery.content() != null);
        assertTrue(client.host().draw().contains("vividpaintings.gui.choose_slides"));

        // 1. With a click, the gallery stays open
        GalleryEntry first = gallery.content().entries().get(0);
        assertTrue(gallery.click(90, 75, true));
        assertEquals(gallery, client.menu());
        client.waitFor(() -> painting.state().data().slideCount() == before.size() + 1);

        // 2. With the menu of a picture, after looking at another one
        client.open(new MuteMenu(painting, true));
        client.open(gallery);
        gallery.click(90, 75, false);
        client.host().find("use").click();
        assertInstanceOf(GalleryMenu.class, client.menu());
        client.waitFor(() -> painting.state().data().slideCount() == before.size() + 2);

        // 3. Filter by a tag, then the last one goes back to the list
        client.waitFor(() -> client.host().find("all_tags").enabled());
        client.host().find("all_tags").click();
        client.host().widgets().stream().filter(widget -> widget.label.equals("tag")).findFirst().orElseThrow(AssertionError::new).click();
        GalleryMenu filtered = assertInstanceOf(GalleryMenu.class, client.menu());
        client.waitFor(() -> filtered.content() != null);
        filtered.click(90, 75, true);
        assertInstanceOf(SlideMenu.class, client.menu());
        client.waitFor(() -> painting.state().data().slideCount() == Slideshow.MAX_SLIDES);
        assertEquals(before, painting.state().data().slides().subList(0, before.size()));
        assertEquals(Collections.nCopies(3, Slide.of(first)), painting.state().data().slides().subList(before.size(), Slideshow.MAX_SLIDES));
        assertEquals(before.get(0).artwork(), painting.state().artwork());

        // 4. Now the gallery has its normal meaning again
        client.host().find("back").click();
        client.host().find("gallery").click();
        assertTrue(client.host().draw().contains("vividpaintings.gui.gallery"));
        assertNotNull(client.host().find("style"));
        GalleryMenu.reset();
        client.close();
    }

    /**
     * Choosing a picture uses the size that the uploader suggests, but the size of the same picture must not change
     */
    @Test
    void sameImageKeepsItsSize(@TempDir Path directory) {
        TestClient client = new TestClient(directory, 640, 360);
        GalleryEntry shown = entry(0, Collections.emptyList());
        GalleryEntry other = entry(1, Collections.emptyList());
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(6, 4);

        // 1. The same image, but the player can also have chosen a new size while uploading it again
        StyleEditor editor = new StyleEditor(painting(shown.artwork(), style));
        editor.use(shown, false);
        assertEquals(style, editor.style());
        editor.use(shown, true);
        assertEquals(style.withSize(3, 2), editor.style());

        // 2. Another image, or the first one
        editor = new StyleEditor(painting(shown.artwork(), style));
        editor.use(other, false);
        assertEquals(style.withSize(3, 2), editor.style());
        editor = new StyleEditor(new TestClient.Painting(Artwork.BLANK));
        editor.use(shown, false);
        assertEquals(3, editor.style().width());

        // 3. A size that does not depend on the image always stays
        PaintingStyle stretched = style.withAlignment(PaintingStyle.Alignment.STRETCH);
        editor = new StyleEditor(painting(shown.artwork(), stretched));
        editor.use(other, false);
        assertEquals(stretched, editor.style());
        client.close();
    }

    /**
     * Mute things in all possible ways and take it back
     */
    @Test
    void muteMenuFits(@TempDir Path directory) {
        MuteList list = MuteList.get();
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            GalleryEntry entry = entry(5, Collections.emptyList());
            TestClient.Painting blank = new TestClient.Painting(Artwork.BLANK);
            ClientPainting painting = new TestClient.Painting(blank.state().withData(blank.state().data().withPicture(entry)));

            // 1. Without a painting
            client.open(new MuteMenu(null, false));
            client.work();
            check(client, screen[0], screen[1]);

            // 2. The image and its uploader
            client.open(new MuteMenu(painting, true));
            client.host().find("mute_image").click();
            client.host().find("mute_uploader").click();
            check(client, screen[0], screen[1]);
            assertTrue(list.isMuted(entry) && list.hasImage(entry.artwork()) && list.hasUploader(entry.owner()));

            // 3. A long list, remove the last entry until nothing is left
            for (int i = 10; i < 60; i++) {
                list.setImage(entry(i, Collections.emptyList()).artwork().hash(), "picture " + i, true);
            }
            client.menu().scroll(1);
            while (client.host().find("unmute") != null) {
                client.menu().scroll(7);
                check(client, screen[0], screen[1]);
                client.host().find("unmute").click();
            }
            assertTrue(list.images().isEmpty() && list.uploaders().isEmpty());

            // 4. The modes
            client.host().find("mute_mode.listed").click();
            assertEquals(MuteList.Mode.OTHERS, list.mode());
            client.host().find("mute_mode.others").click();
            client.host().find("mute_mode.all").click();
            assertEquals(MuteList.Mode.LISTED, list.mode());
            client.close();
        }
    }

    /**
     * Write a report, the picture of this test does not exist on the server
     */
    @Test
    void reportMenuFits(@TempDir Path directory) {
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            GalleryEntry entry = entry(5, Collections.emptyList());
            EntryMenu parent = new EntryMenu(painting(entry.artwork(), PaintingStyle.DEFAULT), entry, false, false, false);
            ReportMenu menu = new ReportMenu(parent, painting(entry.artwork(), PaintingStyle.DEFAULT), entry);
            client.open(menu);
            check(client, screen[0], screen[1]);

            // 1. There has to be a reason
            assertFalse(client.host().find("report_send").enabled());
            client.host().find("report_example").type("  ");
            assertFalse(client.host().find("report_send").enabled());
            client.host().find("report_example").type("not nice");
            client.host().find("report_send").click();
            assertFalse(client.host().find("report_send").enabled());

            // 2. The player can try again after an error
            client.waitFor(() -> client.host().find("report_send").enabled());
            assertTrue(client.host().draw().contains("vividpaintings.error.picture_gone"));
            check(client, screen[0], screen[1]);

            // 3. After a success there is nothing left to do
            menu.show(new Packets.ReportResult(""));
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains("vividpaintings.gui.report_sent"));
            client.host().find("back").click();
            assertEquals(parent, client.menu());
            client.close();
        }
    }

    /**
     * Open all tabs of the review menu
     */
    @Test
    void reviewMenuFits(@TempDir Path directory) {
        List<ImageReport> reports = new ArrayList<>();
        List<BannedImage> banned = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            reports.add(new ImageReport(new UUID(8, i), "Player" + i, "reason " + i, i));
        }
        for (int i = 0; i < Packets.ReviewPage.BANNED_SIZE; i++) {
            banned.add(new BannedImage(Hash.of(new byte[i]), i == 0 ? "" : "image " + i, new UUID(7, i), "Bob", "Server", i, ""));
        }
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            ReviewMenu menu = new ReviewMenu(null);
            client.open(menu);
            check(client, screen[0], screen[1]);

            // 1. A new picture, it can not be approved before the original was visible
            Packets.ReviewPage.Tab pending = Packets.ReviewPage.Tab.PENDING;
            menu.show(new Packets.ReviewPage(pending, 0, 3, 3, 1, true, Optional.of(entry(5, Collections.emptyList())), Optional.empty(), Collections.emptyList(), Collections.emptyList()));
            check(client, screen[0], screen[1]);
            assertFalse(client.host().find("action.approve").enabled());
            client.host().find("action.ban").click();
            check(client, screen[0], screen[1]);
            assertNotNull(client.host().find("action.ban.confirm"));
            menu.show(new Packets.ReviewPage(pending, 0, 1, 0, 1, false, Optional.empty(), Optional.empty(), Collections.emptyList(), Collections.emptyList()));
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains("vividpaintings.gui.review.empty.pending"));

            // 2. Many reports about the same picture
            client.host().find("review.reported").click();
            menu.show(new Packets.ReviewPage(Packets.ReviewPage.Tab.REPORTED, 0, 1, 0, 1, false, Optional.of(entry(4, Collections.emptyList())),
                    Optional.empty(), reports, Collections.emptyList()));
            for (int i = 0; i < 12; i++) {
                menu.scroll(1);
                check(client, screen[0], screen[1]);
            }
            assertTrue(client.host().find("action.dismiss").enabled());
            assertFalse(client.host().find("action.delete").enabled());

            // 3. A page that arrives too late must not be shown in the wrong tab
            client.host().find("review.banned").click();
            menu.show(new Packets.ReviewPage(pending, 0, 1, 0, 1, true, Optional.empty(), Optional.empty(), Collections.emptyList(), Collections.emptyList()));
            assertNull(menu.content());
            menu.show(new Packets.ReviewPage(Packets.ReviewPage.Tab.BANNED, 0, 2, 0, 1, true, Optional.empty(), Optional.empty(), Collections.emptyList(), banned));
            check(client, screen[0], screen[1]);
            assertTrue(client.host().find("unban").enabled());
            client.host().find("done").click();
            assertNull(client.menu());
            client.close();
        }
    }

    /**
     * The preview of an upload can show something harmless, so moderators have to see the original before they approve it
     */
    @Test
    void originalIsNeededForApproval(@TempDir Path directory) throws Exception {
        TestClient client = new TestClient(directory, 640, 360);
        Config.server().reviewUploads = true;
        try {
            // 1. A normal player uploads an image that is big enough for a preview
            int[] pixels = new int[1500 * 900];
            Arrays.fill(pixels, 0xFF336699);
            Path file = Files.write(directory.resolve("image.png"), ImageCodec.encodePng(new PixelBuffer(1500, 900, pixels)));
            UploadMenu upload = new UploadMenu(new TestClient.Painting(Artwork.BLANK), LIMITS);
            client.open(upload);
            upload.load(Collections.nCopies(2, ImageSource.of(file.toString())));
            client.host().find("upload_all").click();
            client.waitFor(() -> client.server().gallery().pending().size() > 0 && !upload.batch().isRunning());

            // 2. The original only loads while the menu shows it
            client.setLevel(2);
            ReviewMenu menu = new ReviewMenu(null);
            client.open(menu);
            client.waitFor(() -> menu.content() != null);
            client.host().draw();
            assertFalse(client.host().find("action.approve").enabled());
            client.waitFor(() -> {
                boolean loading = client.host().draw().contains("vividpaintings.gui.loading");
                assertEquals(!loading, client.host().find("action.approve").enabled());
                return !loading;
            });

            // 3. The preview alone is not enough
            Artwork artwork = menu.content().entry().orElseThrow(AssertionError::new).artwork();
            ClientImages.get().gone(artwork.hash());
            assertTrue(client.host().draw().contains("vividpaintings.error.original_missing"));
            assertFalse(client.host().find("action.approve").enabled());
            ClientImages.get().available(artwork.hash());
            client.waitFor(() -> {
                client.host().draw();
                return client.host().find("action.approve").enabled();
            });

            // 4. Approve it, then the next one is shown
            int before = client.server().gallery().pending().size();
            client.host().find("action.approve").click();
            client.waitFor(() -> client.server().gallery().pending().size() == before - 1);
        } finally {
            Config.server().reviewUploads = false;
            client.close();
        }
    }

    /**
     * Change settings on this computer and on the server
     */
    @Test
    void configMenuFits(@TempDir Path directory) {
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            try {
                // 1. The own settings, nothing changes until they are saved
                client.open(new ConfigMenu(() -> client.open(null)));
                check(client, screen[0], screen[1]);
                TestHost.Widget box = textBox(client, "videoMemoryMegabytes");
                box.type("12");
                assertFalse(client.host().find("save").enabled());
                box.type("1024");
                assertEquals(512, Config.client().videoMemoryMegabytes);
                client.host().find("save").click();
                assertEquals(1024, Config.client().videoMemoryMegabytes);
                assertNull(client.menu());

                // 2. Normal players can not change the server
                client.open(new ConfigMenu(() -> client.open(null)));
                client.host().find("config.server").click();
                assertTrue(client.host().draw().contains("vividpaintings.gui.loading"));
                client.waitFor(() -> client.host().draw().contains("vividpaintings.error.config_forbidden"));
                check(client, screen[0], screen[1]);
                client.close();

                // 3. Operators can, all rows are reachable and fit
                TestClient operator = new TestClient(directory.resolve("operator" + screen[0]), screen[0], screen[1]);
                operator.setLevel(2);
                operator.open(new ConfigMenu(() -> operator.open(null)));
                operator.host().find("config.server").click();
                operator.waitFor(() -> textBox(operator, "maxImageSide") != null);
                textBox(operator, "maxImageSide").type("4096");
                for (int i = 0; i < ConfigOption.SERVER.size(); i++) {
                    operator.menu().scroll(1);
                    check(operator, screen[0], screen[1]);
                }
                TestHost.Widget last = operator.host().widgets().stream().filter(widget -> widget.onSlide != null).reduce((a, b) -> b).orElseThrow(AssertionError::new);
                last.slide(3);
                operator.host().find("save").click();
                operator.waitFor(() -> Config.server().configurePermissionLevel == 3);
                assertEquals(4096, Config.server().maxImageSide);

                // 4. Outside of a world the settings are used for singleplayer, other servers can not be changed
                operator.setConnection(ClientPlatform.Connection.UNSUPPORTED);
                operator.open(new ConfigMenu(() -> operator.open(null)));
                operator.host().find("config.server").click();
                assertTrue(operator.host().draw().contains("vividpaintings.gui.config_unsupported"));
                operator.setConnection(ClientPlatform.Connection.NONE);
                operator.host().rebuild();
                textBox(operator, "maxImageSide").type("2048");
                operator.host().find("save").click();
                assertEquals(2048, Config.server().maxImageSide);
                operator.close();
            } finally {
                resetConfig();
            }
        }
    }

    /**
     * Helper to find the text box of a setting
     */
    private static TestHost.Widget textBox(TestClient client, String option) {
        return client.host().widgets().stream().filter(widget -> widget.onType != null && widget.label.equals("vividpaintings.config." + option))
                .findFirst().orElse(null);
    }

    /**
     * Helper to undo everything for the next test
     */
    private static void resetConfig() {
        Map<ConfigOption, Object> values = new HashMap<>();
        ConfigOption.SERVER.forEach(option -> values.put(option, option.fallback()));
        ConfigOption.CLIENT.forEach(option -> values.put(option, option.fallback()));
        Config.change(values);
    }

    /**
     * Open the upload menu in all its states
     */
    @Test
    void uploadMenuFits(@TempDir Path directory) throws Exception {
        int[] pixels = new int[300 * 200];
        Arrays.fill(pixels, 0xFF336699);
        Path file = Files.write(directory.resolve("image.png"), ImageCodec.encodePng(new PixelBuffer(300, 200, pixels)));
        for (int[] screen : SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            UploadMenu menu = new UploadMenu(new TestClient.Painting(Artwork.BLANK), LIMITS);
            client.open(menu);
            check(client, screen[0], screen[1]);

            // 1. A single image, also if it is wrong
            menu.load(directory.resolve("missing.png").toString());
            client.waitFor(() -> menu.error() != null);
            check(client, screen[0], screen[1]);
            menu.load(file.toString());
            client.waitFor(() -> menu.prepared() != null);
            check(client, screen[0], screen[1]);

            // 2. A list, some of them are removed again
            List<ImageSource> sources = new ArrayList<>(Collections.nCopies(100, ImageSource.of(file.toString())));
            menu.load(sources);
            for (int i = 0; i < 97; i++) {
                check(client, screen[0], screen[1]);
                client.host().find("remove").click();
                menu.scroll(i % 3 - 1);
            }
            menu.load(Collections.singletonList(ImageSource.of("missing.png")));
            assertEquals(4, menu.batch().items().size());

            // 3. While it is uploaded, and the result
            client.host().find("upload_all").click();
            client.waitFor(() -> {
                check(client, screen[0], screen[1]);
                return !menu.batch().isRunning() && client.host().find("retry") != null;
            });
            assertEquals(3, menu.batch().count(UploadBatch.State.DONE));
            check(client, screen[0], screen[1]);
            client.close();
        }
    }
}
