// `UploadMenu.java`: Loads an image from the computer or the internet and uploads it
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.ImageLoader;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;

public class UploadMenu extends Menu implements Uploader.Listener {
    // The files offered by the file dialog
    private static final String[] PATTERNS = {"*.png", "*.jpg", "*.jpeg", "*.webp", "*.bmp", "*.gif"};

    // The longest path or URL
    private static final int MAX_SOURCE = 2048;

    private final ImageLimits limits;

    private String source = "";
    private String name = "";
    private boolean hidden;
    private int side = 1; // The longer side in blocks
    private ImageLoader.Prepared prepared;
    private Text error;
    private boolean loading;
    private boolean uploading;

    public UploadMenu(ClientPainting painting, ImageLimits limits) {
        super(Text.of("upload"), painting);
        this.limits = limits;
    }

    @Override
    protected void build() {
        int bottom = height - 26;
        if (uploading) {
            host.button(width / 2 + 106, bottom, 60, Text.of("cancel"), this::cancel);
        }
        // Nothing else can be changed anymore
        if (loading || uploading) return;

        // 1. Where the image comes from
        int left = width / 2 - 200;
        host.textBox(left + 1, 25, 236, 18, Text.of("path"), MAX_SOURCE, source, value -> source = value);
        host.button(left + 242, 24, 60, Text.of("load"), () -> load(source));
        host.button(left + 306, 24, 94, Text.of("choose_file"), () -> host.chooseFile(Text.of("choose_file"), PATTERNS, this::dropFile));
        host.button(width / 2 + 2, bottom, 100, Text.of("back"), this::close);
        if (prepared == null) return;

        // 2. Details of the image
        host.textBox(left + 1, bottom - 23, 150, 18, Text.of("name"), GalleryEntry.MAX_NAME, name, value -> name = value);
        host.slider(left + 156, bottom - 24, 140, 1, PaintingStyle.MAX_SIZE, side, value -> {
            int[] blocks = blocks(value);
            return Text.of("size", blocks[0], blocks[1]);
        }, value -> side = value);
        // Has the same center as the slider next to it
        host.checkbox(left + 302, bottom - 24 + (20 - host.checkboxHeight()), Text.of("hidden"), hidden, value -> hidden = value)
                .setHint(Text.of("hidden_hint"));

        // 3. Send it
        host.button(width / 2 - 102, bottom, 100, Text.of("upload"), this::upload);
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
        host.rebuild();
        Uploader.prepare(newSource, limits, result -> {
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
        if (isOpen()) {
            host.rebuild();
        }
    }

    @Override
    public void dropFile(String path) {
        if (isOpen()) {
            load(path);
        }
    }

    /**
     * Upload the loaded image
     */
    public void upload() {
        int[] blocks = blocks(side);
        uploading = true;
        error = null;
        host.rebuild();
        Uploader.upload(prepared, name, hidden, blocks[0], blocks[1], this);
    }

    private void cancel() {
        uploading = false;
        Uploader.cancel();
        host.rebuild();
    }

    @Override
    public void uploaded(GalleryEntry entry) {
        uploading = false;
        // Show it right away, unless the player already closed the menu
        if (isOpen()) {
            use(entry);
        }
    }

    @Override
    public void failed(Text reason) {
        uploading = false;
        error = reason;
        refresh();
    }

    /**
     * Get the loaded image
     * @return the image, null if there is none yet
     */
    public ImageLoader.Prepared prepared() {
        return prepared;
    }

    /**
     * Get the last problem
     * @return the description, null if everything worked
     */
    public Text error() {
        return error;
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);

        if (prepared != null) {
            ImageView.draw(canvas, prepared.artwork(), 20, 64, width - 40, Math.max(20, height - 122));
            canvas.centeredText(Text.of("pixels", prepared.artwork().width(), prepared.artwork().height()), width / 2, 51, Text.GRAY);
        } else if (error == null) {
            canvas.centeredText(Text.of(loading ? "loading" : "drop_hint"), width / 2, height / 2, Text.WHITE);
        }
        if (error != null) {
            canvas.centeredText(error, width / 2, prepared == null ? height / 2 : height - 62, Text.RED);
        }

        if (uploading) {
            // The progress bar
            int left = width / 2 - 100;
            int y = height - 24;
            canvas.fill(left, y, left + 200, y + 12, 0xFF303030);
            canvas.fill(left, y, left + (int) (200 * Uploader.progress()), y + 12, 0xFF40A040);
            canvas.centeredText(Text.of("uploading", Math.round(Uploader.progress() * 100)), width / 2, y + 2, Text.WHITE);
        }
    }
}
