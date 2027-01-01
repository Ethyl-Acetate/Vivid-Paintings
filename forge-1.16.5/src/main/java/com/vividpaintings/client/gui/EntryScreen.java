// `EntryScreen.java`: Shows one picture of the gallery, its owner can hide or delete it here
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.StringTextComponent;

public class EntryScreen extends PaintingScreen {
    private final GalleryEntry entry;
    private final boolean moderator;
    private boolean confirmDelete;

    public EntryScreen(PaintingEntity painting, GalleryEntry entry, boolean moderator) {
        super(new StringTextComponent(entry.name()), painting);
        this.entry = entry;
        this.moderator = moderator;
    }

    @Override
    protected void init() {
        super.init();

        int y = height - 26;
        boolean editable = moderator || entry.owner().equals(minecraft.player.getUUID());
        addButton(new Button(width / 2 - 206, y, 100, 20, text("use"), button -> use(entry)));

        Button visibility = addButton(new Button(width / 2 - 102, y, 100, 20, text(entry.hidden() ? "make_public" : "make_hidden"), button -> {
            edit(entry.hidden() ? Payloads.GalleryEdit.Action.SHOW : Payloads.GalleryEdit.Action.HIDE);
        }));
        visibility.active = editable;

        // Deleting can not be undone, so it takes two clicks
        Button delete = addButton(new Button(width / 2 + 2, y, 100, 20, text("delete"), button -> {
            if (confirmDelete) {
                edit(Payloads.GalleryEdit.Action.DELETE);
            } else {
                confirmDelete = true;
                button.setMessage(colored(text("delete_confirm"), RED));
            }
        }));
        delete.active = editable;

        addButton(new Button(width / 2 + 106, y, 100, 20, text("back"), button -> onClose()));
    }

    private void edit(Payloads.GalleryEdit.Action action) {
        Platform.get().sendToServer(new Payloads.GalleryEdit(entry.id(), action));
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new GalleryScreen(painting));
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        super.render(poses, mouseX, mouseY, partialTick);
        drawCenteredString(poses, font, title, width / 2, 8, WHITE);
        drawCenteredString(poses, font, text("details", entry.ownerName(), entry.artwork().width(), entry.artwork().height()), width / 2, 20, GRAY);
        GuiImage.draw(poses, entry.artwork(), 20, 36, width - 40, height - 82);
        if (confirmDelete) {
            drawCenteredString(poses, font, text("delete_warning"), width / 2, height - 40, RED);
        }
    }
}
