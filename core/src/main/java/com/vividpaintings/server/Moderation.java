// `Moderation.java`: Everything that keeps unwanted images away: reviews, reports, deleted and banned images
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.ImageReport;
import com.vividpaintings.painting.Slide;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Must only be used on the main thread of the server
 */
public final class Moderation {
    // The maximum number of reports about the same picture, more would not tell anything new
    static final int MAX_REPORTS = 10;

    // The maximum number of pictures a player can report before someone takes care of them
    static final int MAX_REPORTS_PER_PLAYER = 50;

    private final PaintingServer owner;
    private final ServerPlatform platform;
    private final Gallery gallery;

    private final Map<UUID, List<ImageReport>> reports = new LinkedHashMap<>(); // The key is the ID of the gallery entry
    private final ListFile<Reported> reportFile;
    private final Map<String, BannedImage> banned = new LinkedHashMap<>(); // The key is the hash of the original file
    private final ListFile<BannedImage> bannedFile;

    /**
     * All reports about one picture, as they are saved
     */
    private record Reported(UUID entry, List<ImageReport> reports) {
        // How the reports about a picture are saved
        private static final Schema<Reported> SCHEMA = Schema.<Reported>builder()
                .require("Entry", Type.uuid(), Reported::entry)
                .require("Reports", Type.list(ImageReport.SCHEMA, MAX_REPORTS), Reported::reports)
                .build(v -> new Reported(v.next(), v.next()));
    }

    /**
     * Constructor
     * <br>Loads the reports and the banned images
     */
    Moderation(PaintingServer owner, ServerPlatform platform, ImageStore store, Gallery gallery) {
        this.owner = owner;
        this.platform = platform;
        this.gallery = gallery;
        this.reportFile = new ListFile<>(platform.directory().resolve("reports.json"), Reported.SCHEMA, store.disk());
        this.bannedFile = new ListFile<>(platform.directory().resolve("banned.json"), BannedImage.SCHEMA, store.disk());
        reportFile.load().forEach(reported -> reports.put(reported.entry, new ArrayList<>(reported.reports)));
        bannedFile.load().forEach(image -> banned.put(image.hash(), image));
    }

    /**
     * Check whether a player can see what other players hide, and take care of reviews and reports
     */
    static boolean isModerator(User user) {
        return user.hasPermission(Permission.MODERATE);
    }

    // ---------- Reports ----------

    private void saveReports() {
        reportFile.save(reports.entrySet().stream().map(entry -> new Reported(entry.getKey(), entry.getValue())).toList());
    }

    /**
     * Handle the report of a player
     * @return the name of the error, empty if the report was accepted
     */
    String report(User user, Packets.Report report) {
        // 1. Find out which picture they mean
        GalleryEntry entry = find(user, report);
        if (entry == null) return "picture_gone";
        if (entry.owner().equals(user.id())) return "own_picture";
        if (report.reason().isEmpty()) return "no_reason";

        // 2. Everyone only has one report per picture, a new one replaces it
        List<ImageReport> others = new ArrayList<>(reports.getOrDefault(entry.id(), Collections.emptyList()));
        boolean replaced = others.removeIf(other -> other.reporter().equals(user.id()));
        if (!replaced) {
            if (others.size() >= MAX_REPORTS) return "enough_reports";
            long open = reports.values().stream().filter(list -> list.stream().anyMatch(other -> other.reporter().equals(user.id()))).count();
            if (open >= MAX_REPORTS_PER_PLAYER) return "too_many_reports";
        }

        // 3. Save it
        boolean first = reports.isEmpty();
        Operator reporter = Operator.of(user);
        others.add(new ImageReport(user.id(), reporter.name(), report.reason(), System.currentTimeMillis()));
        reports.put(entry.id(), others);
        saveReports();
        reporter.log("reported because of '" + report.reason() + "':", entry);
        if (first) {
            tellModerators("new_report", user);
        }
        return "";
    }

