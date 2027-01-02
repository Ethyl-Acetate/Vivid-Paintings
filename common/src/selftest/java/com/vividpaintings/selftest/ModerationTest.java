// `ModerationTest.java`: The part of the self-test that reviews, reports and bans images, and that changes settings
package com.vividpaintings.selftest;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.gui.ConfigMenu;
import com.vividpaintings.client.gui.EntryMenu;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.ReportMenu;
import com.vividpaintings.client.gui.ReviewMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

final class ModerationTest {
    // The translation keys of all buttons start with this
    private static final String GUI = "vividpaintings.gui.";

    // The player who uploaded the pictures, they are not online
    private static final UUID MALLORY = new UUID(6, 6);

    private final SelfTest test;
    private final Minecraft client;
    private GameProfile host; // The player of this computer, who is the owner of the world

    /**
     * Constructor
     * @param test Runs everything that needs the game
     */
    ModerationTest(SelfTest test) {
        this.test = test;
        this.client = test.client;
    }

    /**
     * Run all parts one after another, an empty wall is needed
     */
    void run() throws Exception {
        host = test.onServer(() -> client.getSingleplayerServer().getSingleplayerProfile());
        test.onClient(() -> {
            client.options.hideGui = false;
            client.options.guiScale().set(3);
            client.resizeDisplay();
            return null;
        });
        review();
        changeSettings();
        useCommands();
        photographMenus();
    }

    /**
     * Helper to write the result of a check to the log
     */
    private static void check(String name, boolean correct) {
        SelfTest.LOGGER.info("RESULT {}: {}", name, correct ? "correct" : "WRONG");
    }

    /**
     * Take the rights of the host away from the player, or give them back
     */
    private void setGuest(boolean guest) throws Exception {
        test.onServer(() -> {
            client.getSingleplayerServer().setSingleplayerProfile(guest ? new GameProfile(UUID.randomUUID(), "SomeoneElse") : host);
            return null;
        });
    }

    /**
     * Helper to get the menu that is open, null if there is none
     */
    private Menu menu() {
        return PaintingClient.platform().menu();
    }

    /**
     * Helper to check whether an image can be shown at all
     */
    private boolean isMissing(Artwork artwork) throws Exception {
        return test.onClient(() -> ClientImages.get().use(artwork).isMissing());
    }

    /**
     * Helper to open the menu of a painting or the gallery
     */
    private void open(Menu menu) throws Exception {
        test.onClient(() -> {
            PaintingClient.platform().open(menu);
            return null;
        });
    }

