// `GalleryTest.java`: The part of the self-test that uploads many images, organizes the gallery and mutes images
package com.vividpaintings.selftest;

import com.mojang.blaze3d.platform.InputConstants;
import com.vividpaintings.client.Compression;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.client.gui.EntryMenu;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.MuteMenu;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class GalleryTest {
    // The pictures in the big gallery
    private static final int PICTURES = 2000;

    // The translation keys of all buttons start with this
    private static final String GUI = "vividpaintings.gui.";

    private final SelfTest test;
    private final Minecraft client;
    private PaintingEntity painting; // The painting whose gallery is used

    /**
     * Constructor
     * @param test Runs everything that needs the game
     */
    GalleryTest(SelfTest test) {
        this.test = test;
        this.client = test.client;
    }

    /**
     * Run all parts one after another, an empty wall is needed
     */
    void run() throws Exception {
        // Hang up a blank painting, we need one to open the gallery
        painting = test.show(new BlockPos(0, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK,
                SelfTest.style(4, 3, PaintingStyle.FRAMES.get(0), false, false));
        test.look(painting.position().add(0, 0, 5), 180);

        // Each part continues with the pictures of the previous one
        uploadMany();
        uploadCompressed();
        useBigGallery();
        mute();
        photographMenus();
    }

    /**
     * Helper to get the open menu, waits until it is there
     */
    private <M extends Menu> M menu(Class<M> type) throws Exception {
        test.waitUntil(type.getSimpleName(), () -> type.isInstance(PaintingClient.platform().menu()));
        return type.cast(PaintingClient.platform().menu());
    }

    /**
     * Helper to do something with the open menu on the thread of the game
     */
    private <M extends Menu> void with(Class<M> type, Consumer<M> action) throws Exception {
        M menu = menu(type);
        test.onClient(() -> {
            action.accept(menu);
            return null;
        });
    }

    /**
     * Open the gallery and wait until it is loaded
     */
    private void openGallery() throws Exception {
        test.onClient(() -> {
            // A right click only leads there directly if the painting is blank
            PaintingClient.platform().open(new GalleryMenu(PaintingClient.platform().findPainting(painting.getId())));
            return null;
        });
        waitForPage();
    }

    /**
     * Helper to wait until the gallery shows a page
     */
    private void waitForPage() throws Exception {
        test.waitUntil("gallery page", () -> PaintingClient.platform().menu() instanceof GalleryMenu menu && menu.content() != null);
    }

    /**
     * Helper to write the result of a check to the log
     */
    private static void check(String name, boolean correct) {
        SelfTest.LOGGER.info("RESULT {}: {}", name, correct ? "correct" : "WRONG");
    }

    /**
     * Drop several files at once, some of them are wrong, and stop in the middle
     */
    private void uploadMany() throws Exception {
        int before = test.onServer(() -> PaintingServer.get().gallery().countOf(client.player.getUUID()));
        // One of the files does not exist
        openGallery();
        test.press(GUI + "upload");
        List<String> files = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            files.add(test.images.resolve(i == 2 ? "missing.png" : "photo_%02d.jpg".formatted(i)).toString());
        }
        with(UploadMenu.class, menu -> menu.dropFiles(files));
        test.screenshot("gallery_list");

        // 1. Stop after some of them
        long start = System.nanoTime();
        test.press(GUI + "upload_all");
        test.waitUntil("some uploads", () -> UploadBatch.current().count(UploadBatch.State.DONE) >= 5);
        test.screenshot("gallery_list_running");
        test.press(GUI + "cancel");
        UploadBatch batch = UploadBatch.current();
        // The server could have finished the current image just before, so its answer is needed
        test.waitUntil("answer to the cancellation", () -> !batch.isRunning());
        check("cancelled in the middle", batch.count(UploadBatch.State.CANCELLED) > 5 && !batch.isRunning());
        test.screenshot("gallery_list_cancelled");

        // 2. Upload the rest while the menu is closed
        test.press(GUI + "retry");
        test.press(GUI + "continue_in_background");
        test.waitUntil("all uploads", () -> !batch.isRunning());
        SelfTest.LOGGER.info("RESULT upload of 23 photos: {} ms", (System.nanoTime() - start) / 1000000);
        check("upload of a list", batch.count(UploadBatch.State.DONE) == 23 && batch.count(UploadBatch.State.FAILED) == 1);
        int added = test.onServer(() -> PaintingServer.get().gallery().countOf(client.player.getUUID())) - before;
        check("no image was uploaded twice", added == 23);

        // 3. The menu still knows the results
        test.press(GUI + "upload");
        test.screenshot("gallery_list_finished");
        test.press(GUI + "done");
    }

    /**
     * Paste the path of an image and make it smaller
     */
    private void uploadCompressed() throws Exception {
        waitForPage();
        test.press(GUI + "upload");
        // This is a text, so the real clipboard is not touched
        with(UploadMenu.class, menu -> menu.paste(test.images.resolve("photo_30.jpg").toString()));
        UploadMenu menu = menu(UploadMenu.class);
        test.waitUntil("image loaded", () -> menu.prepared() != null);
        int size = menu.prepared().file().length;

        // Make it smaller, this creates a new file in the background
        test.onClient(() -> {
            menu.compress(new Compression(50, 60));
            return null;
        });
        test.waitUntil("image compressed", () -> menu.prepared() != null);
        test.settle();
        test.screenshot("gallery_compressed");

        // Upload it, the painting has to get the smaller picture
        int compressed = menu.prepared().file().length;
        SelfTest.LOGGER.info("RESULT compressed from {} to {} bytes", size, compressed);
        test.press(GUI + "upload");
        test.waitUntil("upload finished", () -> !painting.state().artwork().isBlank());
        check("compressed upload", painting.state().artwork().width() == 1920 && compressed < size / 2);
        check("uploader of a painting", painting.state().data().uploader().equals(client.player.getUUID()));
        test.closeScreen();
    }

    /**
     * Search, sort and filter a gallery with many pictures
     */
    private void useBigGallery() throws Exception {
        // 1. Uploading this many would take too long, so they share the same files
        test.onServer(() -> {
            List<GalleryEntry> uploaded = PaintingServer.get().gallery().search(client.player.getUUID(), true,
                    GallerySearch.DEFAULT, List.of());
            for (int i = 0; i < PICTURES; i++) {
                GalleryEntry entry = uploaded.get(i % uploaded.size());
                UUID owner = new UUID(5, i % 9);
                PaintingServer.get().gallery().put(new GalleryEntry(new UUID(9, i), entry.artwork(), "Picture " + i, owner, "Player" + i % 9, false, false,
                        4, 2, List.of("landscape", "month " + i % 12), i, entry.fileSize(), entry.previewSize(), ""));
            }
            return null;
        });

        // 2. How long it takes until the new page is there
        openGallery();
        measure("next page", ">");
        measure("sort by name", GUI + "sort.newest");
        measure("sort by uploader", GUI + "sort.name");
        measure("sort by age", GUI + "sort.uploader");
        long start = System.nanoTime();
        Object previous = menu(GalleryMenu.class).content();
        test.typeText("picture 19");
        test.waitUntil("search result", () -> ((GalleryMenu) PaintingClient.platform().menu()).content() != previous);
        SelfTest.LOGGER.info("RESULT search in the gallery: {} ms, including the delay after typing", (System.nanoTime() - start) / 1000000);
        check("search in the gallery", menu(GalleryMenu.class).content().entries().stream().allMatch(entry -> entry.name().contains("Picture 19")));
        test.settle();
        test.screenshot("gallery_search");

        // 3. Filter by a tag
        test.typeText("");
        test.press(GUI + "all_tags");
        test.screenshot("gallery_tags");
        test.press("month 7");
        waitForPage();
        check("filter by a tag", menu(GalleryMenu.class).content().entries().stream().allMatch(entry -> entry.tags().contains("month 7")));

        // 4. Mark two favorites with a click on their stars
        for (int i = 1; i < 3; i++) {
            clickCell(i, true);
        }
        test.pause(300);
        test.press(GUI + "tab.favorites");
        test.pause(500);
        check("favorites", menu(GalleryMenu.class).content().entries().size() == 2);
        test.settle();
        test.screenshot("gallery_favorites");
        test.press(GUI + "tab.recent");
        test.pause(500);
        // The one from before has no tag
        check("recent pictures with a tag", menu(GalleryMenu.class).content().entries().isEmpty());
        test.onClient(() -> {
            GalleryMenu.reset();
            return null;
        });

        // 5. Change the information about an own picture
        openGallery();
        test.press(GUI + "tab.mine");
        test.pause(500);
        GalleryEntry entry = menu(GalleryMenu.class).content().entries().getFirst();
        clickCell(0, false);
        test.settle();
        test.screenshot("gallery_entry");
        test.press(GUI + "edit_info");
        test.onClient(() -> {
            List<EditBox> boxes = client.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            boxes.get(0).setValue("A new name");
            boxes.get(1).setValue("Sunset, \u98CE\u666F\uFF0Csunset");
            return null;
        });
        test.settle();
        test.screenshot("gallery_edit");
        test.press(GUI + "save");
        test.pause(500);
        GalleryEntry changed = test.onServer(() -> PaintingServer.get().gallery().get(entry.id()));
        check("changed information", changed.name().equals("A new name") && changed.tags().equals(List.of("sunset", "\u98CE\u666F")));
        test.closeScreen();

        // 6. Change the tags of several pictures at once, the gallery still shows the own pictures
        openGallery();
        test.pause(500);
        List<GalleryEntry> chosen = menu(GalleryMenu.class).content().entries().subList(0, 3);
        test.press(GUI + "select");
        for (int i = 0; i < 3; i++) {
            selectCell(i);
        }
        test.settle();
        test.screenshot("gallery_select");
        test.press(GUI + "edit_tags_selected");
        test.onClient(() -> {
            List<EditBox> boxes = client.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            boxes.get(0).setValue("Castle, a, b, c, d, e, f");
            boxes.get(1).setValue("");
            return null;
        });
        test.screenshot("gallery_edit_tags");
        test.press(GUI + "edit_tags_apply");
        test.pause(700);
        test.screenshot("gallery_edit_tags_result");
        // The first one already had two tags, so there is not enough space
        List<List<String>> tags = test.onServer(() -> chosen.stream().map(old -> PaintingServer.get().gallery().get(old.id()).tags()).toList());
        List<String> added = List.of("castle", "a", "b", "c", "d", "e", "f");
        check("tags of several pictures", tags.equals(List.of(chosen.get(0).tags(), added, added)));
        test.closeScreen();
    }

    /**
     * Helper to press a button that leads to another page
     */
    private void measure(String name, String key) throws Exception {
        waitForPage();
        Object previous = menu(GalleryMenu.class).content();
        long start = System.nanoTime();
        test.press(key);
        test.waitUntil(name, () -> ((GalleryMenu) PaintingClient.platform().menu()).content() != previous);
        SelfTest.LOGGER.info("RESULT gallery with {} pictures, {}: {} ms", PICTURES, name, (System.nanoTime() - start) / 1000000);
    }

    /**
     * Click on a picture of the gallery
     * @param index The index on this page
     * @param star  Whether to click on its star with the left mouse button, otherwise it is a right click in the center
     */
    private void clickCell(int index, boolean star) throws Exception {
        GalleryMenu menu = menu(GalleryMenu.class);
        test.onClient(() -> {
            // The same layout as in the menu
            int width = client.screen.width;
            int gridWidth = Math.min(width - 40, 480);
            int cell = (gridWidth - 20) / 6;
            double x = (width - gridWidth) / 2.0 + index * (cell + 4);
            return client.screen.mouseClicked(star ? x + cell - 4 : x + cell / 2.0, 68 + (star ? 4 : 15), star ? 0 : 1);
        });
        if (!star) {
            test.waitUntil("menu of a picture", () -> PaintingClient.platform().menu() != menu);
        }
    }

    /**
     * Click on a picture of the gallery with the left mouse button, see `clickCell`
     */
    private void selectCell(int index) throws Exception {
        test.onClient(() -> {
            int gridWidth = Math.min(client.screen.width - 40, 480);
            int cell = (gridWidth - 20) / 6;
            return client.screen.mouseClicked((client.screen.width - gridWidth) / 2.0 + index * (cell + 4) + cell / 2.0, 83, 0);
        });
    }

    /**
     * Mute images on the wall and in the gallery
     */
    private void mute() throws Exception {
        // 1. Two paintings with images of different players
        PaintingEntity other = test.show(new BlockPos(6, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK,
                SelfTest.style(4, 3, PaintingStyle.FRAMES.get(0), false, false));
        GalleryEntry foreign = test.onServer(() -> {
            GalleryEntry entry = PaintingServer.get().gallery().get(new UUID(9, 4));
            other.setState(other.state().withData(other.state().data().withPicture(entry)));
            return entry;
        });
        // Far away, and the player can not change anything
        test.onServer(() -> {
            client.getSingleplayerServer().getPlayerList().getPlayers().getFirst().setGameMode(GameType.SPECTATOR);
            return null;
        });
        test.look(new Vec3(other.getX(), other.getY(), 24), 180);
        test.settle();
        test.screenshot("mute_nothing");

        // 2. Press the key
        test.onClient(() -> {
            InputConstants.Key key = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_I);
            check("default key", GameClient.MUTE_KEY.getDefaultKey().equals(key));
            return null;
        });
        test.click(GameClient.MUTE_KEY);
        menu(MuteMenu.class);
        test.press(GUI + "mute_uploader");
        test.press(GUI + "mute_image");
        test.screenshot("mute_menu");
        MuteList list = MuteList.get();
        check("muted painting", list.isMuted(other.state().data().slide(0)) && !list.isMuted(painting.state().data().slide(0)) && list.hasUploader(foreign.owner()));
        test.press(GUI + "done");
        test.look(new Vec3(3.5, other.getY(), 9), 180);
        test.settle();
        test.screenshot("mute_wall");

        // 3. The gallery. The newest pictures of the others contain the muted image and some of the muted player
        test.onClient(() -> {
            GalleryMenu.reset();
            return null;
        });
        openGallery();
        Object previous = menu(GalleryMenu.class).content();
        test.typeText("picture 1");
        test.waitUntil("search result", () -> ((GalleryMenu) PaintingClient.platform().menu()).content() != previous);
        // How many there are depends on the number of uploads before this
        List<GalleryEntry> entries = menu(GalleryMenu.class).content().entries();
        check("muted pictures in the gallery", entries.stream().anyMatch(list::isMuted) && !entries.stream().allMatch(list::isMuted) &&
                entries.stream().allMatch(entry -> list.isMuted(entry) == (entry.owner().equals(foreign.owner()) || entry.artwork().hash().equals(foreign.artwork().hash()))));
        test.settle();
        test.screenshot("mute_gallery");
        test.onClient(() -> {
            list.setMode(MuteList.Mode.ALL);
            return null;
        });
        test.closeScreen();
        test.screenshot("mute_all");

        // 4. Undo everything
        test.onClient(() -> {
            list.setMode(MuteList.Mode.LISTED);
            list.setUploader(foreign.owner(), "", false);
            list.setImage(foreign.artwork().hash(), "", false);
            GalleryMenu.reset();
            return null;
        });
        test.settle();
        test.screenshot("mute_undone");
        test.onServer(() -> {
            other.discard();
            client.getSingleplayerServer().getPlayerList().getPlayers().getFirst().setGameMode(GameType.CREATIVE);
            return null;
        });
    }

    /**
     * Take pictures of all menus with the biggest widgets, in two languages
     */
    private void photographMenus() throws Exception {
        for (String language : new String[]{"en_us", "zh_cn"}) {
            test.onClient(() -> {
                client.getLanguageManager().setSelected(language);
                client.options.guiScale().set(0);
                client.resizeDisplay();
                return client.reloadResourcePacks();
            }).get(60, TimeUnit.SECONDS);
            test.waitUntil("resources loaded", () -> client.getOverlay() == null);
            // The gallery remembers the last search, but each language has to start at the same point
            test.onClient(() -> {
                GalleryMenu.reset();
                return null;
            });
            SelfTest.LOGGER.info("The screen has a size of {}x{}", client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());

            openGallery();
            test.settle();
            test.screenshot("menu_" + language + "_gallery");
            test.press(GUI + "upload");
            test.screenshot("menu_" + language + "_upload");
            with(UploadMenu.class, menu -> menu.load(test.images.resolve("alpha.png").toString()));
            UploadMenu upload = menu(UploadMenu.class);
            test.waitUntil("image loaded", () -> upload.prepared() != null);
            test.settle();
            test.screenshot("menu_" + language + "_upload_single");
            with(UploadMenu.class, menu -> menu.dropFiles(List.of("a.png", "b.png", "c.png")));
            test.screenshot("menu_" + language + "_upload_list");
            test.press(GUI + "back");
            waitForPage();
            test.press(GUI + "tab.mine");
            test.pause(500);
            clickCell(0, false);
            menu(EntryMenu.class);
            test.settle();
            test.screenshot("menu_" + language + "_entry");
            test.press(GUI + "edit_info");
            test.settle();
            test.screenshot("menu_" + language + "_edit");
            test.press(GUI + "cancel");
            test.press(GUI + "back");
            test.press(GUI + "mute");
            test.screenshot("menu_" + language + "_mute");
            test.closeScreen();

            // The look with all upgrades, the mouse is over the last one
            test.onServer(() -> {
                PaintingData data = painting.state().data();
                for (PaintingData.Upgrade upgrade : PaintingData.Upgrade.values()) {
                    data = data.withUpgrade(upgrade);
                }
                painting.setState(painting.state().withData(data.withStyle(data.style().withBackground(PaintingStyle.TRANSPARENT).withTwoSided(true))));
                return null;
            });
            test.pause(300);
            test.onClient(() -> {
                PaintingClient.openMenu(PaintingClient.platform().findPainting(painting.getId()));
                return null;
            });
            test.moveMouse(170, 10);
            test.screenshot("menu_" + language + "_style");
            test.moveMouse(0, 0);
            test.closeScreen();
        }
    }
}