    /**
     * A helper function to find the picture of a report, the player has to be able to see it
     * @return the gallery entry, null if it does not exist anymore
     */
    private GalleryEntry find(User user, Packets.Report report) {
        if (report.entry().isPresent()) {
            GalleryEntry entry = gallery.get(report.entry().get());
            return entry != null && PaintingServer.canUse(user, entry) ? entry : null;
        }

        // A slideshow could already show another image, so the player has to tell us which one they mean
        WorldPainting painting = user.findPainting(report.entity());
        Slide slide = painting == null ? null : painting.state().data().findSlide(report.image());
        if (slide == null || !owner.canSee(user, report.image())) return null;
        // Several players could have uploaded the same image, prefer the one whose picture was used for the painting
        return gallery.usersOf(report.image()).stream().filter(entry -> entry.artwork().equals(slide.artwork()) && !entry.pending())
                .min(Comparator.comparing(entry -> !entry.owner().equals(slide.uploader()))).orElse(null);
    }

    /**
     * Helper to tell all moderators that there is something to do
     * @param message The name of the message
     * @param except  The player who caused it
     */
    private void tellModerators(String message, User except) {
        for (User user : platform.users()) {
            if (!user.id().equals(except.id()) && isModerator(user)) {
                user.showMessage(message);
            }
        }
    }

    // ---------- Reviews ----------

    /**
     * Has to be called after a picture was uploaded that nobody else can see yet
     */
    void addedPending(User uploader) {
        uploader.showMessage("pending");
        // Only for the first one, otherwise someone who uploads many images would annoy them
        if (gallery.pending().size() == 1) {
            tellModerators("new_pending", uploader);
        }
    }

    /**
     * Get the number of pictures that a moderator should look at
     */
    public int openCases() {
        return gallery.pending().size() + reported().size();
    }

    /**
     * Helper to get all pictures with reports, the ones with the most reports first
     */
    private List<GalleryEntry> reported() {
        return reports.entrySet().stream().sorted(Comparator.comparingInt(entry -> -entry.getValue().size()))
                .map(entry -> gallery.get(entry.getKey())).filter(Objects::nonNull).toList();
    }

    /**
     * Answer the request for one page of the review menu
     */
    void sendPage(User user, Packets.ReviewRequest request) {
        if (!isModerator(user)) return;

        // 1. Find the right page, pictures are shown one after another
        Packets.ReviewPage.Tab tab = request.tab();
        List<GalleryEntry> entries = switch (tab) {
            case PENDING -> gallery.pending();
            case REPORTED -> reported();
            case BANNED -> Collections.emptyList();
        };
        int size = Packets.ReviewPage.BANNED_SIZE;
        int pages = Math.max(1, tab == Packets.ReviewPage.Tab.BANNED ? (banned.size() + size - 1) / size : entries.size());
        int page = Math.clamp(request.page(), 0, pages - 1);

        // 2. Collect its content
        Optional<GalleryEntry> entry = entries.isEmpty() ? Optional.empty() : Optional.of(entries.get(page));
        List<BannedImage> images = new ArrayList<>();
        if (tab == Packets.ReviewPage.Tab.BANNED) {
            images.addAll(banned.values());
            // The last one is the most interesting one
            Collections.reverse(images);
            images = images.subList(page * size, Math.min(images.size(), (page + 1) * size));
        }
        user.send(Protocol.encode(new Packets.ReviewPage(tab, page, pages, gallery.pending().size(), reported().size(),
                user.hasPermission(Permission.DELETE_OTHERS), entry,
                entry.map(value -> reports.get(value.id())).orElse(Collections.emptyList()), images)));
    }

    // ---------- Changes ----------

    /**
     * Handle that a player wants to change or to remove a picture
     */
    void edit(User user, Packets.GalleryEdit edit) {
        GalleryEntry entry = gallery.get(edit.entry());
        if (entry == null) return;

        // 1. Check whether the player may do this
        Packets.GalleryEdit.Action action = edit.action();
        boolean own = entry.owner().equals(user.id());
        boolean allowed = switch (action) {
            case HIDE, SHOW -> own || isModerator(user);
            case APPROVE, DISMISS -> isModerator(user);
            case DELETE -> own || user.hasPermission(Permission.DELETE_OTHERS);
            // These also affect the pictures of other players
            case PURGE, BAN -> user.hasPermission(Permission.DELETE_OTHERS);
        };
        Operator operator = Operator.of(user);
        if (!allowed || !PaintingServer.canUse(user, entry)) {
            VividPaintings.LOGGER.warn("{} ({}) tried to change picture {} without permission", operator.name(), operator.id(), entry.id());
            return;
        }
        if (gallery.isLocked()) {
            user.showError("gallery_damaged");
            return;
        }

        // 2. Do it
        switch (action) {
            case HIDE -> gallery.put(entry.withHidden(true));
            case SHOW -> gallery.put(entry.withHidden(false));
            case APPROVE -> approve(operator, entry);
            case DISMISS -> {
                if (reports.remove(entry.id()) != null) {
                    saveReports();
                    operator.log("dismissed the reports about", entry);
                }
            }
            case DELETE -> delete(operator, "deleted", List.of(entry));
            case PURGE -> purge(operator, entry.artwork().hash());
            case BAN -> ban(operator, entry.artwork().hash());
        }
    }

