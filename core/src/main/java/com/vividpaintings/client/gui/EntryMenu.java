// `EntryMenu.java`: Shows one picture of the gallery and everything that can be done with it
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

public class EntryMenu extends Menu {
    // Space between two buttons
    private static final int GAP = 4;

    private final GalleryEntry entry;
    private final boolean moderator;
    private final boolean canDelete;
    private boolean favorite;
    private boolean confirmDelete;

    /**
     * Constructor
     * @param moderator Whether the player can change the pictures of others
     * @param canDelete Whether the player can delete the pictures of others
     */
    public EntryMenu(ClientPainting painting, GalleryEntry entry, boolean favorite, boolean moderator, boolean canDelete) {
        super(Text.literal(entry.name()), painting);
        this.entry = entry;
        this.favorite = favorite;
        this.moderator = moderator;
        this.canDelete = canDelete;
    }

    @Override
    protected void build() {
        int total = Math.min(width - 20, 412);
        int left = (width - total) / 2;
        int buttonWidth = (total - 3 * GAP) / 4;
        int second = left + buttonWidth + GAP;
        int third = second + buttonWidth + GAP;
        int fourth = third + buttonWidth + GAP;
        boolean own = entry.owner().equals(PaintingClient.platform().playerId());

        // 1. What most players need
        int y = height - 50;
        host.button(left, y, buttonWidth, Text.of("use"), () -> use(entry, false));
        host.button(second, y, buttonWidth, Text.of(favorite ? "remove_favorite" : "add_favorite"), () -> {
            favorite = !favorite;
            PaintingClient.send(new Packets.Favorite(entry.id(), favorite));
            host.rebuild();
        });
        MuteList list = MuteList.get();
        boolean imageMuted = list.hasImage(entry.artwork());
        host.button(third, y, buttonWidth, Text.of(imageMuted ? "unmute_image" : "mute_image"), () -> {
            list.setImage(entry.artwork().hash(), entry.name(), !imageMuted);
            host.rebuild();
        }).setHint(Text.of("mute_image_hint"));
        boolean uploaderMuted = list.hasUploader(entry.owner());
        host.button(fourth, y, buttonWidth, Text.of(uploaderMuted ? "unmute_uploader" : "mute_uploader"), () -> {
            list.setUploader(entry.owner(), entry.ownerName(), !uploaderMuted);
            host.rebuild();
        }).setHint(entry.isPreset() ? Text.of("mute_uploader_impossible") : Text.of("mute_uploader_hint", entry.ownerName()))
                .setEnabled(!own && !entry.isPreset() || uploaderMuted);

        // 2. Deleting can not be undone, so it takes two clicks. Moderators can also choose what exactly should be deleted
        y = height - 26;
        if (confirmDelete) {
            host.button(left, y, buttonWidth, Text.of("action.delete.confirm").colored(Text.RED), () -> edit(Packets.GalleryEdit.Action.DELETE))
                    .setHint(Text.of("action.delete.hint"));
            host.button(second, y, buttonWidth, Text.of("action.purge").colored(Text.RED), () -> edit(Packets.GalleryEdit.Action.PURGE))
                    .setHint(Text.of("action.purge.hint")).setEnabled(canDelete);
            host.button(third, y, buttonWidth, Text.of("action.ban").colored(Text.RED), () -> edit(Packets.GalleryEdit.Action.BAN))
                    .setHint(Text.of("action.ban.hint")).setEnabled(canDelete);
            host.button(fourth, y, buttonWidth, Text.of("cancel"), () -> {
                confirmDelete = false;
                host.rebuild();
            });
            return;
        }

        // 3. Only the uploader and moderators can change it, everyone else can call a moderator
        if (own || moderator) {
            host.button(left, y, buttonWidth, Text.of("edit_info"), () -> open(new EntryEditMenu(this, painting, entry)));
        } else {
            host.button(left, y, buttonWidth, Text.of("report"), () -> open(new ReportMenu(this, painting, entry))).setHint(Text.of("report_hint"));
        }
        host.button(second, y, buttonWidth, Text.of(entry.hidden() ? "make_public" : "make_hidden"),
                () -> edit(entry.hidden() ? Packets.GalleryEdit.Action.SHOW : Packets.GalleryEdit.Action.HIDE)).setEnabled(own || moderator);
        host.button(third, y, buttonWidth, Text.of("action.delete"), () -> {
            confirmDelete = true;
            host.rebuild();
        }).setEnabled(own || canDelete);
        host.button(fourth, y, buttonWidth, Text.of("back"), this::close);
    }

    private void edit(Packets.GalleryEdit.Action action) {
        PaintingClient.send(new Packets.GalleryEdit(entry.id(), action));
        close();
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        canvas.centeredText(Text.of("details", Text.uploaderOf(entry), entry.artwork().width(), entry.artwork().height()), width / 2, 20, Text.GRAY);
        if (!entry.tags().isEmpty()) {
            canvas.centeredText(Text.of("tags", String.join(", ", entry.tags())), width / 2, 32, Text.GRAY);
        }
        ImageView.drawEntry(canvas, entry, 20, 46, width - 40, height - 116);
        if (confirmDelete) {
            canvas.centeredText(Text.of("delete_warning"), width / 2, height - 64, Text.RED);
        } else if (entry.pending()) {
            canvas.centeredText(Text.of("pending_hint"), width / 2, height - 64, Text.YELLOW);
        }
    }
}
