// `UploadManager.java`: Receives images from players, checks them and adds them to the gallery
package com.vividpaintings.server;

import com.vividpaintings.Artwork;
import com.vividpaintings.Config;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.network.Payloads;
import net.minecraft.entity.player.ServerPlayerEntity;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class UploadManager {
    // The largest preview, four bytes per pixel plus some space for headers
    private static final int MAX_PREVIEW_SIZE = Pyramid.PREVIEW * Pyramid.PREVIEW * 4 + 64 * 1024;

    private final PaintingServer owner;

    // Every player can only upload one image at a time
    private final Map<UUID, Upload> uploads = new HashMap<>();

    /**
     * An upload in progress
     */
    private static final class Upload {
        private final Payloads.UploadStart start;
        private int received; // Only used on the main thread
        private volatile boolean cancelled;

        // Only used on the disk thread
        private Path file;
        private Path preview;
        private int written;

        private Upload(Payloads.UploadStart start) {
            this.start = start;
        }

        private int total() {
            return start.fileSize() + start.previewSize();
        }
    }

    public UploadManager(PaintingServer owner) {
        this.owner = owner;
    }

    /**
     * Start an upload, or finish it right away if the server already has the same file
     */
    public void start(ServerPlayerEntity player, Payloads.UploadStart start) {
        cancel(player);

        // 1. Validate whether the upload is allowed
        String error = validate(player, start);
        if (error != null) {
            fail(player, error);
            return;
        }

        Upload upload = new Upload(start);
        uploads.put(player.getUUID(), upload);

        // 2. Check if the file is already there
        String hash = start.artwork().hash();
        owner.store().disk().execute(() -> {
            boolean known = Files.exists(owner.store().path(hash, true)) &&
                            (!start.artwork().hasPreview() || Files.exists(owner.store().path(hash, false)));
            if (known) {
                // Yes, then check that the player told the truth about it
                boolean valid = hasSize(owner.store().path(hash, true), start.artwork(), 0);
                owner.server().execute(() -> {
                    if (valid) {
                        finish(player, upload);
                    } else {
                        abort(player, upload, "invalid");
                    }
                });
            } else {
                // No, then ask for the data
                owner.server().execute(() -> {
                    if (!upload.cancelled) {
                        Platform.get().sendToPlayer(player, new Payloads.UploadProgress(0));
                    }
                });
            }
        });
    }

    /**
     * Receive the next part
     */
    public void receive(ServerPlayerEntity player, byte[] data) {
        Upload upload = uploads.get(player.getUUID());
        // The upload can be cancelled while packets are still on their way
        if (upload == null || data.length == 0) return;

        if (data.length > upload.total() - upload.received) {
            abort(player, upload, "invalid");
            return;
        }
        upload.received += data.length;

        owner.store().disk().execute(() -> {
            if (upload.cancelled) return;

            try {
                write(upload, data);
                int written = upload.written;
                boolean complete = written == upload.total();
                if (complete) {
                    commit(upload);
                }
                owner.server().execute(() -> {
                    if (complete) {
                        finish(player, upload);
                    } else if (!upload.cancelled) {
                        Platform.get().sendToPlayer(player, new Payloads.UploadProgress(written));
                    }
                });
            } catch (IOException e) {
                VividPaintings.LOGGER.warn("Upload of {} failed: {}", player.getScoreboardName(), e.getMessage());
                deleteFiles(upload);
                owner.server().execute(() -> abort(player, upload, "invalid"));
            }
        });
    }

    /**
     * Stop the upload of a player if there is one
     */
    public void cancel(ServerPlayerEntity player) {
        Upload upload = uploads.remove(player.getUUID());
        if (upload != null) {
            upload.cancelled = true;
            owner.store().disk().execute(() -> deleteFiles(upload));
        }
    }

    /**
     * A helper function to check whether an upload is allowed
     * @return the reason if not, null if it is
     */
    private String validate(ServerPlayerEntity player, Payloads.UploadStart start) {
        Config.Server config = Config.server();
        Artwork artwork = start.artwork();

        if (!PaintingServer.canUpload(player)) return "no_permission";
        if (owner.gallery().countOf(player.getUUID()) >= config.maxImagesPerPlayer) return "too_many";
        if (!Artwork.isHash(artwork.hash()) || artwork.width() < 1 || artwork.height() < 1 || start.fileSize() < 1) return "invalid";
        // The menu of the player already checks these limits and explains them
        if (artwork.width() > config.maxImageSide || artwork.height() > config.maxImageSide) return "invalid";
        if (start.fileSize() > config.maxFileMegabytes * 1024L * 1024L) return "invalid";

        // A preview has to exist exactly when the image needs one
        boolean previewValid = artwork.hasPreview() ? start.previewSize() > 0 && start.previewSize() <= MAX_PREVIEW_SIZE : start.previewSize() == 0;
        return previewValid ? null : "invalid";
    }

    /**
     * A helper function to append data, first to the original and then to the preview
     */
    private void write(Upload upload, byte[] data) throws IOException {
        if (upload.file == null) {
            upload.file = owner.store().createTemporary();
            upload.preview = owner.store().createTemporary();
        }

        // One part can contain the end of the original and the start of the preview
        int first = Math.clamp(upload.start.fileSize() - upload.written, 0, data.length);
        append(upload.file, data, 0, first);
        append(upload.preview, data, first, data.length - first);
        upload.written += data.length;
    }

    private static void append(Path path, byte[] data, int offset, int length) throws IOException {
        if (length == 0) return;

        try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.APPEND)) {
            out.write(data, offset, length);
        }
    }

    /**
     * A helper function to check a complete upload and move it to its final place
     * <br>Only the headers are read, the pixels are never decoded on the server, so big images can not slow it down
     */
    private void commit(Upload upload) throws IOException {
        Artwork artwork = upload.start.artwork();
        if (!hash(upload.file).equals(artwork.hash())) throw new IOException("The hash does not match");
        if (!hasSize(upload.file, artwork, 0)) throw new IOException("The size does not match");

        if (artwork.hasPreview()) {
            if (!hasSize(upload.preview, artwork, Pyramid.previewLevel(artwork.width(), artwork.height()))) {
                throw new IOException("The preview does not match");
            }
            owner.store().commit(upload.preview, artwork.hash(), false);
        }
        owner.store().commit(upload.file, artwork.hash(), true);
        deleteFiles(upload);
    }

    /**
     * Helper to check whether a file has the size an image should have at a level
     */
    private static boolean hasSize(Path path, Artwork artwork, int level) {
        try {
            ImageCodec.Size size = ImageCodec.readSize(Files.readAllBytes(path));
            return size.width() == Pyramid.sizeAt(artwork.width(), level) && size.height() == Pyramid.sizeAt(artwork.height(), level);
        } catch (IOException e) {
            return false;
        }
    }

    private static String hash(Path path) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        } catch (NoSuchAlgorithmException e) {
            // Normally this line is unreachable, every Java version has SHA-256
            throw new IllegalStateException(e);
        }
    }

    private static void deleteFiles(Upload upload) {
        try {
            if (upload.file != null) {
                Files.deleteIfExists(upload.file);
            }
            if (upload.preview != null) {
                Files.deleteIfExists(upload.preview);
            }
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not delete a temporary file", e);
        }
    }

    /**
     * A helper function to add a finished upload to the gallery
     */
    private void finish(ServerPlayerEntity player, Upload upload) {
        // The player might have left or started another upload in the meantime
        if (!uploads.remove(player.getUUID(), upload)) return;

        Payloads.UploadStart start = upload.start;
        String name = start.name().strip();
        GalleryEntry entry = new GalleryEntry(UUID.randomUUID(), start.artwork(), name.isEmpty() ? "?" : name,
                player.getUUID(), player.getScoreboardName(), start.hidden(),
                Math.clamp(start.width(), 1, PaintingStyle.MAX_SIZE), Math.clamp(start.height(), 1, PaintingStyle.MAX_SIZE),
                System.currentTimeMillis());
        owner.gallery().put(entry);
        Platform.get().sendToPlayer(player, new Payloads.UploadResult(Optional.of(entry), ""));
        VividPaintings.LOGGER.info("{} uploaded '{}' ({}x{})", player.getScoreboardName(), entry.name(), entry.artwork().width(), entry.artwork().height());
    }

    private void abort(ServerPlayerEntity player, Upload upload, String error) {
        if (!uploads.remove(player.getUUID(), upload)) return;

        upload.cancelled = true;
        owner.store().disk().execute(() -> deleteFiles(upload));
        fail(player, error);
    }

    private static void fail(ServerPlayerEntity player, String error) {
        Platform.get().sendToPlayer(player, new Payloads.UploadResult(Optional.empty(), "vividpaintings.error." + error));
    }
}
