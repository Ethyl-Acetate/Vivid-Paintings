// `StylePageTest.java`: Tests the menus behind the style menu, the wand menu and the menu for the tags of several pictures
package com.vividpaintings.client.gui;

import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.TestClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.CropWindow;
import com.vividpaintings.painting.Dye;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StylePageTest {
    /**
     * Helper to hang up a painting whose image is 300 pixels wide and 200 pixels high
     */
    private static TestClient.Painting hangUp(TestClient client, PaintingStyle style) {
        TestClient.Painting painting = new TestClient.Painting(MenuLayoutTest.entry(0, Collections.emptyList()).artwork());
        painting.place(painting.block(), painting.state().withStyle(style));
        client.hangUp(painting);
        return painting;
    }

    private static CropWindow window(TestClient.Painting painting) {
        return painting.state().style().window();
    }

    /**
     * Choose the visible part of an image with the mouse, and wait until the server knows it
     */
    @Test
    void cropMenuMovesTheWindow(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);

            // 1. Only this alignment cuts anything off
            PaintingStyle style = PaintingStyle.DEFAULT.withSize(1, 1).withFrame("");
            TestClient.Painting painting = hangUp(client, style);
            PaintingClient.openMenu(painting);
            assertNull(client.host().find("crop"));
            painting.place(painting.block(), painting.state().withStyle(style.withAlignment(PaintingStyle.Alignment.CROP)));
            PaintingClient.openMenu(painting);
            MenuLayoutTest.check(client, screen[0], screen[1]);
            client.host().find("crop").click();
            MenuLayoutTest.check(client, screen[0], screen[1]);
            CropMenu menu = assertInstanceOf(CropMenu.class, client.menu());

            // 2. The image is as wide as the menu, and the window covers two thirds of it. Drag it by the left part to the right end
            int left = StyleMenu.MARGIN;
            int width = StyleMenu.INNER;
            int middle = centerY(screen[1]);
            assertFalse(menu.click(left - 2, middle, true));
            assertFalse(menu.click(left + width / 2.0, middle, false));
            assertTrue(menu.click(left + width * 0.3, middle, true));
            assertEquals(CropWindow.DEFAULT, window(painting));
            menu.drag(left + width * 0.35, middle + 50);
            client.waitFor(() -> Math.abs(window(painting).x() - 5500) < 10);
            menu.drag(left + width * 2, middle);
            client.waitFor(() -> Math.abs(window(painting).x() - 6667) < 10);
            assertEquals(CropWindow.EDGE / 2, window(painting).y());

            // 3. A click next to the window moves it there
            assertTrue(menu.click(left + 1, middle, true));
            client.waitFor(() -> Math.abs(window(painting).x() - 3333) < 10);

            // 4. Zoom with the wheel and the slider, the window gets smaller and can be moved in both directions now
            for (int i = 0; i < 40; i++) {
                int before = editedZoom(menu);
                menu.scroll(-1);
                assertTrue(editedZoom(menu) > before || before == CropWindow.MAX_ZOOM);
                MenuLayoutTest.check(client, screen[0], screen[1]);
            }
            client.waitFor(() -> window(painting).zoom() == CropWindow.MAX_ZOOM);
            for (int i = 0; i < 40; i++) {
                menu.scroll(1);
            }
            client.waitFor(() -> window(painting).zoom() == CropWindow.MIN_ZOOM);
            client.host().find("crop_zoom").slide(20);
            client.waitFor(() -> window(painting).zoom() == 200);
            menu.click(left + width / 2.0, 0, true);
            assertTrue(menu.click(left + width * 0.9, middle, true));
            menu.drag(left + width * 0.9, middle + 1000);
            client.waitFor(() -> window(painting).y() == CropWindow.EDGE * 3 / 4);

            // 5. Back to the beginning
            client.host().find("crop_reset").click();
            MenuLayoutTest.check(client, screen[0], screen[1]);
            client.host().find("back").click();
            assertInstanceOf(StyleMenu.class, client.menu());
            client.waitFor(() -> window(painting).equals(CropWindow.DEFAULT));
            client.close();
        }
    }

    /**
     * Helper to get the zoom that the menu shows, the server needs some time to know it
     */
    private static int editedZoom(CropMenu menu) {
        return menu.editor.style().window().zoom();
    }

    /**
     * Helper to get the vertical center of the image in the menu
     */
    private static int centerY(int height) {
        return 20 + Math.min(StyleMenu.INNER, height - 20 - 74) / 2;
    }

    /**
     * The window belongs to the file of the image, so the menu always shows it in its original direction
     */
    @Test
    void cropMenuKnowsTheRotation(@TempDir Path directory) {
        TestClient client = new TestClient(directory, 640, 360);
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(1, 1).withFrame("").withAlignment(PaintingStyle.Alignment.CROP);
        for (int rotation = 0; rotation < 4; rotation++) {
            TestClient.Painting painting = hangUp(client, style.withRotation(rotation).withMirror(PaintingStyle.Mirroring.VERTICAL));
            CropMenu menu = new CropMenu(new StyleEditor(painting));
            client.open(menu);
            menu.click(StyleMenu.MARGIN + StyleMenu.INNER - 1, centerY(360), true);
            client.waitFor(() -> Math.abs(window(painting).x() - 6667) < 10);
            assertEquals(CropWindow.EDGE / 2, window(painting).y());
        }
        client.close();
    }

    /**
     * Change the colors in all possible ways
     */
    @Test
    void colorMenuChangesTheImage(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            TestClient.Painting painting = hangUp(client, PaintingStyle.DEFAULT);
            PaintingClient.openMenu(painting);
            client.host().find("coloring").click();
            MenuLayoutTest.check(client, screen[0], screen[1]);

            // 1. Both sliders
            client.host().find("brightness").slide(30);
            client.host().find("opacity").slide(50);
            client.waitFor(() -> painting.state().style().coloring().equals(new Coloring(30, Coloring.NO_TINT, 50)));

            // 2. Every dye has a button, and there is one for no tint
            long buttons = client.host().widgets().stream().filter(widget -> widget.label.startsWith("color.minecraft.")).count();
            assertEquals(Dye.values().length, buttons);
            client.host().widgets().stream().filter(widget -> widget.label.equals("color.minecraft.red")).findFirst().orElseThrow(AssertionError::new).click();
            MenuLayoutTest.check(client, screen[0], screen[1]);
            client.waitFor(() -> painting.state().style().coloring().equals(new Coloring(30, Dye.RED.color(), 50)));
            client.host().find("no_tint").click();
            client.waitFor(() -> painting.state().style().coloring().tint() == Coloring.NO_TINT);

            // 3. Any other color, but only after all of its digits are there
            TestHost.Widget box = client.host().widgets().stream().filter(widget -> widget.label.equals("#RRGGBB")).findFirst().orElseThrow(AssertionError::new);
            box.type("#12345");
            box.type("#123456");
            box.type("#12345");
            client.waitFor(() -> painting.state().style().coloring().tint() == 0x123456);

            // 4. Undo everything
            client.host().find("coloring_reset").click();
            client.host().find("done").click();
            assertNull(client.menu());
            client.waitFor(() -> painting.state().style().coloring().equals(Coloring.DEFAULT));
            client.close();
        }
    }

    /**
     * The random order and turning the pages can be changed, but not in every mode
     */
    @Test
    void slideshowsHaveMoreSettings(@TempDir Path directory) {
        TestClient client = new TestClient(directory, 320, 240);
        TestClient.Painting painting = MenuLayoutTest.slideshow(5);
        client.hangUp(painting);
        PaintingClient.openMenu(painting);
        client.host().find("slides").click();

        // 1. The timer allows both
        client.host().find("slide_shuffle").toggle();
        client.host().find("slide_click").toggle();
        client.waitFor(() -> painting.state().data().slideshow().shuffle() && !painting.state().data().slideshow().clickable());

        // 2. The other modes
        for (Slideshow.Mode mode : new Slideshow.Mode[]{Slideshow.Mode.TIMER, Slideshow.Mode.PULSE, Slideshow.Mode.SIGNAL, Slideshow.Mode.STILL}) {
            MenuLayoutTest.check(client, 320, 240);
            assertEquals(mode == Slideshow.Mode.TIMER, client.host().find("slide_seconds").enabled());
            assertEquals(mode != Slideshow.Mode.SIGNAL, isEnabled(client, "slide_shuffle"));
            assertEquals(mode == Slideshow.Mode.TIMER || mode == Slideshow.Mode.STILL, isEnabled(client, "slide_click"));
            client.host().find("slide_mode." + mode.name().toLowerCase(Locale.ROOT)).click();
        }
        // Both settings are still the same afterward
        client.waitFor(() -> painting.state().data().slideshow().mode() == Slideshow.Mode.TIMER);
        assertTrue(painting.state().data().slideshow().isShuffled());
        assertFalse(painting.state().data().slideshow().turnsOnClick());
        client.close();
    }

    /**
     * Helper to check a checkbox, its label can contain a style for disabled ones
     */
    private static boolean isEnabled(TestClient client, String label) {
        return client.host().widgets().stream().filter(widget -> widget.label.contains("gui." + label)).findFirst().orElseThrow(AssertionError::new).enabled();
    }

    /**
     * Lock a painting, then the menu closes
     */
    @Test
    void menuLocksThePainting(@TempDir Path directory) {
        TestClient client = new TestClient(directory, 320, 240);
        TestClient.Painting painting = hangUp(client, PaintingStyle.DEFAULT);
        PaintingClient.openMenu(painting);
        client.host().find("flat").toggle();
        client.host().find("lock").click();
        assertNull(client.menu());
        client.waitFor(() -> painting.state().data().locked());
        // The last change before that still counts
        assertTrue(painting.state().style().flat());

        // The other menu tells how to unlock it
        client.open(new MuteMenu(painting, false));
        MenuLayoutTest.check(client, 320, 240);
        assertFalse(client.host().find("edit_painting").enabled());
        painting.place(painting.block(), painting.state().withData(painting.state().data().withLocked(false)));
        client.open(new MuteMenu(painting, false));
        client.host().find("edit_painting").click();
        assertNull(client.menu());
        // In the gallery the painting is already being edited
        client.open(new MuteMenu(painting, true));
        assertNull(client.host().find("edit_painting"));
        client.close();
    }

    /**
     * Every mode of the wand has its own button
     */
    @Test
    void wandMenuShowsAllModes(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            List<Wand.Mode> chosen = new ArrayList<>();
            for (Wand.Mode mode : Wand.Mode.values()) {
                client.open(new WandMenu(Wand.Mode.COPY, chosen::add));
                MenuLayoutTest.check(client, screen[0], screen[1]);
                assertEquals(Wand.Mode.values().length + 1, client.host().widgets().size());
                client.host().widgets().get(mode.ordinal()).click();
                assertNull(client.menu());
            }
            // Choosing the same mode again changes nothing
            assertEquals(Wand.Mode.values().length - 1, chosen.size());
            assertFalse(chosen.contains(Wand.Mode.COPY));
            assertEquals(chosen.stream().sorted().toList(), chosen);
            client.close();
        }
    }

    /**
     * Select several pictures in the gallery and change their tags
     */
    @Test
    void tagsOfSelectedPicturesAreChanged(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            // 1. Some pictures of this player, the last one has no space for another tag
            List<String> full = List.of("a", "b", "c", "d", "e", "f", "g", "h");
            for (int i = 0; i < 5; i++) {
                GalleryEntry entry = MenuLayoutTest.entry(i, i == 4 ? full : List.of("old"));
                client.server().gallery().put(new GalleryEntry(entry.id(), entry.artwork(), entry.name(), i == 0 ? entry.owner() : client.playerId(), "Alice", false, false,
                        3, 2, entry.tags(), i, 10, 0, ""));
            }
            GalleryMenu gallery = new GalleryMenu(new TestClient.Painting(MenuLayoutTest.entry(9, full).artwork()));
            client.open(gallery);
            client.waitFor(() -> gallery.content() != null);

            // 2. Only the own ones can be selected, and a click does not use them
            client.host().find("select").click();
            MenuLayoutTest.check(client, screen[0], screen[1]);
            assertFalse(client.host().find("edit_tags_selected").enabled());
            client.host().find("select_page").click();
            client.host().find("edit_tags_selected").click();
            TagEditMenu menu = assertInstanceOf(TagEditMenu.class, client.menu());
            MenuLayoutTest.check(client, screen[0], screen[1]);

            // 3. Nothing to do yet
            assertFalse(client.host().find("edit_tags_apply").enabled());
            List<TestHost.Widget> boxes = client.host().widgets().stream().filter(widget -> widget.onType != null).toList();
            boxes.get(0).type("new, #sea");
            boxes.get(1).type("old");
            client.host().find("edit_tags_apply").click();
            assertFalse(client.host().find("edit_tags_apply").enabled());
            client.waitFor(() -> menu.result() != null);

            // 4. The result tells which picture stayed the same
            MenuLayoutTest.check(client, screen[0], screen[1]);
            assertEquals(new Packets.TagsEdited(3, List.of("picture 4")), menu.result());
            assertTrue(client.host().draw().contains("picture 4"));
            assertEquals(List.of("new", "sea"), client.server().gallery().get(MenuLayoutTest.entry(1, full).id()).tags());
            assertEquals(List.of("old"), client.server().gallery().get(MenuLayoutTest.entry(0, full).id()).tags());
            client.host().find("back").click();
            assertInstanceOf(GalleryMenu.class, client.menu());
            GalleryMenu.reset();
            client.close();
        }
    }

    /**
     * The server does not answer if a player changes too much in a short time, so they have to be able to try it again
     */
    @Test
    void tagsCanBeSentAgain(@TempDir Path directory) {
        TestClient client = new TestClient(directory, MenuLayoutTest.SCREENS[0][0], MenuLayoutTest.SCREENS[0][1]);
        TagEditMenu menu = new TagEditMenu(null, null, List.of(MenuLayoutTest.entry(1, Collections.emptyList()).id()));
        client.open(menu);
        client.host().widgets().stream().filter(widget -> widget.onType != null).findFirst().orElseThrow().type("new");

        // Nothing handles the packet here
        for (int i = 0; i < 3; i++) {
            client.host().find("edit_tags_apply").click();
            menu.tick();
            assertFalse(client.host().find("edit_tags_apply").enabled());
            for (int j = 0; j < 60; j++) {
                menu.tick();
            }
            assertTrue(client.host().find("edit_tags_apply").enabled());
        }

        // A late answer still counts
        menu.show(new Packets.TagsEdited(1, Collections.emptyList()));
        menu.tick();
        assertEquals(1, menu.result().changed());
        client.close();
    }

    /**
     * A long list of names can be scrolled
     */
    @Test
    void longResultsFit(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            TagEditMenu menu = new TagEditMenu(null, null, Collections.emptyList());
            client.open(menu);
            List<String> names = new ArrayList<>();
            for (int i = 0; i < Packets.EditTags.MAX_ENTRIES; i++) {
                names.add("picture " + i);
            }
            menu.show(new Packets.TagsEdited(0, names));
            assertTrue(client.host().draw().contains("picture 0"));
            for (int i = 0; i < names.size(); i++) {
                menu.scroll(1);
            }
            MenuLayoutTest.check(client, screen[0], screen[1]);
            assertTrue(client.host().draw().contains(names.get(names.size() - 1)));
            client.close();
        }
    }

    /**
     * The dialog starts in the folder for screenshots, but only if there is one
     */
    @Test
    void screenshotsHaveTheirOwnButton(@TempDir Path directory) throws Exception {
        TestClient client = new TestClient(directory, 320, 240);
        client.open(new UploadMenu(new TestClient.Painting(PaintingData.DEFAULT.artwork()), MenuLayoutTest.LIMITS));
        assertFalse(client.host().find("screenshots").enabled());
        Path folder = Files.createDirectories(client.gameDirectory().resolve("screenshots"));
        client.open(new UploadMenu(new TestClient.Painting(PaintingData.DEFAULT.artwork()), MenuLayoutTest.LIMITS));
        client.host().find("screenshots").click();
        assertEquals(folder, client.host().folder());
        client.host().find("choose_files").click();
        assertNull(client.host().folder());
        client.close();
    }

    /**
     * The own quota is visible in the gallery, on the smallest screen it must not cover the title
     */
    @Test
    void galleryShowsTheQuota(@TempDir Path directory) {
        for (int[] screen : MenuLayoutTest.SCREENS) {
            TestClient client = new TestClient(directory.resolve("" + screen[0]), screen[0], screen[1]);
            GalleryMenu gallery = new GalleryMenu(new TestClient.Painting(PaintingData.DEFAULT.artwork()));
            client.open(gallery);
            assertFalse(client.host().draw().contains("vividpaintings.gui.quota"));
            client.waitFor(() -> gallery.content() != null);
            assertTrue(client.host().draw().contains("vividpaintings.gui.quota"));
            assertNotNull(gallery.content().quota());
            client.close();
        }
    }
}
