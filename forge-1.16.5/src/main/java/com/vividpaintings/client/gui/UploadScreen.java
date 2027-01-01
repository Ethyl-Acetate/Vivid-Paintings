// `UploadScreen.java`: Loads an image from the computer or the internet and uploads it
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.ITextComponent;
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
    private ITextComponent error;
    private boolean loading;
    private boolean uploading;

    public UploadScreen(PaintingEntity painting, Payloads.GalleryPage limits) {
        super(text("upload"), painting);
        this.limits = limits;
    }

    @Override
    protected void init() {
        super.init();

        // Nothing can be changed anymore
        if (loading || uploading) return;

        // 1. Where the image comes from
        int left = width / 2 - 200;
        HintBox path = addButton(new HintBox(font, left + 1, 25, 236, 18, text("path")));
        path.setMaxLength(2048);
        path.setValue(source);
        path.setResponder(value -> source = value);
        addButton(new Button(left + 242, 24, 60, 20, text("load"), button -> load(source)));
        addButton(new Button(left + 306, 24, 94, 20, text("choose_file"), button -> chooseFile()));

        int bottom = height - 26;
        addButton(new Button(width / 2 + 2, bottom, 100, 20, text("back"), button -> onClose()));
        if (prepared == null) return;

        // 2. Details of the image
        HintBox nameBox = addButton(new HintBox(font, left + 1, bottom - 23, 150, 18, text("name")));
        nameBox.setMaxLength(GalleryEntry.MAX_NAME);
        nameBox.setValue(name);
        nameBox.setResponder(value -> name = value);
        addButton(new StepSlider(left + 156, bottom - 24, 140, 1, PaintingStyle.MAX_SIZE, side, value -> {
            int[] blocks = blocks(value);
            return text("size", blocks[0], blocks[1]);
        }, value -> side = value));
        Toggle hiddenToggle = addButton(new Toggle(left + 302, bottom - 24, font, text("hidden"), hidden, value -> hidden = value));
        setTooltip(hiddenToggle, text("hidden_hint"));

        // 3. Send it
        addButton(new Button(width / 2 - 102, bottom, 100, 20, text("upload"), button -> upload()));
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
    public void failed(ITextComponent reason) {
        uploading = false;
        error = reason;
        refresh();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new GalleryScreen(painting));
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        super.render(poses, mouseX, mouseY, partialTick);
        drawCenteredString(poses, font, title, width / 2, 8, WHITE);

        if (prepared != null) {
            GuiImage.draw(poses, prepared.artwork(), 20, 64, width - 40, Math.max(20, height - 122));
            drawCenteredString(poses, font, text("pixels", prepared.artwork().width(), prepared.artwork().height()), width / 2, 51, GRAY);
        } else if (error == null) {
            drawCenteredString(poses, font, text(loading ? "loading" : "drop_hint"), width / 2, height / 2, WHITE);
        }
        if (error != null) {
            drawCenteredString(poses, font, error, width / 2, prepared == null ? height / 2 : height - 62, RED);
        }

        if (uploading) {
            // The progress bar
            int left = width / 2 - 100;
            int y = height - 24;
            fill(poses, left, y, left + 200, y + 12, 0xFF303030);
            fill(poses, left, y, left + (int) (200 * Uploader.progress()), y + 12, 0xFF40A040);
            drawCenteredString(poses, font, text("uploading", Math.round(Uploader.progress() * 100)), width / 2, y + 2, WHITE);
        }
        renderTooltips(poses, mouseX, mouseY);
    }
}
