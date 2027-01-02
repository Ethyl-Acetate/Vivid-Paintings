// `MenuLayoutTest.java`: Tests that all widgets fit on the screen without covering each other, also on the smallest one
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.TestClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuLayoutTest {
    // The first one is the smallest screen of Minecraft
    private static final int[][] SCREENS = {{320, 240}, {427, 240}, {480, 270}, {640, 360}, {1920, 1080}};

    // What the server accepts
    private static final ImageLimits LIMITS = new ImageLimits(8192, 50_000_000, 1 << 26);

    /**
     * Check the menu that is open
     */
    private static void check(TestClient client, int width, int height) {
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
    private static GalleryEntry entry(int number, List<String> tags) {
        Artwork artwork = new Artwork(Hash.of(new byte[number + 1]), "", 300, 200, false);
        return new GalleryEntry(new UUID(0, number), artwork, "picture " + number, new UUID(7, number), "Bob", false, 3, 2, tags, number, 10, 0);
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
            gallery.show(new Packets.GalleryPage(entries, Collections.singletonList(entries.get(3).id()), tags, 1, 3, true, true, true, LIMITS));
            check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains("\u2605"));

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
            client.host().find("delete").click();
            check(client, screen[0], screen[1]);
            client.host().find("edit_info").click();
            check(client, screen[0], screen[1]);
            client.host().find("cancel").click();
            assertEquals(entryMenu, client.menu());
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
