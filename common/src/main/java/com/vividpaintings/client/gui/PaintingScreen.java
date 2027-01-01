// `PaintingScreen.java`: Shared parts of all menus of a painting
package com.vividpaintings.client.gui;

import com.vividpaintings.GalleryEntry;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Optional;

public abstract class PaintingScreen extends Screen {
    protected static final int WHITE = 0xFFFFFFFF;
    protected static final int GRAY = 0xFFAAAAAA;
    protected static final int RED = 0xFFFF6060;

    protected final PaintingEntity painting;

    protected PaintingScreen(Component title, PaintingEntity painting) {
        super(title);
        this.painting = painting;
    }

    /**
     * Helper to create a translated text of this mod
     */
    protected static Component text(String key, Object... arguments) {
        return Component.translatable("vividpaintings.gui." + key, arguments);
    }

    /**
     * Close the menu if someone else removed the painting
     */
    @Override
    public void tick() {
        if (painting.isRemoved()) {
            onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Show a picture of the gallery on the painting, in the size suggested by its owner
     */
    protected void use(GalleryEntry entry) {
        PaintingStyle style = painting.getStyle().withSize(entry.width(), entry.height());
        Platform.get().sendToServer(new Payloads.EditPainting(painting.getId(), Optional.of(entry.id()), style));
        minecraft.setScreen(new StyleScreen(painting, entry.artwork(), style));
    }
}
