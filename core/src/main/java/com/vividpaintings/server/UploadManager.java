// `UploadManager.java`: Receives images from players, checks them and adds them to the gallery
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.ImageFormat;
import com.vividpaintings.image.ImageInfo;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.Quota;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public final class UploadManager {
    private static final long MEGABYTE = 1024 * 1024;

    // An upload ends if nothing arrives for this long, as it reserves space on the disk
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(60);

    private final PaintingServer owner;
    private final ServerPlatform platform;
    private final ImageStore store;
    private final Gallery gallery;

    // Every player can only upload one image at a time
    private final Map<UUID, Upload> uploads = new HashMap<>();

    /**
     * An upload in progress
     */
    private static final class Upload {
        private final User user;
        private final Packets.UploadStart start;
        private boolean waiting = true; // Whether we still look for existing files, no data is expected until then
        private int received; // Only used on the main thread
        private long lastActivity;
        private volatile int written;
        private volatile boolean cancelled;

        // Only used on the disk thread, null if the file is not needed
        private Part original;
        private Part preview;

        private Upload(User user, Packets.UploadStart start, long now) {
            this.user = user;
            this.start = start;
            this.lastActivity = now;
        }

        private int total() {
            return start.fileSize() + start.previewSize();
        }
    }

    /**
     * One of the two files of an upload while it is being written
     */
    private static final class Part {
        private final Path path;
        private final OutputStream out;
        private final Hash hash = new Hash();

        private Part(Path path) throws IOException {
            this.path = path;
            this.out = Files.newOutputStream(path);
        }

        /**
         * Append data, the hash is calculated on the way so the file does not have to be read again for it
         */
        private void write(byte[] data, int offset, int length) throws IOException {
            out.write(data, offset, length);
            hash.add(data, offset, length);
        }

        /**
         * Check the complete file, the pixels are not decoded for this, so big images can not slow it down
         * @return what is known about the image
         * @throws IOException if it is not the announced file, or if it contains anything else than an image
         */
        private ImageInfo check(String expectedHash, int width, int height) throws IOException {
            out.close();
            if (!hash.finish().equals(expectedHash)) throw new IOException("The hash does not match");

            ImageInfo info = ImageFile.check(Files.readAllBytes(path)).info();
            if (info.width() != width || info.height() != height) throw new IOException("The size does not match");
            return info;
        }

        private void delete() {
            try {
                out.close();
                Files.deleteIfExists(path);
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Could not delete a temporary file", e);
            }
        }
    }

    UploadManager(PaintingServer owner, ServerPlatform platform, ImageStore store, Gallery gallery) {
        this.owner = owner;
        this.platform = platform;
        this.store = store;
        this.gallery = gallery;
    }

    /**
     * Start an upload, or finish it right away if the server already has the same files
     */
    void start(User user, Packets.UploadStart start) {
        cancel(user.id());

        // 1. Validate whether the upload is allowed
        GalleryEntry known = findKnown(user, start, false);
        boolean previewKnown = !start.artwork().hasPreview() || findKnown(user, start, true) != null;
        boolean complete = known != null && previewKnown;
        String error = validate(user, start, complete);
        if (error != null) {
            reject(user, start, error);
            return;
        }

        Upload upload = new Upload(user, start, platform.nanoTime());
        uploads.put(user.id(), upload);

        // 2. Find out which files the player does not have to send
        store.disk().execute(() -> {
            int skip = 0;
            if (known != null && Files.exists(store.path(start.artwork().hash()))) {
                boolean all = complete && (!start.artwork().hasPreview() || Files.exists(store.path(start.artwork().preview())));
                skip = all ? upload.total() : start.fileSize();
            }
            upload.written = skip;
            platform.execute(() -> proceed(upload, upload.written));
        });
    }

    /**
     * A helper function to ask for the data that is missing
     * @param known The number of bytes at the start that are not needed
     */
    private void proceed(Upload upload, int known) {
        if (upload.cancelled) return;

        if (known == upload.total()) {
            finish(upload);
            return;
        }
        upload.waiting = false;
        upload.received = known;
        upload.lastActivity = platform.nanoTime();
        upload.user.send(Protocol.encode(new Packets.UploadProgress(upload.start.id(), known)));
    }

    /**
     * Helper to search for an existing picture with the same image
     * <br>It only counts if the player is allowed to see it. Otherwise this would tell whether someone else uploaded an image,
     * and give access to hidden images to everyone who knows the hash
     * @param preview Whether the preview has to be the same too, it can be a bit different if it was made by another version of this mod
     * @return        the entry if found, null if not
     */
    private GalleryEntry findKnown(User user, Packets.UploadStart start, boolean preview) {
        Artwork artwork = start.artwork();
        if (!owner.canSee(user, artwork.hash())) return null;

        for (GalleryEntry entry : gallery.usersOf(artwork.hash())) {
            Artwork other = entry.artwork();
            boolean same = other.hash().equals(artwork.hash()) && other.width() == artwork.width() && other.height() == artwork.height() &&
                           other.alpha() == artwork.alpha() && entry.fileSize() == start.fileSize();
            if (preview) {
                same &= other.preview().equals(artwork.preview()) && entry.previewSize() == start.previewSize();
            }
            if (same) return entry;
        }
        return null;
    }

    /**
     * A helper function to check whether an upload is allowed
     * @param known Whether it needs no additional space, as the server already has the files
     * @return      the name of the reason if not, null if it is
     */
    private String validate(User user, Packets.UploadStart start, boolean known) {
        Config.Server config = Config.server();
        ImageLimits limits = config.limits();
        Artwork artwork = start.artwork();

        // 1. Is the image valid? The menu of the player already checks the limits and explains them
        if (!owner.canUpload(user)) return "no_permission";
        if (owner.moderation().isBanned(artwork)) return "banned";
        if (artwork.isBlank() || start.fileSize() < 1 || start.fileSize() > limits.maxFileSize()) return "invalid";
        if (!limits.allows(artwork.width(), artwork.height())) return "invalid";
        if (start.fileSize() > ImageLimits.maxFileSize(artwork.width(), artwork.height())) return "invalid";

        // 2. A preview has to exist exactly when the image needs one
        int level = Pyramid.previewLevel(artwork.width(), artwork.height());
        long maxPreview = ImageLimits.maxFileSize(Pyramid.sizeAt(artwork.width(), level), Pyramid.sizeAt(artwork.height(), level));
        boolean previewValid = artwork.hasPreview() ? start.previewSize() > 0 && start.previewSize() <= maxPreview : start.previewSize() == 0;
        if (!previewValid) return "invalid";

        // 3. Is there enough space?
        if (gallery.isLocked()) return "gallery_damaged";
        long size = (long) start.fileSize() + start.previewSize();
        Quota quota = QuotaLimit.quotaOf(gallery, user);
        if (!quota.allowsImage()) return "too_many";
        if (!quota.allowsSize(size)) return "quota";
        if (known) return null;

        return hasSpace(size) ? null : "server_full";
    }

    /**
     * Check whether the server has enough space for more files
     * @param size Their size in bytes
     */
    boolean hasSpace(long size) {
        // Uploads in progress will need their space too
        long reserved = 0;
        for (Upload upload : uploads.values()) {
            reserved += upload.total();
        }
        return gallery.totalSize() + reserved + size <= Config.server().maxMegabytesTotal * MEGABYTE;
    }

    /**
     * Receive the next part
     */
    void receive(User user, byte[] data) {
        Upload upload = uploads.get(user.id());
        // The upload can be cancelled while packets are still on their way
        if (upload == null || upload.waiting || data.length == 0) return;

        // The player has to wait until we confirmed enough data, otherwise everything would pile up in our memory
        boolean tooFast = upload.received - upload.written > Packets.WINDOW + Packets.CHUNK;
        if (tooFast || data.length > upload.total() - upload.received) {
            abort(upload, "invalid");
            return;
        }
        upload.received += data.length;
        upload.lastActivity = platform.nanoTime();

        store.disk().execute(() -> {
            if (upload.cancelled) return;

            try {
                write(upload, data);
                int written = upload.written;
                boolean complete = written == upload.total();
                if (complete) {
                    commit(upload);
                }
                platform.execute(() -> {
                    if (complete) {
                        finish(upload);
                    } else if (!upload.cancelled) {
                        upload.user.send(Protocol.encode(new Packets.UploadProgress(upload.start.id(), written)));
                    }
                });
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Upload of {} failed: {}", Names.clean(upload.user.name(), Names.MAX_PLAYER), e.getMessage());
                platform.execute(() -> abort(upload, "invalid"));
            }
        });
    }

    /**
     * A helper function to append data, first to the original and then to the preview
     */
    private void write(Upload upload, byte[] data) throws IOException {
        // One part can contain the end of the original and the start of the preview
        int first = Math.clamp(upload.start.fileSize() - upload.written, 0, data.length);
        if (first > 0) {
            if (upload.original == null) {
                upload.original = new Part(store.createTemporary());
            }
            upload.original.write(data, 0, first);
        }
        if (first < data.length) {
            if (upload.preview == null) {
                upload.preview = new Part(store.createTemporary());
            }
            upload.preview.write(data, first, data.length - first);
        }
        upload.written += data.length;
    }

    /**
     * A helper function to check a complete upload and move it to its final place
     */
    private void commit(Upload upload) throws IOException {
        Artwork artwork = upload.start.artwork();
        if (upload.original != null) {
            ImageInfo info = upload.original.check(artwork.hash(), artwork.width(), artwork.height());
            if (artwork.alpha() && !info.alpha()) throw new IOException("The image can not be transparent");
        }
        if (upload.preview != null) {
            int level = Pyramid.previewLevel(artwork.width(), artwork.height());
            ImageInfo info = upload.preview.check(artwork.preview(), Pyramid.sizeAt(artwork.width(), level), Pyramid.sizeAt(artwork.height(), level));
            if (info.format() != ImageFormat.PNG) throw new IOException("The preview has the wrong format");
        }

        // Only keep the files once both are valid
        if (upload.original != null) {
            store.commit(upload.original.path, artwork.hash());
        }
        if (upload.preview != null) {
            store.commit(upload.preview.path, artwork.preview());
        }
    }

    /**
     * Stop the upload because the player does not want it anymore, and confirm it
     * <br>If it is already finished, the player gets no other answer than its result. So every upload has exactly one result
     */
    void cancelByPlayer(User user) {
        Upload upload = uploads.get(user.id());
        if (upload != null) {
            abort(upload, "cancelled");
        }
    }

    /**
     * Stop the upload of a player if there is one, without telling them
     */
    void cancel(UUID user) {
        Upload upload = uploads.get(user);
        if (upload != null) {
            discard(upload);
        }
    }

    /**
     * Stop uploads that do not continue
     */
    void tick() {
        if (uploads.isEmpty()) return;

        long now = platform.nanoTime();
        for (Upload upload : new ArrayList<>(uploads.values())) {
            // If everything arrived, we are the ones who need time
            boolean expectsData = !upload.waiting && upload.received < upload.total();
            if (expectsData && now - upload.lastActivity > TIMEOUT) {
                abort(upload, "timeout");
            }
        }
    }

    /**
     * Check whether an upload in progress needs a file, or is about to add it
     */
    boolean isUsing(String file) {
        return uploads.values().stream().anyMatch(upload -> upload.start.artwork().uses(file));
    }

    /**
     * Get the hashes of all files that belong to uploads in progress
     */
    Set<String> files() {
        return uploads.values().stream().flatMap(upload -> upload.start.artwork().files().stream()).collect(Collectors.toSet());
    }

    /**
     * A helper function to continue with an upload whose files are complete
     */
    private void finish(Upload upload) {
        if (isStopped(upload)) return;

        // This can take a moment, as the server has to decode the image. Usually there is nothing to compare it with
        owner.moderation().findSimilar(upload.start.artwork().hash(), similar -> publish(upload, similar));
    }

    /**
     * Helper to check whether an upload can not be finished anymore
     */
    private boolean isStopped(Upload upload) {
        // The player might have left or started another upload in the meantime
        if (upload.cancelled) return true;
        // A moderator could have banned it while it was arriving
        if (!owner.moderation().isBanned(upload.start.artwork())) return false;
        abort(upload, "banned");
        return true;
    }

    /**
     * A helper function to add a finished upload to the gallery
     * @param similar A banned image that looks nearly the same, null if there is none
     */
    private void publish(Upload upload, BannedImage similar) {
        if (isStopped(upload)) return;

        User user = upload.user;
        Packets.UploadStart start = upload.start;
        uploads.remove(user.id());
        // Moderators would only have to approve their own pictures. But if it looks like a banned image, they should know about it
        boolean pending = similar != null || Config.server().reviewUploads && !Moderation.isModerator(user);
        GalleryEntry entry = new GalleryEntry(UUID.randomUUID(), start.artwork(), start.name().isEmpty() ? "?" : start.name(),
                user.id(), Names.clean(user.name(), Names.MAX_PLAYER), start.hidden(), pending, start.width(), start.height(),
                start.tags(), System.currentTimeMillis(), start.fileSize(), start.previewSize(), similar == null ? "" : similar.hash());
        gallery.put(entry);
        user.send(Protocol.encode(new Packets.UploadResult(start.id(), Optional.of(PaintingServer.visibleTo(user, entry)), "")));
        Operator.of(user).log("uploaded", entry);
        if (pending) {
            owner.moderation().addedPending(user, similar);
        }
    }

    private void abort(Upload upload, String error) {
        if (upload.cancelled) return;

        discard(upload);
        reject(upload.user, upload.start, error);
    }

    /**
     * A helper function to end an upload and to remove everything that already arrived
     */
    private void discard(Upload upload) {
        upload.cancelled = true;
        uploads.remove(upload.user.id());
        store.disk().execute(() -> {
            for (Part part : new Part[]{upload.original, upload.preview}) {
                if (part != null) {
                    part.delete();
                }
            }
        });

        // The files could already be at their final place, but the gallery will never know about them
        for (String file : upload.start.artwork().files()) {
            owner.deleteIfUnused(file);
        }
    }

    /**
     * Tell a player that an upload failed
     * @param error The name of the reason
     */
    static void reject(User user, Packets.UploadStart start, String error) {
        user.send(Protocol.encode(new Packets.UploadResult(start.id(), Optional.empty(), error)));
    }
}
