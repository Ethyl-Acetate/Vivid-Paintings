// `EntryMenu.java`: Shows one picture of the gallery, its owner can hide or delete it here
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

public class EntryMenu extends Menu {
    private final GalleryEntry entry;
    private final boolean moderator;
    private final boolean canDelete;
    private boolean confirmDelete;

    public EntryMenu(ClientPainting painting, GalleryEntry entry, boolean moderator, boolean canDelete) {
        super(Text.literal(entry.name()), painting);
        this.entry = entry;
        this.moderator = moderator;
        this.canDelete = canDelete;
    }

    @Override
    protected void build() {
        int y = height - 26;
        boolean own = entry.owner().equals(PaintingClient.platform().playerId());
        host.button(width / 2 - 206, y, 100, Text.of("use"), () -> use(entry));
        host.button(width / 2 - 102, y, 100, Text.of(entry.hidden() ? "make_public" : "make_hidden"),
                () -> edit(entry.hidden() ? Packets.GalleryEdit.Action.SHOW : Packets.GalleryEdit.Action.HIDE)).setEnabled(own || moderator);

        // Deleting can not be undone, so it takes two clicks
        host.button(width / 2 + 2, y, 100, confirmDelete ? Text.of("delete_confirm").colored(Text.RED) : Text.of("delete"), () -> {
            if (confirmDelete) {
                edit(Packets.GalleryEdit.Action.DELETE);
            } else {
                confirmDelete = true;
                host.rebuild();
            }
        }).setEnabled(own || canDelete);
        host.button(width / 2 + 106, y, 100, Text.of("back"), this::close);
    }

    private void edit(Packets.GalleryEdit.Action action) {
        PaintingClient.send(new Packets.GalleryEdit(entry.id(), action));
        close();
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        canvas.centeredText(Text.of("details", entry.ownerName(), entry.artwork().width(), entry.artwork().height()), width / 2, 20, Text.GRAY);
        ImageView.draw(canvas, entry.artwork(), 20, 36, width - 40, height - 82);
        if (confirmDelete) {
            canvas.centeredText(Text.of("delete_warning"), width / 2, height - 40, Text.RED);
        }
    }
}