    /**
     * Upload a picture with a wrong preview, review it, report it and ban it
     */
    private void review() throws Exception {
        // 1. The preview belongs to a different photo with the same size
        GalleryEntry first = test.upload("photo_10.jpg");
        GalleryEntry second = test.upload("photo_11.jpg");
        Artwork real = first.artwork();
        Artwork other = second.artwork();
        Artwork fake = new Artwork(real.hash(), other.preview(), real.width(), real.height(), real.alpha());
        GalleryEntry entry = new GalleryEntry(new UUID(6, 1), fake, "Nice landscape", MALLORY, "Mallory", false, true, 4, 2, List.of(), 1,
                first.fileSize(), second.previewSize(), "");
        PaintingEntity painting = test.show(new BlockPos(0, SelfTest.GROUND + 8, 0), Direction.SOUTH, Direction.UP, Artwork.BLANK,
                SelfTest.style(4, 3, PaintingStyle.FRAMES.get(0), false, false));
        test.look(painting.position().add(0, 0, 4), 180);
        setGuest(true);
        test.onServer(() -> {
            // Remove the normal entries, otherwise the files would be visible because of them
            List.copyOf(PaintingServer.get().gallery().all()).forEach(uploaded -> PaintingServer.get().gallery().remove(uploaded.id()));
            PaintingServer.get().gallery().put(entry);
            painting.setState(painting.state().withData(painting.state().data().withOwner(MALLORY, "Mallory").withPicture(entry)));
            return null;
        });

        // 2. Others can not see it
        test.waitUntil("answer of the server", () -> ClientImages.get().use(fake).isMissing());
        test.settle();
        test.screenshot("review_guest");
        open(new GalleryMenu(PaintingClient.platform().findPainting(painting.getId())));
        test.waitUntil("gallery page", () -> menu() instanceof GalleryMenu gallery && gallery.content() != null);
        check("gallery of a guest", ((GalleryMenu) menu()).content().entries().isEmpty() && !test.hasButton(GUI + "review_count"));
        test.closeScreen();

        // 3. Approve it, the guest sees it at once although the client already gave up
        test.onServer(() -> {
            client.getSingleplayerServer().setSingleplayerProfile(host);
            test.receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.HIDE));
            test.receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.SHOW));
            return null;
        });
        check("still waiting after other changes", test.onServer(() -> PaintingServer.get().gallery().get(entry.id()).pending()));
        test.onClient(() -> {
            fake.files().forEach(ClientImages.get()::available);
            return null;
        });
        open(new GalleryMenu(PaintingClient.platform().findPainting(painting.getId())));
        test.waitUntil("gallery page", () -> menu() instanceof GalleryMenu gallery && gallery.content() != null);
        test.settle();
        test.screenshot("review_gallery");
        test.press(GUI + "review_count");
        test.waitUntil("review page", () -> menu() instanceof ReviewMenu review && review.content() != null);
        test.waitUntil("original", () -> test.hasButton(GUI + "action.approve"));
        test.settle();
        test.screenshot("review_pending");

        // The preview alone is not enough. We take the original away, as nobody knows how long it takes to load it
        test.onClient(() -> {
            ClientImages.get().gone(real.hash());
            return null;
        });
        test.pause(300);
        check("approve without the original", !test.hasButton(GUI + "action.approve"));
        test.screenshot("review_no_original");
        test.onClient(() -> {
            ClientImages.get().available(real.hash());
            return null;
        });
        test.waitUntil("original again", () -> test.hasButton(GUI + "action.approve"));
        setGuest(true);
        test.press(GUI + "action.approve");
        test.pause(500);
        check("approve as a guest", test.onServer(() -> PaintingServer.get().gallery().get(entry.id()).pending()));
        test.closeScreen();
        test.onClient(() -> {
            fake.files().forEach(ClientImages.get()::gone);
            return null;
        });
        test.pause(500);
        check("image is missing", isMissing(fake));
        test.onServer(() -> {
            client.getSingleplayerServer().setSingleplayerProfile(host);
            test.receive(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.APPROVE));
            client.getSingleplayerServer().setSingleplayerProfile(new GameProfile(UUID.randomUUID(), "SomeoneElse"));
            return null;
        });
        test.pause(1000);
        test.settle();
        check("visible right after the review", !isMissing(fake));
        test.screenshot("review_approved");

        // 4. Report it as a guest, with the key for muting
        test.click(GameClient.MUTE_KEY);
        test.pause(300);
        test.screenshot("report_mute");
        test.press(GUI + "report");
        test.waitUntil("report menu", () -> menu() instanceof ReportMenu);
        test.typeText("This is not a landscape at all, and it does not belong on this server. Please take a look at the original file");
        test.settle();
        test.screenshot("report_menu");
        test.press(GUI + "report_send");
        test.waitUntil("answer to the report", () -> test.hasButton(GUI + "back"));
        test.screenshot("report_sent");
        test.press(GUI + "back");
        test.closeScreen();
        open(new EntryMenu(PaintingClient.platform().findPainting(painting.getId()), entry.withPending(false), false, false, false));
        test.settle();
        test.screenshot("report_entry");
        test.closeScreen();

        // 5. Ban it
        setGuest(false);
        command("vividpaintings review");
        test.waitUntil("review page", () -> menu() instanceof ReviewMenu review && review.content() != null);
        check("command opens the menu", true);
        test.press(GUI + "review.reported");
        test.waitUntil("reported page", () -> menu() instanceof ReviewMenu review && review.content() != null && review.content().entry().isPresent());
        test.settle();
        int lineY = test.onClient(() -> client.screen.height - 60);
        test.moveMouse(test.onClient(() -> client.screen.width / 2), lineY);
        test.screenshot("review_reported");
        test.moveMouse(0, 0);
        test.press(GUI + "action.ban");
        test.screenshot("review_ban");
        test.press(GUI + "action.ban.confirm");
        test.pause(500);
        check("banned image", test.onServer(() -> PaintingServer.get().gallery().all().isEmpty() && PaintingServer.get().moderation().banned().size() == 1));
        test.press(GUI + "review.banned");
        test.waitUntil("banned page", () -> ((ReviewMenu) menu()).content() != null);
        test.screenshot("review_banned");
        test.press(GUI + "unban");
        test.pause(500);
        check("unbanned image", test.onServer(() -> PaintingServer.get().moderation().banned().isEmpty()));
        test.press(GUI + "done");
        test.settle();
        test.screenshot("review_deleted");
        check("no files left", !isCached(real.hash()));
        test.onServer(() -> {
            painting.discard();
            return null;
        });
    }

    /**
     * Helper to check whether there is still a file of an image anywhere
     */
    private boolean isCached(String hash) throws Exception {
        try (Stream<Path> files = Files.walk(client.gameDirectory.toPath())) {
            return files.anyMatch(path -> path.getFileName().toString().startsWith(hash));
        }
    }

    /**
     * Change settings while the game is running
     */
    private void changeSettings() throws Exception {
        // 1. Load so many tiles that they do not fit into the smallest possible video memory
        List<PaintingEntity> wall = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Artwork photo = test.upload("photo_%02d.jpg".formatted(20 + i)).artwork();
            wall.add(test.show(new BlockPos(-14 + i % 4 * 9, SelfTest.GROUND + 4 + i / 4 * 6, 0), Direction.SOUTH, Direction.UP, photo,
                    SelfTest.style(8, 5, "", false, false)));
        }
        for (PaintingEntity painting : wall) {
            test.look(painting.position().add(0, 0, 2.5), 180);
            test.settle();
        }
        long before = videoMemory();

        // 2. Reduce it in the menu
        openSettings();
        test.screenshot("config_client");
        setText("vividpaintings.config.videoMemoryMegabytes", "5");
        check("invalid number", !test.hasButton(GUI + "save"));
        test.screenshot("config_invalid");
        setText("vividpaintings.config.videoMemoryMegabytes", "64");
        test.press(GUI + "save");
        test.pause(500);
        long after = videoMemory();
        check("video memory from %d to %d MB".formatted(before, after), before > 64 && after <= 64);
        test.look(new Vec3(0, SelfTest.GROUND + 8, 14), 180);
        test.settle();
        test.screenshot("config_little_memory");

        // 3. The server
        openSettings();
        test.press(GUI + "config.server");
        test.waitUntil("settings of the server", () -> widget("vividpaintings.config.maxImageSide") != null);
        test.screenshot("config_server");
        setText("vividpaintings.config.maxImageSide", "1000");
        test.press(GUI + "save");
        test.waitUntil("new setting", () -> Config.server().maxImageSide == 1000);
        boolean rejected = false;
        try {
            test.upload("photo_30.jpg");
        } catch (Exception e) {
            rejected = true;
        }
        check("new limit without a restart", rejected);
        openSettings();
        test.press(GUI + "config.server");
        test.waitUntil("settings of the server", () -> widget("vividpaintings.config.maxImageSide") != null);
        for (int i = 0; i < 30; i++) {
            test.onClient(() -> {
                menu().scroll(1);
                return null;
            });
        }
        test.screenshot("config_server_end");
        test.closeScreen();

        // 4. Guests can not change it
        setGuest(true);
        openSettings();
        test.press(GUI + "config.server");
        test.pause(500);
        test.screenshot("config_forbidden");
        check("settings of a guest", widget("vividpaintings.config.maxImageSide") == null);
        test.closeScreen();
        setGuest(false);
        test.onServer(() -> {
            wall.forEach(PaintingEntity::discard);
            return null;
        });
    }

    /**
     * Helper to get the video memory that is used now, in megabytes
     */
    private long videoMemory() throws Exception {
        return test.onClient(() -> ClientImages.get().tiles().videoMemory()) / 1024 / 1024;
    }

    /**
     * Helper to open our own settings, no matter which other mods are installed
     */
    private void openSettings() throws Exception {
        open(new ConfigMenu(() -> PaintingClient.platform().open(null)));
        test.pause(300);
    }

    /**
     * Helper to search for the text box of a setting
     * @return the text box, null if it is not visible
     */
    private EditBox widget(String key) {
        String text = Component.translatable(key).getString();
        return client.screen == null ? null : client.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.getMessage().getString().equals(text)).findFirst().orElse(null);
    }

    /**
     * Helper to type a new value of a setting
     */
    private void setText(String key, String value) throws Exception {
        test.onClient(() -> {
            widget(key).setValue(value);
            return null;
        });
    }

    /**
     * Type a command into the chat and press enter
     */
    private void command(String text) throws Exception {
        type(text);
        test.onClient(() -> {
            client.screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
            return null;
        });
        test.pause(500);
    }

    /**
     * Helper to type a command without using it, so its suggestions are visible
     */
    private void type(String text) throws Exception {
        test.onClient(() -> {
            client.setScreen(new ChatScreen("/"));
            return null;
        });
        // Suggestions only appear after a change
        test.typeText("/" + text);
        test.pause(400);
    }

    /**
     * Use the commands in the chat, like a player without any other mod
     */
    private void useCommands() throws Exception {
        command("vividpaintings config maxImageSide default");
        check("command for the server", Config.server().maxImageSide == 8192);
        command("vividpaintings permission upload");
        command("vividpaintings search photo");
        command("vividpaintings_client config videoMemoryMegabytes default");
        check("command for the client", Config.client().videoMemoryMegabytes == 512);
        command("vividpaintings_client config videoMemoryMegabytes 1");
        check("command with a wrong value", Config.client().videoMemoryMegabytes == 512);
        type("vividpaintings delete_player ");
        test.screenshot("command_suggestions");
        type("vividpaintings_client config ");
        test.screenshot("command_client_suggestions");
        command("vividpaintings_client config");
        check("command opens the settings", menu() instanceof ConfigMenu);
        test.closeScreen();
        command("vividpaintings_client clear_cache");
        test.pause(1000);
        test.screenshot("command_answers");
        Path cache = client.gameDirectory.toPath().resolve("vividpaintings_cache");
        try (Stream<Path> files = Files.walk(cache)) {
            check("empty cache", files.noneMatch(Files::isRegularFile));
        }
        command("vividpaintings delete_player " + client.player.getGameProfile().getName() + " confirm");
        check("command deletes everything of a player", test.onServer(() -> PaintingServer.get().gallery().all().isEmpty()));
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
            GalleryEntry uploaded = test.upload("photo_12.jpg");
            GalleryEntry entry = new GalleryEntry(new UUID(6, 2), uploaded.artwork(), "Nice landscape", MALLORY, "Mallory", false, true, 4, 2, List.of(), 1,
                    uploaded.fileSize(), uploaded.previewSize(), "");
            test.onServer(() -> {
                PaintingServer.get().gallery().put(entry);
                test.receive(new Packets.Report(Optional.of(entry.id()), 0, "", "This is not a landscape at all, and it does not belong on this server"));
                return null;
            });

            open(new ReviewMenu(null));
            test.waitUntil("original", () -> test.hasButton(GUI + "action.approve"));
            test.settle();
            test.screenshot("menu_" + language + "_review");
            test.press(GUI + "review.reported");
            test.pause(500);
            test.press(GUI + "action.purge");
            test.settle();
            test.screenshot("menu_" + language + "_reported");
            test.press(GUI + "action.ban");
            test.press(GUI + "action.ban.confirm");
            test.press(GUI + "review.banned");
            test.pause(500);
            test.screenshot("menu_" + language + "_banned");
            test.press(GUI + "unban");
            test.pause(300);
            open(new ReportMenu(menu(), null, entry));
            test.screenshot("menu_" + language + "_report");
            openSettings();
            test.moveMouse(60, 80);
            // Tooltips only appear after a moment
            test.pause(700);
            test.screenshot("menu_" + language + "_config");
            test.press(GUI + "config.server");
            test.pause(500);
            test.screenshot("menu_" + language + "_config_server");
            test.moveMouse(0, 0);
            test.closeScreen();
        }
    }

    /**
     * Open the settings from the list of mods, with everything that other mods add to it
     * @param name Part of the file names
     */
    void photographModConfig(String name) throws Exception {
        Screen parent = test.onClient(() -> client.screen);
        test.onClient(() -> {
            client.setScreen(SelfTest.configScreen.apply(parent));
            return null;
        });
        test.pause(700);
        test.screenshot("mods_" + name);
        boolean own = test.onClient(() -> menu() instanceof ConfigMenu);
        SelfTest.LOGGER.info("RESULT settings in the list of mods ({}): {}", name, own ? "our own menu" : client.screen.getClass().getSimpleName());
        if (own) {
            test.press(GUI + "cancel");
            check("back to the list of mods", client.screen == parent);
            return;
        }

        // The mod `Configured` has its own buttons, the first one belongs to the settings of this computer
        int count = test.onClient(() -> iconButtons().size());
        check("lists of settings in Configured", count == 2);
        for (int i = 0; i < count; i++) {
            int index = i;
            test.onClient(() -> {
                client.setScreen(SelfTest.configScreen.apply(parent));
                return null;
            });
            test.pause(300);
            boolean first = test.onClient(() -> {
                AbstractWidget button = iconButtons().get(index);
                if (button.active) {
                    ((AbstractButton) button).onPress();
                }
                return button.active;
            });
            test.pause(500);
            test.screenshot("mods_" + name + "_" + i);
            check("list %d can be changed".formatted(i), first);

            // Change the first switch of the list and save it
            boolean smooth = Config.client().smoothCloseUp;
            boolean review = Config.server().reviewUploads;
            test.onClient(() -> {
                ((AbstractButton) allButtons().stream().filter(widget -> widget.getMessage().equals(CommonComponents.OPTION_OFF))
                        .findFirst().orElseThrow()).onPress();
                return null;
            });
            test.onClient(() -> {
                // The one on the left saves, the other one resets everything
                ((AbstractButton) iconButtons().stream().filter(widget -> widget.getY() > client.screen.height - 40).findFirst().orElseThrow()).onPress();
                return null;
            });
            test.pause(700);
            check("list %d was saved".formatted(i), Config.client().smoothCloseUp != smooth ^ Config.server().reviewUploads != review);
        }
        test.onClient(() -> {
            Config.change(Map.of(ConfigOption.find(ConfigOption.CLIENT, "smoothCloseUp"), false,
                    ConfigOption.find(ConfigOption.SERVER, "reviewUploads"), false));
            client.setScreen(parent);
            return null;
        });
    }

    /**
     * Helper to find all buttons of the screen, also the ones inside of lists
     */
    private List<AbstractWidget> allButtons() {
        List<AbstractWidget> found = new ArrayList<>();
        collect(client.screen, found);
        return found;
    }

    /**
     * Helper to find the buttons of `Configured` with an icon and a text, the text is only visible and not accessible for us
     */
    private List<AbstractWidget> iconButtons() {
        return allButtons().stream().filter(widget -> widget.getClass().getSimpleName().equals("IconButton") && widget.getWidth() > 40).toList();
    }

    /**
     * A helper function to search for buttons in all lists
     */
    private static void collect(ContainerEventHandler parent, List<AbstractWidget> found) {
        for (GuiEventListener child : parent.children()) {
            if (child instanceof AbstractButton button) {
                found.add(button);
            }
            if (child instanceof ContainerEventHandler container) {
                collect(container, found);
            }
        }
    }
}
