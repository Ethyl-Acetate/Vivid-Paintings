// `UploadScreen.java`: Loads an image from the computer or the internet and uploads it
package com.vividpaintings.client.gui;

import com.vividpaintings.GalleryEntry;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.List;

public class UploadScreen extends PaintingScreen implements Uploader.Listener {
    // The files offered by the file dialog
    private static final String[] PATTERNS = {"*.png", "*.jpg", "*.jpeg", "*.webp", "*.bmp", "*.gif"};

    private final Payloads.GalleryPage limits;

    private String source = "";
    private String name = "";
    private boolean hidden;
    private int side = 1; // The longer side in blocks
    private Uploader.Prepared prepared;
    private Component error;
    private boolean loading;
    private boolean uploading;

    public UploadScreen(PaintingEntity painting, Payloads.GalleryPage limits) {
        super(text("upload"), painting);
        this.limits = limits;
    }

    @Override
    protected void init() {
        // Nothing can be changed anymore
        if (loading || uploading) return;

        // 1. Where the image comes from
        int left = width / 2 - 200;
        EditBox path = addRenderableWidget(new EditBox(font, left + 1, 25, 236, 18, text("path")));
        path.setMaxLength(2048);
        path.setHint(text("path"));
        path.setValue(source);
        path.setResponder(value -> source = value);
        addRenderableWidget(Button.builder(text("load"), button -> load(source)).bounds(left + 242, 24, 60, 20).build());
        addRenderableWidget(Button.builder(text("choose_file"), button -> chooseFile()).bounds(left + 306, 24, 94, 20).build());

        int bottom = height - 26;
        addRenderableWidget(Button.builder(text("back"), button -> onClose()).bounds(width / 2 + 2, bottom, 100, 20).build());
        if (prepared == null) return;

        // 2. Details of the image
        EditBox nameBox = addRenderableWidget(new EditBox(font, left + 1, bottom - 23, 150, 18, text("name")));
        nameBox.setMaxLength(GalleryEntry.MAX_NAME);
        nameBox.setHint(text("name"));
        nameBox.setValue(name);
        nameBox.setResponder(value -> name = value);
        addRenderableWidget(new StepSlider(left + 156, bottom - 24, 140, 1, PaintingStyle.MAX_SIZE, side, value -> {
            int[] blocks = blocks(value);
            return text("size", blocks[0], blocks[1]);
        }, value -> side = value));
        addRenderableWidget(Checkbox.builder(text("hidden"), font).pos(left + 302, bottom - 22).selected(hidden)
                .tooltip(Tooltip.create(text("hidden_hint")))
                .onValueChange((box, value) -> hidden = value).build());

        // 3. Send it
        addRenderableWidget(Button.builder(text("upload"), button -> upload()).bounds(width / 2 - 102, bottom, 100, 20).build());
    }

    private int[] blocks(int longerSide) {
        return PaintingStyle.fitBlocks(prepared.artwork().width(), prepared.artwork().height(), longerSide);
    }

    /**
     * Load an image from a path or URL
     */
    public void load(String newSource) {
        if (newSource.isBlank() || loading || uploading) return;

        source = newSource;
        error = null;
        prepared = null;
        loading = true;
        rebuildWidgets();
        Uploader.prepare(newSource, limits.maxSide(), limits.maxFileSize(), result -> {
            loading = false;
            prepared = result;
            name = result.name();
            side = PaintingStyle.bestSide(result.artwork().width(), result.artwork().height());
            refresh();
        }, reason -> {
            loading = false;
            error = reason;
            refresh();
        });
    }

    /**
     * Helper to update the buttons, but only if the player did not close the menu in the meantime
     */
    private void refresh() {
        if (minecraft != null && minecraft.screen == this) {
            rebuildWidgets();
        }
    }

    /**
     * Open the file dialog of the operating system
     */
    private void chooseFile() {
        // The dialog blocks until it is closed, so it needs its own thread to not freeze the game
        Thread.ofPlatform().daemon().name("Vivid Paintings file dialog").start(() -> {
            String file;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer patterns = stack.mallocPointer(PATTERNS.length);
                for (String pattern : PATTERNS) {
                    patterns.put(stack.UTF8(pattern));
                }
                file = TinyFileDialogs.tinyfd_openFileDialog(text("choose_file").getString(), null, patterns.flip(), null, false);
            }
            // Nothing was selected
            if (file == null) return;

            minecraft.execute(() -> {
                if (minecraft.screen == this) {
                    load(file);
                }
            });
        });
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) {
            load(paths.getFirst().toString());
        }
    }

    private void upload() {
        int[] blocks = blocks(side);
        uploading = true;
        error = null;
        rebuildWidgets();
        Uploader.upload(prepared, name, hidden, blocks[0], blocks[1], this);
    }

    @Override
    public void uploaded(GalleryEntry entry) {
        uploading = false;
        // Show it right away, unless the player already closed the menu
        if (minecraft.screen == this) {
            use(entry);
        }
    }

    @Override
    public void failed(Component reason) {
        uploading = false;
        error = reason;
        refresh();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new GalleryScreen(painting));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, WHITE);

        if (prepared != null) {
            GuiImage.draw(graphics, prepared.artwork(), 20, 64, width - 40, Math.max(20, height - 122));
            graphics.drawCenteredString(font, text("pixels", prepared.artwork().width(), prepared.artwork().height()), width / 2, 51, GRAY);
        } else if (error == null) {
            graphics.drawCenteredString(font, text(loading ? "loading" : "drop_hint"), width / 2, height / 2, WHITE);
        }
        if (error != null) {
            graphics.drawCenteredString(font, error, width / 2, prepared == null ? height / 2 : height - 62, RED);
        }

        if (uploading) {
            // The progress bar
            int left = width / 2 - 100;
            int y = height - 24;
            graphics.fill(left, y, left + 200, y + 12, 0xFF303030);
            graphics.fill(left, y, left + (int) (200 * Uploader.progress()), y + 12, 0xFF40A040);
            graphics.drawCenteredString(font, text("uploading", Math.round(Uploader.progress() * 100)), width / 2, y + 2, WHITE);
        }
    }
}