    /**
     * A helper function to let everyone see a new picture
     */
    private void approve(Operator operator, GalleryEntry entry) {
        if (!entry.pending()) return;

        gallery.put(entry.withPending(false));
        operator.log("approved", entry);
        // It can already hang on a wall, where nobody else could see it until now
        for (User user : platform.users()) {
            for (String file : entry.artwork().files()) {
                if (owner.canSee(user, file)) {
                    user.send(Protocol.encode(new Packets.FileAvailable(file)));
                }
            }
        }
    }

    /**
     * Remove pictures from the gallery, together with their reports and the files that nobody else uses
     * @param action How it is called in the log
     */
    private void delete(Operator operator, String action, Collection<GalleryEntry> entries) {
        // 1. Remove the entries, an image can belong to several of them
        Set<String> files = new LinkedHashSet<>();
        boolean reported = false;
        for (GalleryEntry entry : entries) {
            gallery.remove(entry.id());
            reported |= reports.remove(entry.id()) != null;
            files.addAll(entry.artwork().files());
            operator.log(action, entry);
        }
        if (reported) {
            saveReports();
        }

        // 2. Remove the files. If someone else uploaded the same image, it could still be hidden or wait for a review
        for (String file : files) {
            owner.deleteIfUnused(file);
            for (User user : platform.users()) {
                if (!owner.canSee(user, file)) {
                    owner.revoke(user, file);
                }
            }
        }
    }

    /**
     * Delete an image completely, no matter how many players uploaded it
     * @param hash The hash of the original
     * @return     the number of pictures that showed it
     */
    int purge(Operator operator, String hash) {
        List<GalleryEntry> entries = withOriginal(hash);
        delete(operator, "deleted", entries);
        return entries.size();
    }

    /**
     * Helper to get all pictures with the same original
     */
    private List<GalleryEntry> withOriginal(String hash) {
        return gallery.usersOf(hash).stream().filter(entry -> entry.artwork().hash().equals(hash)).toList();
    }

    /**
     * Delete an image completely, and do not let anyone upload it again
     * @param hash The hash of the original, it does not have to be in the gallery
     * @return     the number of pictures that showed it
     */
    int ban(Operator operator, String hash) {
        List<GalleryEntry> entries = withOriginal(hash);
        if (!banned.containsKey(hash)) {
            GalleryEntry first = entries.isEmpty() ? null : entries.get(0);
            banned.put(hash, new BannedImage(hash, first == null ? "" : first.name(), first == null ? Slide.NOBODY : first.owner(),
                    first == null ? "" : first.ownerName(), operator.name(), System.currentTimeMillis()));
            bannedFile.save(banned.values());
            VividPaintings.LOGGER.info("{} ({}) banned image {}", operator.name(), operator.id(), hash);
        }
        delete(operator, "deleted", entries);
        return entries.size();
    }

    /**
     * Allow everyone to upload an image again
     * @return true if it was banned
     */
    boolean unban(Operator operator, String hash) {
        BannedImage image = banned.remove(hash);
        if (image == null) return false;

        bannedFile.save(banned.values());
        VividPaintings.LOGGER.info("{} ({}) unbanned image {} of {} ({})", operator.name(), operator.id(), hash, image.uploaderName(), image.uploader());
        return true;
    }

    /**
     * Delete everything a player uploaded, pictures of others with the same images stay
     * @return the number of pictures
     */
    int deleteAll(Operator operator, UUID player) {
        List<GalleryEntry> entries = gallery.ofPlayer(player);
        delete(operator, "deleted", entries);
        return entries.size();
    }

    /**
     * Check whether an upload contains a banned image, it could also be hidden in the preview
     */
    boolean isBanned(Artwork artwork) {
        return artwork.files().stream().anyMatch(banned::containsKey);
    }

    /**
     * Get all banned images, the newest one is the last one
     */
    public Collection<BannedImage> banned() {
        return Collections.unmodifiableCollection(banned.values());
    }
}
