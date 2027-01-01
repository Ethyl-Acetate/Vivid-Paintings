// `EntryScreen.java`: Shows one picture of the gallery, its owner can hide or delete it here
package com.vividpaintings.client.gui;

import com.vividpaintings.GalleryEntry;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

public class EntryScreen extends PaintingScreen {
    private final GalleryEntry entry;
    private final boolean moderator;
    private boolean confirmDelete;

    public EntryScreen(PaintingEntity painting, GalleryEntry entry, boolean moderator) {
        super(Component.literal(entry.name()), painting);
        this.entry = entry;
        this.moderator = moderator;
    }

    @Override
    protected void init() {
        int y = height - 26;
        boolean editable = moderator || entry.owner().equals(minecraft.player.getUUID());
        addRenderableWidget(Button.builder(text("use"), button -> use(entry)).bounds(width / 2 - 206, y, 100, 20).build());

        Button visibility = addRenderableWidget(Button.builder(text(entry.hidden() ? "make_public" : "make_hidden"), button -> {
            edit(entry.hidden() ? Payloads.GalleryEdit.Action.SHOW : Payloads.GalleryEdit.Action.HIDE);
        }).bounds(width / 2 - 102, y, 100, 20).build());
        visibility.active = editable;

        // Deleting can not be undone, so it takes two clicks
        Button delete = addRenderableWidget(Button.builder(text("delete"), button -> {
            if (confirmDelete) {
                edit(Payloads.GalleryEdit.Action.DELETE);
            } else {
                confirmDelete = true;
                button.setMessage(text("delete_confirm").copy().withColor(RED));
            }
        }).bounds(width / 2 + 2, y, 100, 20).build());
        delete.active = editable;

        addRenderableWidget(Button.builder(text("back"), button -> onClose()).bounds(width / 2 + 106, y, 100, 20).build());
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, WHITE);
        graphics.drawCenteredString(font, text("details", entry.ownerName(), entry.artwork().width(), entry.artwork().height()), width / 2, 20, GRAY);
        GuiImage.draw(graphics, entry.artwork(), 20, 36, width - 40, height - 82);
        if (confirmDelete) {
            graphics.drawCenteredString(font, text("delete_warning"), width / 2, height - 40, RED);
        }
    }
}
