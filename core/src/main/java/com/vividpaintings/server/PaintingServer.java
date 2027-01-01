// `PaintingServer.java`: The server side of this mod, exists once per running server
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    private final UploadManager uploads;
    private final DownloadManager downloads;
    private final Map<UUID, Session> sessions = new HashMap<>();

    /**
     * What we have to remember about a player while they are online
     */
    private static final class Session {
        private final RateLimiter limiter;
        private User user;
        private Packets.GalleryRequest request; // The last request for a page that could not be answered yet
        private boolean warned; // Whether we already complained about invalid packets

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
        this.uploads = new UploadManager(this, platform, store, gallery);
        this.downloads = new DownloadManager(this, store, gallery);
        // Nothing can be cleaned up without a list of what is needed
        if (exists && !gallery.isLocked()) {
            store.deleteUnused(gallery.files());
        }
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

    /**
     * Finish everything and save the gallery
     */
    public void close() {
        for (UUID user : List.copyOf(sessions.keySet())) {
            playerLeft(user);
        }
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
     * Has to be called when a player leaves
     */
    public void playerLeft(UUID user) {
        uploads.cancel(user);
        downloads.cancel(user);
        sessions.remove(user);
    }

    /**
     * Handle a packet from a player
     */
    public void receive(User user, byte[] data) {
        Session session = sessions.computeIfAbsent(user.id(), id -> new Session(new RateLimiter(platform::nanoTime)));
        session.user = user;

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
        } else if (packet instanceof Packets.GalleryEdit p) {
            if (limiter.allows(RateLimiter.Kind.EDIT_GALLERY)) {
                editGallery(user, p);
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
            uploads.cancel(user.id());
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
        return user.hasPermissionLevel(Config.server().uploadPermissionLevel);
    }

    private static boolean isModerator(User user) {
        return user.hasPermissionLevel(Config.server().moderatorPermissionLevel);
    }

    /**
     * Helper to check whether a player can see and use a picture of the gallery
     */
    private static boolean canUse(User user, GalleryEntry entry) {
        return !entry.hidden() || entry.owner().equals(user.id()) || isModerator(user);
    }

    /**
     * Check whether a player may see a file, knowing its hash is not enough
     */
    boolean canSee(User user, String file) {
        List<GalleryEntry> entries = gallery.usersOf(file);
        // It was deleted, even if old paintings still try to show it
        if (entries.isEmpty()) return false;

        // Hidden pictures are still visible on paintings
        return entries.stream().anyMatch(entry -> canUse(user, entry)) || user.sees(file);
    }

    /**
     * Delete a file, but only if nobody needs it anymore
     * @return true if it was deleted, false if it is still needed
     */
    boolean deleteIfUnused(String file) {
        if (gallery.isLocked() || !gallery.usersOf(file).isEmpty() || uploads.isUsing(file)) return false;

        store.delete(file);
        return true;
    }

    /**
     * A helper function to send one page of the gallery
     */
    private void sendPage(User user, Packets.GalleryRequest request) {
        List<GalleryEntry> found = gallery.search(user.id(), isModerator(user), request.mine(), request.query());
        int size = Packets.GalleryPage.SIZE;
        int pages = Math.max(1, (found.size() + size - 1) / size);
        int page = Math.clamp(request.page(), 0, pages - 1);
        List<GalleryEntry> entries = found.subList(page * size, Math.min(found.size(), (page + 1) * size));
        user.send(Protocol.encode(new Packets.GalleryPage(entries, page, pages, canUpload(user), isModerator(user), Config.server().limits())));
    }

    /**
     * A helper function to hide, show or delete a gallery entry
     */
    private void editGallery(User user, Packets.GalleryEdit edit) {
        GalleryEntry entry = gallery.get(edit.entry());
        if (entry == null) return;

        if (!entry.owner().equals(user.id()) && !isModerator(user)) {
            VividPaintings.LOGGER.warn("{} tried to change picture {} without permission", nameOf(user), entry.id());
            return;
        }
        if (gallery.isLocked()) {
            user.showError("gallery_damaged");
            return;
        }

        switch (edit.action()) {
            case HIDE -> gallery.put(entry.withHidden(true));
            case SHOW -> gallery.put(entry.withHidden(false));
            case DELETE -> {
                gallery.remove(entry.id());
                VividPaintings.LOGGER.info("{} deleted picture '{}' of {}", nameOf(user), entry.name(), entry.ownerName());

                // The files can only be removed once nobody else uploaded the same image
                for (String file : entry.artwork().files()) {
                    if (deleteIfUnused(file)) {
                        for (User other : platform.users()) {
                            DownloadManager.sendGone(other, file);
                        }
                    }
                }
            }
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

        GalleryEntry entry = null;
        if (edit.entry().isPresent()) {
            entry = gallery.get(edit.entry().get());
            if (entry == null || !canUse(user, entry)) return;
        }
        if (!painting.isAllowedByOtherMods()) {
            user.showError("protected");
            answer(user, edit, painting);
            return;
        }

        // 2. The offset belongs to the block the client knows, but the painting could already hang on another one
        PaintingState previous = painting.state();
        long offsetX = edit.style().offsetX() + painting.block().distanceTo(edit.block(), previous.right()) * PaintingStyle.STEPS;
        long offsetY = edit.style().offsetY() + painting.block().distanceTo(edit.block(), previous.top()) * PaintingStyle.STEPS;
        if (Math.max(Math.abs(offsetX), Math.abs(offsetY)) > MAX_MOVE) {
            user.showError("too_far");
            answer(user, edit, painting);
            return;
        }

        // 3. Find a place for the new look, without any search if the player chose the exact position
        Artwork artwork = entry != null ? entry.artwork() : previous.artwork();
        int maxSteps = Config.server().maxAvoidBlocks * PaintingStyle.STEPS;
        PaintingState wanted = previous.withData(previous.data().withArtwork(artwork).withStyle(edit.style()));
        String error = place(painting, wanted, (int) offsetX, (int) offsetY, edit.exact() ? 0 : maxSteps);
        if (error != null) {
            user.showError(error);
            // At least show the new image in the old size, this can also fail as it can have another shape
            if (entry != null) {
                place(painting, previous.withArtwork(artwork), previous.style().offsetX(), previous.style().offsetY(), maxSteps);
            }
        }
        answer(user, edit, painting);
    }

    /**
     * A helper function to change a painting if there is a place for it
     * @return the name of the error, null if it worked
     */
    private static String place(WorldPainting painting, PaintingState wanted, int offsetX, int offsetY, int maxSteps) {
        SpaceFinder.Result result = SpaceFinder.find(painting, wanted, offsetX, offsetY, maxSteps);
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
     * Helper to tell a player how a painting really looks after their change
     */
    private static void answer(User user, Packets.EditPainting edit, WorldPainting painting) {
        PaintingState state = painting.state();
        user.send(Protocol.encode(new Packets.PaintingEdited(edit.id(), painting.block(), state.artwork(), state.style())));
    }
}
