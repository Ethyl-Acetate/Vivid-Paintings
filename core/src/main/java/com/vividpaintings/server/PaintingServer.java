// `PaintingServer.java`: The server side of this mod, exists once per running server
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.SpaceFinder;
import com.vividpaintings.painting.Wand;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/**
 * Must only be used on the main thread of the server
 */
public final class PaintingServer {
    // The largest offset that a player can ask for, in steps. This only keeps the numbers small, the real limit is the reach
    private static final int MAX_MOVE = 2 * PaintingStyle.MAX_OFFSET;

    private static PaintingServer instance;

    private final ServerPlatform platform;
    private final ImageStore store;
    private final Gallery gallery;
    private final PlayerLists lists;
    private final UploadManager uploads;
    private final DownloadManager downloads;
    private final Moderation moderation;
    private final Presets presets;
    private final ServerCommands commands = new ServerCommands(this);

    // Decodes images, which takes too long for the main thread. They need a lot of memory, so there is only one at a time
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("Vivid Paintings images").factory());

    private final Map<UUID, Session> sessions = new HashMap<>();

    /**
     * What we have to remember about a player while they are online
     */
    private static final class Session {
        private final RateLimiter limiter;
        private User user;
        private Packets.GalleryRequest request; // The last request for a page that could not be answered yet
        private boolean warned; // Whether we already complained about invalid packets
        private boolean watchesConfig; // Whether to tell them about changed settings

        private Session(RateLimiter limiter) {
            this.limiter = limiter;
        }
    }

    public PaintingServer(ServerPlatform platform) {
        this.platform = platform;
        this.store = new ImageStore(platform.directory());
        Path galleryFile = platform.directory().resolve("gallery.json");
        boolean exists = Files.exists(galleryFile);
        this.gallery = new Gallery(galleryFile, store.disk());
        this.lists = new PlayerLists(platform.directory().resolve("players"), store.disk());
        this.uploads = new UploadManager(this, platform, store, gallery);
        this.downloads = new DownloadManager(this, store, gallery);
        this.moderation = new Moderation(this, platform, store, gallery, worker);
        this.presets = new Presets(this, platform, store, gallery, worker);
        // Nothing can be cleaned up without a list of what is needed
        if (exists && !gallery.isLocked()) {
            store.deleteUnused(gallery.files(), count -> {
            });
        }
        presets.load();
    }

    /**
     * Has to be called when a server starts
     */
    public static void start(ServerPlatform platform) {
        stop();
        instance = new PaintingServer(platform);
    }

    /**
     * Has to be called when the server stops
     */
    public static void stop() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    /**
     * Get the running server
     * @return the server, null if there is none
     */
    public static PaintingServer get() {
        return instance;
    }

    public Gallery gallery() {
        return gallery;
    }

    public ImageStore store() {
        return store;
    }

    public Moderation moderation() {
        return moderation;
    }

    ServerPlatform platform() {
        return platform;
    }

    /**
     * Check whether there is space for more files, see `UploadManager.hasSpace`
     */
    boolean hasSpace(long size) {
        return uploads.hasSpace(size);
    }

    ServerCommands commands() {
        return commands;
    }

    /**
     * Delete all image files that do not belong to a picture of the gallery
     * @param done Gets the number of deleted files as soon as it is finished
     */
    void cleanUp(IntConsumer done) {
        Set<String> needed = gallery.files();
        needed.addAll(uploads.files());
        needed.addAll(presets.files());
        store.deleteUnused(needed, count -> platform.execute(() -> done.accept(count)));
    }

    /**
     * Finish everything and save the gallery
     */
    public void close() {
        for (UUID user : List.copyOf(sessions.keySet())) {
            playerLeft(user);
        }
        presets.close();
        moderation.close();
        worker.shutdown();
        gallery.saveAgain();
        store.close();
    }

    /**
     * Has to be called once per server tick
     */
    public void tick() {
        uploads.tick();
        downloads.tick();
        for (Session session : sessions.values()) {
            // Answer requests that came too fast, but only the last one
            if (session.request != null && session.limiter.allows(RateLimiter.Kind.SHOW_GALLERY)) {
                sendPage(session.user, session.request);
                session.request = null;
            }
        }
    }

    /**
     * Has to be called when a player joins
     */
    public void playerJoined(User user) {
        sendRules(user);
    }

    /**
     * Helper to tell a player the settings that their computer needs
     */
    private static void sendRules(User user) {
        user.send(Protocol.encode(new Packets.Rules(Config.server().maxAvoidBlocks)));
    }

    /**
     * Has to be called when a player leaves
     */
    public void playerLeft(UUID user) {
        uploads.cancel(user);
        downloads.cancel(user);
        sessions.remove(user);
    }

    /**
     * Helper to get what we remember about a player
     */
    private Session session(User user) {
        Session session = sessions.computeIfAbsent(user.id(), id -> new Session(new RateLimiter(platform::nanoTime)));
        session.user = user;
        return session;
    }

    /**
     * Handle a packet from a player
     */
    public void receive(User user, byte[] data) {
        Session session = session(user);
        Packet packet;
        try {
            packet = Protocol.decode(data, true);
        } catch (IOException e) {
            // Our own client never sends these. Only complain once, so nobody can fill the log
            if (!session.warned) {
                session.warned = true;
                VividPaintings.LOGGER.warn("Ignoring invalid packets of {}: {}", nameOf(user), e.getMessage());
            }
            return;
        }

        RateLimiter limiter = session.limiter;
        if (packet instanceof Packets.UploadChunk p) {
            uploads.receive(user, p.data());
        } else if (packet instanceof Packets.DownloadAck p) {
            downloads.acknowledge(user, p.bytes());
        } else if (packet instanceof Packets.FileRequest p) {
            if (!p.cached()) {
                downloads.request(user, p.file());
            } else if (limiter.allows(RateLimiter.Kind.CHECK_FILE) && !canSee(user, p.file())) {
                // The player only wants to know whether the image was deleted
                DownloadManager.sendGone(user, p.file());
            }
        } else if (packet instanceof Packets.GalleryRequest p) {
            session.request = p;
        } else if (packet instanceof Packets.EditPainting p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_PAINTING)) {
                editPainting(user, p);
            }
        } else if (packet instanceof Packets.EditSlides p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_PAINTING)) {
                editSlides(user, p);
            }
        } else if (packet instanceof Packets.LockPainting p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_PAINTING)) {
                lockPainting(user, p.entity());
            }
        } else if (packet instanceof Packets.MenuRequest p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_PAINTING)) {
                openMenu(user, p.entity());
            }
        } else if (packet instanceof Packets.WandMode p) {
            if (limiter.allows(RateLimiter.Kind.WAND)) {
                user.setWandMode(p.mode());
                user.send(Protocol.encode(new Packets.WandModeSet(p.id())));
            }
        } else if (packet instanceof Packets.EditTags p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_GALLERY)) {
                editTags(user, p);
            } else {
                user.showError("too_fast");
            }
        } else if (packet instanceof Packets.GalleryEdit p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_GALLERY)) {
                moderation.edit(user, p);
            } else {
                user.showError("too_fast");
            }
        } else if (packet instanceof Packets.GalleryUpdate p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_GALLERY)) {
                updateEntry(user, p);
            } else {
                user.showError("too_fast");
            }
        } else if (packet instanceof Packets.Favorite p) {
            if (limiter.allows(RateLimiter.Kind.FAVORITE)) {
                setFavorite(user, p);
            } else {
                user.showError("too_fast");
            }
        } else if (packet instanceof Packets.Report p) {
            String error = limiter.allows(RateLimiter.Kind.REPORT) ? moderation.report(user, p) : "too_fast";
            user.send(Protocol.encode(new Packets.ReportResult(error)));
        } else if (packet instanceof Packets.ReviewRequest p) {
            if (limiter.allows(RateLimiter.Kind.REVIEW)) {
                moderation.sendPage(user, p);
            }
        } else if (packet instanceof Packets.Unban p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_GALLERY) && user.hasPermission(Permission.DELETE_OTHERS)) {
                moderation.unban(Operator.of(user), p.hash());
            }
        } else if (packet instanceof Packets.ConfigRequest) {
            if (limiter.allows(RateLimiter.Kind.CONFIG)) {
                session.watchesConfig = true;
                sendConfig(user);
            }
        } else if (packet instanceof Packets.ConfigChange p) {
            if (limiter.allows(RateLimiter.Kind.CONFIG)) {
                changeConfig(user, p);
            } else {
                user.showError("too_fast");
            }
        } else if (packet instanceof Packets.UploadStart p) {
            if (limiter.allows(RateLimiter.Kind.UPLOAD)) {
                uploads.start(user, p);
            } else {
                UploadManager.reject(user, p, "too_fast");
            }
        } else if (packet instanceof Packets.UploadCancel) {
            uploads.cancelByPlayer(user);
        } else if (packet instanceof Packets.AttackPainting p) {
            WorldPainting painting = limiter.allows(RateLimiter.Kind.ATTACK) ? user.findPainting(p.entity()) : null;
            // If the normal attack worked as well, the painting does not exist anymore
            if (painting != null) {
                painting.attack();
            }
        }
    }

    private static String nameOf(User user) {
        return Names.clean(user.name(), Names.MAX_PLAYER);
    }

    boolean canUpload(User user) {
        return user.hasPermission(Permission.UPLOAD);
    }

    /**
     * Helper to check whether a player can change a painting, and to tell them if not
     */
    private static boolean checkEdit(User user, PaintingData painting) {
        if (!checkPermission(user, painting)) return false;
        if (!painting.locked()) return true;
        user.showError("locked");
        return false;
    }

    /**
     * Helper to check whether a player can change a painting as soon as it is not locked, and to tell them if not
     */
    private static boolean checkPermission(User user, PaintingData painting) {
        // 1. Their own paintings
        if (painting.owner().equals(user.id())) {
            if (user.hasPermission(Permission.EDIT_OWN)) return true;
            user.showError("edit_forbidden");
            return false;
        }

        // 2. Paintings of someone else
        if (user.hasPermission(Permission.EDIT_OTHERS)) return true;
        if (painting.owner().equals(PaintingData.NOBODY)) {
            user.showError("no_owner");
        } else {
            user.showError("not_owner", painting.ownerName());
        }
        return false;
    }

    /**
     * Helper to check whether a player can see and use a picture of the gallery
     */
    static boolean canUse(User user, GalleryEntry entry) {
        return entry.isPublic() || entry.owner().equals(user.id()) || Moderation.isModerator(user);
    }

    /**
     * Get an entry without anything that only moderators should know
     */
    static GalleryEntry visibleTo(User user, GalleryEntry entry) {
        return entry.similar().isEmpty() || Moderation.isModerator(user) ? entry : entry.withSimilar("");
    }

    /**
     * Check whether a player may see a file, knowing its hash is not enough
     */
    boolean canSee(User user, String file) {
        List<GalleryEntry> entries = gallery.usersOf(file);
        // It was deleted, even if old paintings still try to show it
        if (entries.isEmpty()) return false;

        // Hidden pictures are still visible on paintings, but not if nobody reviewed them yet
        return entries.stream().anyMatch(entry -> canUse(user, entry)) ||
               entries.stream().anyMatch(entry -> !entry.pending()) && user.sees(file);
    }

    /**
     * Take a file away from a player who is not allowed to see it anymore
     */
    void revoke(User user, String file) {
        downloads.cancel(user.id(), file);
        DownloadManager.sendGone(user, file);
    }

    /**
     * Delete a file, but only if nobody needs it anymore
     * @return true if it was deleted, false if it is still needed
     */
    boolean deleteIfUnused(String file) {
        if (gallery.isLocked() || !gallery.usersOf(file).isEmpty() || uploads.isUsing(file) || presets.files().contains(file)) return false;

        store.delete(file);
        return true;
    }

    /**
     * A helper function to send one page of the gallery
     */
    private void sendPage(User user, Packets.GalleryRequest request) {
        boolean moderator = Moderation.isModerator(user);
        List<UUID> favorites = lists.favorites(user.id());
        List<UUID> listed = request.search().tab() == GallerySearch.Tab.RECENT ? lists.recent(user.id()) : favorites;
        List<GalleryEntry> found = gallery.search(user.id(), moderator, request.search(), listed);
        int size = Packets.GalleryPage.SIZE;
        int pages = Math.max(1, (found.size() + size - 1) / size);
        int page = Math.clamp(request.page(), 0, pages - 1);
        List<GalleryEntry> entries = found.subList(page * size, Math.min(found.size(), (page + 1) * size)).stream()
                .map(entry -> visibleTo(user, entry)).toList();
        user.send(Protocol.encode(new Packets.GalleryPage(entries, entries.stream().map(GalleryEntry::id).filter(favorites::contains).toList(),
                gallery.tags(user.id(), moderator, Packets.GalleryPage.MAX_TAGS), page, pages, canUpload(user), moderator,
                user.hasPermission(Permission.DELETE_OTHERS), moderator ? moderation.openCases() : 0, Config.server().limits(),
                QuotaLimit.quotaOf(gallery, user))));
    }

    /**
     * A helper function to send the settings of the server to a player who wants to change them
     */
    private void sendConfig(User user) {
        boolean allowed = user.hasPermission(Permission.CONFIGURE);
        List<Packets.Setting> values = new ArrayList<>();
        if (allowed) {
            for (ConfigOption option : ConfigOption.SERVER) {
                values.add(new Packets.Setting(option.name(), ConfigOption.format(option.get(Config.current()))));
            }
        }
        user.send(Protocol.encode(new Packets.ServerConfig(allowed, values)));
    }

    /**
     * A helper function to handle that a player wants to change settings of the server
     */
    private void changeConfig(User user, Packets.ConfigChange change) {
        if (!user.hasPermission(Permission.CONFIGURE)) {
            VividPaintings.LOGGER.warn("{} ({}) tried to change the settings without permission", nameOf(user), user.id());
            user.showError("config_forbidden");
            return;
        }

        Map<ConfigOption, Object> values = new LinkedHashMap<>();
        for (Packets.Setting setting : change.values()) {
            ConfigOption option = ConfigOption.find(ConfigOption.SERVER, setting.name());
            Object value = option == null ? null : option.parse(setting.value());
            // The menu already checks this, so it is either a bug or a faked packet
            if (value == null) {
                user.showError("config_invalid", setting.name());
                return;
            }
            values.put(option, value);
        }
        changeConfig(Operator.of(user), values);
    }

    /**
     * Change settings of the server, they have an effect right away
     */
    void changeConfig(Operator operator, Map<ConfigOption, Object> values) {
        // 1. Write everything that really changes to the log
        for (Map.Entry<ConfigOption, Object> entry : values.entrySet()) {
            Object previous = entry.getKey().get(Config.current());
            if (!previous.equals(entry.getValue())) {
                VividPaintings.LOGGER.info("{} ({}) changed the setting {} from {} to {}", operator.name(), operator.id(),
                        entry.getKey().name(), ConfigOption.format(previous), ConfigOption.format(entry.getValue()));
            }
        }

        // 2. Change them, and tell everyone who could have the menu open
        Config.change(values);
        platform.settingsChanged();
        platform.users().forEach(PaintingServer::sendRules);
        for (Session session : sessions.values()) {
            if (session.watchesConfig) {
                sendConfig(session.user);
            }
        }
    }

    /**
     * A helper function to change the information about a gallery entry
     */
    private void updateEntry(User user, Packets.GalleryUpdate update) {
        GalleryEntry entry = gallery.get(update.entry());
        if (entry == null) return;

        if (!entry.owner().equals(user.id()) && !Moderation.isModerator(user)) {
            VividPaintings.LOGGER.warn("{} ({}) tried to change picture {} without permission", nameOf(user), user.id(), entry.id());
            return;
        }
        if (gallery.isLocked()) {
            user.showError("gallery_damaged");
            return;
        }

        GalleryEntry changed = entry.withInfo(update.name(), update.width(), update.height(), update.tags());
        if (changed.equals(entry)) return;
        gallery.put(changed);
        Operator.of(user).log("changed the information of '" + entry.name() + "', now it is", changed);
    }

    /**
     * A helper function to change the tags of several gallery entries at once
     */
    private void editTags(User user, Packets.EditTags edit) {
        if (gallery.isLocked()) {
            user.showError("gallery_damaged");
            return;
        }

        int changed = 0;
        List<String> full = new ArrayList<>();
        boolean moderator = Moderation.isModerator(user);
        for (UUID id : new LinkedHashSet<>(edit.entries())) {
            GalleryEntry entry = gallery.get(id);
            // The menu only offers pictures that the player can change, but one of them could be gone by now
            if (entry == null || !entry.owner().equals(user.id()) && !moderator) continue;

            GalleryEntry tagged = entry.withTags(edit.added(), edit.removed());
            if (tagged == null) {
                full.add(entry.name());
            } else if (!tagged.equals(entry)) {
                gallery.put(tagged);
                Operator.of(user).log("changed the tags of", tagged);
                changed++;
            }
        }
        user.send(Protocol.encode(new Packets.TagsEdited(changed, full)));
    }

    /**
     * A helper function to add a gallery entry to the favorites of a player or to remove it
     */
    private void setFavorite(User user, Packets.Favorite change) {
        if (!change.favorite()) {
            lists.removeFavorite(user.id(), change.entry());
            return;
        }

        GalleryEntry entry = gallery.get(change.entry());
        if (entry == null || !canUse(user, entry)) return;
        // Make space first. If the gallery is damaged, missing entries could come back after it is repaired
        if (!gallery.isLocked()) {
            lists.forgetMissing(user.id(), id -> gallery.get(id) != null);
        }
        if (!lists.addFavorite(user.id(), entry.id())) {
            user.showError("too_many_favorites");
        }
    }

    /**
     * A helper function to change the image or the look of a painting on the wall
     * <br>The player always gets an answer with the result, as it can be different from what they wanted
     */
    private void editPainting(User user, Packets.EditPainting edit) {
        // 1. Check whether the player may do this
        WorldPainting painting = user.findPainting(edit.entity());
        if (painting == null || !painting.isEditable()) return;
        if (!checkEdit(user, painting.state().data())) {
            answer(user, edit.id(), painting);
            return;
        }

        GalleryEntry entry = null;
        if (edit.entry().isPresent()) {
            entry = gallery.get(edit.entry().get());
            if (entry == null || !canUse(user, entry)) return;
        }
        if (!painting.isAllowedByOtherMods()) {
            user.showError("protected");
            answer(user, edit.id(), painting);
            return;
        }

        // 2. The offset belongs to the block the client knows, but the painting could already hang on another one
        PaintingState previous = painting.state();
        long offsetX = edit.style().offsetX() + painting.block().distanceTo(edit.block(), previous.right()) * PaintingStyle.STEPS;
        long offsetY = edit.style().offsetY() + painting.block().distanceTo(edit.block(), previous.top()) * PaintingStyle.STEPS;
        if (Math.max(Math.abs(offsetX), Math.abs(offsetY)) > MAX_MOVE) {
            user.showError("too_far");
            answer(user, edit.id(), painting);
            return;
        }

        // 3. Find a place for the new look, without any search if the player chose the exact position
        PaintingState pictured = entry != null ? previous.withData(previous.data().withPicture(entry)) : previous;
        int maxSteps = Config.server().maxAvoidBlocks * PaintingStyle.STEPS;
        PaintingState wanted = previous.withData(pictured.data().withStyle(edit.style()));
        String error = place(painting, wanted, (int) offsetX, (int) offsetY, edit.exact() ? 0 : maxSteps, true);
        if (error != null) {
            user.showError(error);
            // At least show the new image in the old size, this can also fail as it can have another shape
            if (entry != null) {
                place(painting, pictured, previous.style().offsetX(), previous.style().offsetY(), maxSteps, true);
            }
        }
        if (entry != null && painting.state().artwork().equals(entry.artwork())) {
            lists.use(user.id(), entry.id());
        }
        answer(user, edit.id(), painting);
    }

    /**
     * A helper function to change the images of a slideshow and when to switch between them
     * <br>The player always gets an answer with the result, like after `editPainting`
     */
    private void editSlides(User user, Packets.EditSlides edit) {
        WorldPainting painting = user.findPainting(edit.entity());
        if (painting == null || !painting.isEditable()) return;

        String error = changeSlides(user, painting, edit);
        if (error != null) {
            user.showError(error);
        }
        answer(user, edit.id(), painting);
    }

    /**
     * A helper function to do what `editSlides` needs
     * @return the name of the error, null if it worked or if the player already knows what is wrong
     */
    private String changeSlides(User user, WorldPainting painting, Packets.EditSlides edit) {
        // 1. Check whether the player may do this
        PaintingState state = painting.state();
        PaintingData data = state.data();
        if (!checkEdit(user, data)) return null;
        if (!data.has(PaintingData.Upgrade.SLIDESHOW)) return "slideshow_needed";
        if (!painting.isAllowedByOtherMods()) return "protected";

        // 2. Find the images. The ones that are already there can stay, even if their picture was hidden in the meantime
        List<Slide> slides = new ArrayList<>();
        List<GalleryEntry> added = new ArrayList<>();
        for (Packets.SlideChoice choice : edit.slides()) {
            Slide slide = data.findSlide(choice.image());
            GalleryEntry entry = slide != null ? null : choice.entry().map(gallery::get).orElse(null);
            if (entry != null && canUse(user, entry)) {
                slide = Slide.of(entry);
                added.add(entry);
            }
            if (slide != null) {
                slides.add(slide);
            }
        }
        // A painting without any image is not a slideshow, so the last one always stays
        if (slides.isEmpty()) return "picture_gone";

        // 3. Another first image can change the shape of the painting
        PaintingStyle style = data.style();
        PaintingState wanted = state.withData(data.withSlides(slides, edit.settings()));
        String error = place(painting, wanted, style.offsetX(), style.offsetY(), Config.server().maxAvoidBlocks * PaintingStyle.STEPS, true);
        if (error == null) {
            added.forEach(entry -> lists.use(user.id(), entry.id()));
        }
        return error;
    }

    /**
     * A helper function to change a painting if there is a place for it
     * @param placed Whether it already hangs there, and is not only about to be hung up
     * @return       the name of the error, null if it worked
     */
    static String place(WorldPainting painting, PaintingState wanted, int offsetX, int offsetY, int maxSteps, boolean placed) {
        SpaceFinder.Result result = SpaceFinder.find(painting, wanted, offsetX, offsetY, maxSteps, placed);
        SpaceFinder.Place place = result.place();
        if (place == null) return result.error();

        // Without any limits a painting could be moved around the whole world, also into the land of other players
        PaintingShape shape = PaintingShape.of(place.state(), place.block());
        boolean moved = !place.block().equals(painting.block()) || !shape.isSame(PaintingShape.of(painting.state(), painting.block()));
        if (moved) {
            if (!painting.isReachable(shape)) return "too_far";
            if (!painting.isAllowedAt(place.block(), place.state())) return "protected";
        }
        painting.place(place.block(), place.state());
        return null;
    }

    /**
     * Open the menu of a painting for a player who clicked on it, or tell them why they can not change it
     */
    public void openMenu(User user, int entity) {
        WorldPainting painting = user.findPainting(entity);
        if (painting != null && painting.isEditable() && checkEdit(user, painting.state().data())) {
            user.send(Protocol.encode(new Packets.OpenMenu(entity)));
        }
    }

    /**
     * A helper function to lock a painting, so nobody can change it by accident
     */
    private static void lockPainting(User user, int entity) {
        WorldPainting painting = user.findPainting(entity);
        if (painting == null || !painting.isEditable() || !checkEdit(user, painting.state().data())) return;
        if (!painting.isAllowedByOtherMods()) {
            user.showError("protected");
            return;
        }
        setLocked(user, painting, true);
    }

    /**
     * Helper to lock or unlock a painting after everything was checked
     */
    private static void setLocked(User user, WorldPainting painting, boolean locked) {
        PaintingState state = painting.state();
        painting.place(painting.block(), state.withData(state.data().withLocked(locked)));
        user.showMessage(locked ? "locked" : "unlocked");
    }

    /**
     * Find a place for a painting that a player is about to hang up
     * <br>It can already have an image and a size, so it has to avoid other paintings like after changing the size
     * @param painting The painting in front of the block that was clicked, it is not a part of the world yet
     * @return         true if it can be added to the world now, false if there is no place for it
     */
    public boolean hangUp(User user, WorldPainting painting) {
        String error = place(painting, painting.state(), 0, 0, Config.server().maxAvoidBlocks * PaintingStyle.STEPS, false);
        if (error == null) return true;

        user.showError(error);
        return false;
    }

    /**
     * Use a wand on a painting, dragging it or its edges to another place is up to the client
     * @return the wand afterwards, it only changes if it has to remember the painting
     */
    public Wand useWand(User user, int entity, Wand wand) {
        WorldPainting painting = user.findPainting(entity);
        if (painting == null || !painting.isEditable()) return wand;

        // 1. Everyone can see the painting, so everyone can copy it
        PaintingState state = painting.state();
        PaintingData data = state.data();
        PaintingStyle style = data.style();
        Wand.Mode mode = wand.mode();
        boolean blank = data.artwork().isBlank();
        if (mode.copies() && !wand.hasCopied()) {
            if (!blank) return wand.withCopied(data.asItem(true));
            user.showError("blank");
            return wand;
        }

        // 2. This is the only mode for paintings that are locked
        if (mode == Wand.Mode.LOCK) {
            if (checkPermission(user, data) && checkSpeed(user)) {
                setLocked(user, painting, !data.locked());
            }
            return wand;
        }

        // 3. Everything else changes it
        if (!checkEdit(user, data) || mode.drags()) return wand;
        if (mode == Wand.Mode.EDIT) {
            user.send(Protocol.encode(new Packets.OpenMenu(entity)));
            return wand;
        }
        if (blank && (mode == Wand.Mode.ROTATE || mode == Wand.Mode.MIRROR)) {
            user.showError("blank");
            return wand;
        }
        if (mode == Wand.Mode.FRAME && wand.frame().isEmpty() || mode == Wand.Mode.BACKGROUND && wand.background().isEmpty()) {
            user.showError("no_block");
            return wand;
        }
        if (mode == Wand.Mode.COPY && !data.canCopy(wand.copied())) {
            user.showError("slideshow_needed");
            return wand;
        }
        if (!checkSpeed(user)) return wand;

        // 4. Change it, this can also change its size
        PaintingData changed = switch (mode) {
            case COPY -> data.withContentOf(wand.copied());
            case COPY_STYLE -> data.withStyleOf(wand.copied());
            case ROTATE -> data.withStyle(style.turned());
            case MIRROR -> data.withStyle(style.mirrored());
            case FRAME -> data.withStyle(style.withFrame(wand.frame()));
            case BACKGROUND -> data.withStyle(style.withBackground(wand.background()));
            case EDIT, LOCK, MOVE, SCALE -> data;
        };
        String error = place(painting, state.withData(changed), style.offsetX(), style.offsetY(),
                Config.server().maxAvoidBlocks * PaintingStyle.STEPS, true);
        if (error != null) {
            user.showError(error);
        }
        return wand;
    }

    /**
     * Helper to check whether a player changes paintings too fast, and to tell them
     */
    private boolean checkSpeed(User user) {
        if (session(user).limiter.allows(RateLimiter.Kind.EDIT_PAINTING)) return true;
        user.showError("too_fast");
        return false;
    }

    /**
     * Helper to tell a player how a painting really looks after their change
     * @param id The number of the change
     */
    private static void answer(User user, int id, WorldPainting painting) {
        user.send(Protocol.encode(new Packets.PaintingEdited(id, painting.block(), painting.state().data())));
    }
}
