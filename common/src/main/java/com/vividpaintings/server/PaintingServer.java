// `PaintingServer.java`: The server side of this mod, exists once per running server
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.util.List;

public final class PaintingServer {
    // Additional reach when changing a painting, as the player can move a bit while the menu is open
    private static final double EXTRA_REACH = 4;

    private static PaintingServer instance;

    private final MinecraftServer server;
    private final ImageStore store;
    private final UploadManager uploads;
    private final DownloadManager downloads;

    private PaintingServer(MinecraftServer server) {
        this.server = server;
        this.store = new ImageStore(server.getWorldPath(LevelResource.ROOT).resolve(VividPaintings.MOD_ID));
        this.uploads = new UploadManager(this);
        this.downloads = new DownloadManager(this);
    }

    /**
     * Get the instance of the server a player is on
     */
    public static PaintingServer of(ServerPlayer player) {
        return of(player.server);
    }

    /**
     * Get the instance of a server, creates it if needed
     */
    public static PaintingServer of(MinecraftServer server) {
        if (instance == null || instance.server != server) {
            instance = new PaintingServer(server);
        }
        return instance;
    }

    /**
     * Has to be called once per server tick
     */
    public static void tick(MinecraftServer server) {
        if (instance != null && instance.server == server) {
            instance.downloads.tick();
        }
    }

    /**
     * Has to be called when a player leaves
     */
    public static void playerLeft(ServerPlayer player) {
        if (instance != null && instance.server == player.server) {
            instance.uploads.cancel(player);
            instance.downloads.cancel(player);
        }
    }

    /**
     * Has to be called when the server stops
     */
    public static void stopped(MinecraftServer server) {
        if (instance != null && instance.server == server) {
            instance.store.close();
            instance = null;
        }
    }

    public MinecraftServer server() {
        return server;
    }

    public ImageStore store() {
        return store;
    }

    public UploadManager uploads() {
        return uploads;
    }

    public DownloadManager downloads() {
        return downloads;
    }

    public Gallery gallery() {
        return Gallery.of(server);
    }

    public static boolean canUpload(ServerPlayer player) {
        return player.hasPermissions(Config.server().uploadPermissionLevel);
    }

    public static boolean isModerator(ServerPlayer player) {
        return player.hasPermissions(Config.server().moderatorPermissionLevel);
    }

    /**
     * Send one page of the gallery
     */
    public void sendPage(ServerPlayer player, Payloads.GalleryRequest request) {
        List<GalleryEntry> found = gallery().search(player.getUUID(), isModerator(player), request.mine(), request.query());
        int size = Payloads.GalleryPage.SIZE;
        int pages = Math.max(1, (found.size() + size - 1) / size);
        int page = Math.clamp(request.page(), 0, pages - 1);
        List<GalleryEntry> entries = found.subList(page * size, Math.min(found.size(), (page + 1) * size));

        Platform.get().sendToPlayer(player, new Payloads.GalleryPage(List.copyOf(entries), page, pages, canUpload(player), isModerator(player),
                Config.server().maxImageSide, Config.server().maxFileMegabytes * 1024 * 1024));
    }

    /**
     * Hide, show or delete a gallery entry
     */
    public void editGallery(ServerPlayer player, Payloads.GalleryEdit edit) {
        GalleryEntry entry = gallery().get(edit.entry());
        if (entry == null) return;

        if (!entry.owner().equals(player.getUUID()) && !isModerator(player)) {
            VividPaintings.LOGGER.warn("{} tried to change picture {} without permission", player.getScoreboardName(), entry.id());
            return;
        }

        switch (edit.action()) {
            case HIDE -> gallery().put(entry.withHidden(true));
            case SHOW -> gallery().put(entry.withHidden(false));
            case DELETE -> {
                gallery().remove(entry.id());
                VividPaintings.LOGGER.info("{} deleted picture '{}' of {}", player.getScoreboardName(), entry.name(), entry.ownerName());

                // The file can only be removed once nobody else uploaded the same image
                String hash = entry.artwork().hash();
                if (!gallery().uses(hash)) {
                    store.delete(hash);
                    for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                        Platform.get().sendToPlayer(other, new Payloads.ImageGone(hash));
                    }
                }
            }
        }
    }

    /**
     * Change the image or the look of a painting on the wall
     */
    public void editPainting(ServerPlayer player, Payloads.EditPainting edit) {
        if (!(player.level().getEntity(edit.entity()) instanceof PaintingEntity painting)) return;
        if (!painting.canBeEditedBy(player) || !player.canInteractWithEntity(painting.getBoundingBox(), EXTRA_REACH)) return;

        GalleryEntry entry = null;
        if (edit.entry().isPresent()) {
            entry = gallery().get(edit.entry().get());
            if (entry == null) return;

            // Hidden pictures can only be used by their owner
            if (entry.hidden() && !entry.owner().equals(player.getUUID()) && !isModerator(player)) return;
        }

        // Try the new look, go back if there is not enough space
        PaintingStyle previous = painting.getStyle();
        painting.setStyle(edit.style().sanitized());
        if (!painting.survives()) {
            painting.setStyle(previous);
            player.displayClientMessage(Component.translatable("vividpaintings.error.no_space"), true);

            // Still show the image, but only if that does not need more space
            if (entry == null) return;
        }
        if (entry != null) {
            painting.setArtwork(entry.artwork());
        }
    }
}
