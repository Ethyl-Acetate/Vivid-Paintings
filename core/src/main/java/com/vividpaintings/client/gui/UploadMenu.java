// `UploadMenu.java`: Loads images from the computer, the clipboard or the internet and uploads them
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.Clipboard;
import com.vividpaintings.client.Compression;
import com.vividpaintings.client.ImageLoader;
import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.client.UploadBatch;
import com.vividpaintings.client.Uploader;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A single image is shown before the upload, and can be put on the painting right after it.
 * Several images are only shown as a list, and the upload continues if the menu is closed
 */
public class UploadMenu extends Menu {
    // The files offered by the file dialog
    private static final String[] PATTERNS = {"*.png", "*.jpg", "*.jpeg", "*.webp", "*.bmp", "*.gif"};

    // The folder where Minecraft saves all screenshots, no matter in which world they were taken
    private static final String SCREENSHOTS = "screenshots";

    // The longest path or URL
    private static final int MAX_SOURCE = 2048;

    // Each step of the compression sliders changes this many percent
    private static final int PERCENT_STEP = 5;

    // Ticks to wait after the last change of a slider before the image is compressed again
    private static final int COMPRESS_DELAY = 6;

    // Height of a row of the list
    private static final int ROW = 14;

    // The text box for the tags starts behind the checkbox that hides the images
    private static final int TAGS_X = 80;

    // Where the list or the image starts
    private static final int TOP = 64;

    private final ImageLimits limits;

    // The settings for everything that is uploaded
    private Compression compression = Compression.NONE;
    private boolean hidden;
    private String tags = ""; // Only for several images, as a single one can be changed right after the upload

    // A single image
    private ImageSource image; // Null if there is none
    private ImageLoader.Prepared prepared; // Null as long as it is not loaded
    private String path = "";
    private String name = "";
    private int side; // The longer side in blocks, 0 if it is not known yet
    private boolean loading;
    private int request; // The number of the last attempt to load it
    private int compressTimer;
    private MenuHost.Control uploadButton;

    // What is being uploaded, or several images that wait for it. Null if there is at most one image that was not sent yet
    private UploadBatch batch;
    private int batchVersion;
    private int first; // The first visible row

    private Text error;
    private boolean reading; // Whether we wait for the clipboard

    public UploadMenu(ClientPainting painting, ImageLimits limits) {
        super(Text.of("upload"), painting);
        this.limits = limits;

        // Show an upload that continued in the background, and what went wrong with it
        UploadBatch current = UploadBatch.current();
        if (current != null && (current.isRunning() || unfinished(current) > 0)) {
            batch = current;
            batchVersion = batch.version();
            showActive();
        }
    }

    // ---------- Layout ----------

    /**
     * Helper to get the width of the menu
     */
    private int total() {
        return Math.min(width - 20, 400);
    }

    /**
     * Helper to get the left side of the menu
     */
    private int left() {
        return (width - total()) / 2;
    }

    /**
     * Check whether the image that is shown is being uploaded, so there is no list
     */
    private boolean isSingle() {
        return batch == null || prepared != null;
    }

    /**
     * Helper to check whether images are being uploaded
     */
    private boolean isRunning() {
        return batch != null && batch.isRunning();
    }

    /**
     * Helper to check whether the list was already uploaded, no matter whether it worked
     */
    private boolean isFinished() {
        return batch != null && batch == UploadBatch.current() && !batch.isRunning();
    }

    /**
     * Helper to count the images that failed or that were cancelled
     */
    private static int unfinished(UploadBatch batch) {
        return batch.count(UploadBatch.State.FAILED) + batch.count(UploadBatch.State.CANCELLED);
    }

    @Override
    protected void build() {
        // 1. Where the images come from, more can be added to a list at any time
        int left = left();
        int total = total();
        uploadButton = null;
        if (!(isSingle() && isRunning())) {
            host.textBox(left + 1, 25, total - 210, 18, Text.of("path"), MAX_SOURCE, path, value -> path = value);
            host.button(left + total - 204, 24, 40, Text.of("load"), () -> load(path));
            host.button(left + total - 160, 24, 78, Text.of("choose_files"), () -> chooseFiles(null));
            Path screenshots = PaintingClient.platform().gameDirectory().resolve(SCREENSHOTS);
            boolean exists = Files.isDirectory(screenshots);
            host.button(left + total - 78, 24, 78, Text.of("screenshots"), () -> chooseFiles(screenshots))
                    .setHint(Text.of(exists ? "screenshots_hint" : "screenshots_missing")).setEnabled(exists);
        }

        if (isSingle()) {
            buildSingle(left, total);
        } else {
            buildList(left, total);
        }
    }

    /**
     * A helper function to add the widgets for a single image
     */
    private void buildSingle(int left, int total) {
        int bottom = height - 26;
        if (isRunning()) {
            host.button(left + total - 60, bottom, 60, Text.of("cancel"), this::cancel).setEnabled(!batch.isCancelled());
            return;
        }
        int half = (total - 4) / 2;
        host.button(left + half + 4, bottom, half, Text.of("back"), this::close);
        if (image == null) return;

        // 1. An image that is too large can not be loaded, but it might work after making it smaller
        addCompression(left, height - 74, half, prepared != null && prepared.artwork().alpha());

        // 2. Details of the image
        if (prepared == null) return;
        int nameWidth = total * 3 / 8;
        int sizeWidth = total * 7 / 20;
        host.textBox(left + 1, bottom - 23, nameWidth - 2, 18, Text.of("name"), GalleryEntry.MAX_NAME, name, value -> name = value);
        host.slider(left + nameWidth + 4, bottom - 24, sizeWidth, 1, PaintingStyle.MAX_SIZE, side, value -> {
            int[] blocks = PaintingStyle.fitBlocks(prepared.artwork().width(), prepared.artwork().height(), value);
            return Text.of("size", blocks[0], blocks[1]);
        }, value -> side = value);
        addHidden(left + nameWidth + sizeWidth + 8, bottom - 24);

        // 3. Send it
        uploadButton = host.button(left, bottom, half, Text.of("upload"), this::upload).setEnabled(isReady());
    }

    /**
     * A helper function to add the widgets for several images
     */
    private void buildList(int left, int total) {
        // 1. Images that wait for the upload can be removed
        int visible = visibleRows();
        first = Math.max(0, Math.min(batch.items().size() - visible, first));
        for (int i = first; i < Math.min(batch.items().size(), first + visible); i++) {
            UploadBatch.Item item = batch.items().get(i);
            if (item.state() != UploadBatch.State.WAITING) continue;

            int x = left + total - ROW + 1;
            int y = TOP + (i - first) * ROW;
            host.customButton(x, y, ROW - 2, ROW - 2, Text.of("remove"), (canvas, hovered) ->
                    canvas.centeredText(Text.literal("x"), x + ROW / 2 - 1, y + 2, hovered ? Text.RED : Text.GRAY), () -> remove(item));
        }

        // 2. The buttons, what they do depends on whether the upload was started
        int bottom = height - 26;
        int half = (total - 4) / 2;
        if (isRunning()) {
            host.button(left, bottom, half, Text.of("cancel"), this::cancel).setEnabled(!batch.isCancelled());
            host.button(left + half + 4, bottom, half, Text.of("continue_in_background"), this::close);
        } else if (isFinished()) {
            host.button(left, bottom, half, Text.of("retry", unfinished(batch)), batch::retry).setEnabled(unfinished(batch) > 0);
            host.button(left + half + 4, bottom, half, Text.of("done"), this::close);
        } else {
            addCompression(left, height - 74, half, false);
            addHidden(left, bottom - 24);
            host.textBox(left + TAGS_X + 1, bottom - 23, total - TAGS_X - 2, 18, Text.of("tags_all"), GalleryEntry.MAX_TAG_TEXT, tags, value -> tags = value)
                    .setHint(Text.of("tags_all_hint", GalleryEntry.MAX_TAGS));
            host.button(left, bottom, half, Text.of("upload_all", batch.items().size()),
                            () -> batch.start(limits, compression, hidden, GalleryEntry.parseTags(tags)))
                    .setEnabled(!batch.items().isEmpty());
            host.button(left + half + 4, bottom, half, Text.of("back"), this::close);
        }
    }

    /**
     * A helper function to add the two sliders for the compression
     * @param alpha Whether it is known that the image has transparent parts
     */
    private void addCompression(int x, int y, int sliderWidth, boolean alpha) {
        int steps = Compression.ORIGINAL / PERCENT_STEP;
        host.slider(x, y, sliderWidth, 1, steps, compression.scale() / PERCENT_STEP,
                value -> value == steps ? Text.of("scale.original") : Text.of("scale", value * PERCENT_STEP),
                value -> compress(new Compression(value * PERCENT_STEP, compression.quality()))).setHint(Text.of("scale_hint"));
        host.slider(x + sliderWidth + 4, y, sliderWidth, 1, steps, compression.quality() / PERCENT_STEP,
                value -> value == steps ? Text.of("quality.original") : Text.of("quality", value * PERCENT_STEP),
                value -> compress(new Compression(compression.scale(), value * PERCENT_STEP)))
                .setHint(Text.of(alpha ? "quality_alpha_hint" : "quality_hint")).setEnabled(!alpha);
    }

    /**
     * Helper to add the checkbox that hides the images in the gallery
     */
    private void addHidden(int x, int y) {
        // Has the same center as the widgets next to it
        host.checkbox(x, y + 20 - host.checkboxHeight(), Text.of("hidden"), hidden, value -> hidden = value).setHint(Text.of("hidden_hint"));
    }

    /**
     * Helper to get the number of images that fit on the screen
     */
    private int visibleRows() {
        // There are two more rows of widgets before the upload starts
        int end = height - (isRunning() || isFinished() ? 52 : 80);
        return Math.max(1, (end - TOP) / ROW);
    }

    // ---------- Choosing images ----------

    /**
     * Helper to open the file dialog
     * @param folder The folder to start with, null if it does not matter
     */
    private void chooseFiles(Path folder) {
        host.chooseFiles(Text.of("choose_files"), PATTERNS, folder, this::dropFiles);
    }

    /**
     * Load an image from a path or URL
     */
    public void load(String location) {
        if (location.trim().isEmpty()) return;

        path = location;
        load(Collections.singletonList(ImageSource.of(location)));
    }

    /**
     * Show a single image, or add several ones to the list
     */
    public void load(List<ImageSource> sources) {
        if (sources.isEmpty() || isSingle() && isRunning()) return;

        error = null;
        if (isFinished()) {
            // Start a new list
            UploadBatch.dismiss();
            batch = null;
        }
        if (batch == null && sources.size() > 1) {
            image = null;
            prepared = null;
            loading = false;
            request++;
            first = 0;
            batch = new UploadBatch();
        }
        if (batch != null) {
            batch.add(sources);
        } else {
            image = sources.get(0);
            prepared = null;
            name = image.name();
            side = 0;
            prepare();
        }
        refresh();
    }

    /**
     * A helper function to load the single image with the current compression
     */
    private void prepare() {
        int id = ++request;
        loading = true;
        error = null;
        compressTimer = 0;
        Uploader.prepare(image, compression, limits, result -> {
            // The player already chose something else
            if (id != request) return;

            loading = false;
            prepared = result;
            // It contains the data if it was downloaded
            image = result.source();
            if (side == 0) {
                side = PaintingStyle.bestSide(result.artwork().width(), result.artwork().height());
            }
            refresh();
        }, reason -> {
            if (id != request) return;

            loading = false;
            prepared = null;
            error = reason;
            refresh();
        });
    }

    /**
     * Change the compression
     * <br>This takes a while for a big image, so wait until the player found the right value
     */
    public void compress(Compression value) {
        compression = value;
        if (image == null) return;

        compressTimer = COMPRESS_DELAY;
        if (uploadButton != null) {
            uploadButton.setEnabled(false);
        }
    }

    /**
     * Check whether the image is loaded with the current settings
     */
    private boolean isReady() {
        return prepared != null && !loading && compressTimer == 0;
    }

    /**
     * A helper function to remove an image from the list
     */
    private void remove(UploadBatch.Item item) {
        batch.remove(item);
        // The last one is gone
        if (batch.items().isEmpty()) {
            batch = null;
        }
        host.rebuild();
    }

    /**
     * Load the files that were dropped on the window
     */
    @Override
    public void dropFiles(List<String> paths) {
        // The file dialog can still be open after the menu was closed
        if (isOpen()) {
            load(paths.stream().map(ImageSource::of).collect(Collectors.toList()));
        }
    }

    /**
     * Load the image or the files in the clipboard
     * @param text The copied text, it can be the path or the address of an image
     */
    @Override
    public void paste(String text) {
        // 1. The path or the address of an image
        ImageSource source = ImageSource.of(text);
        if (source.exists()) {
            load(Collections.singletonList(source));
            return;
        }

        // 2. An image or files
        if (reading) return;
        reading = true;
        error = null;
        Clipboard.read(images -> {
            reading = false;
            if (isOpen()) {
                load(images);
            }
        }, reason -> {
            reading = false;
            error = reason;
        });
    }

    // ---------- Uploading ----------

    /**
     * Upload the image that is shown
     */
    public void upload() {
        if (!isReady()) return;

        error = null;
        batch = new UploadBatch();
        batch.add(prepared, name, side);
        batch.start(limits, compression, hidden, Collections.emptyList());
        host.rebuild();
    }

    private void cancel() {
        batch.cancel();
    }

    /**
     * Handle that an image of the batch got another state
     */
    private void batchChanged() {
        if (!isSingle()) {
            showActive();
        } else if (!batch.isRunning()) {
            UploadBatch.Item item = batch.items().get(0);
            boolean cancelled = batch.isCancelled();
            UploadBatch.dismiss();
            batch = null;
            if (item.state() == UploadBatch.State.DONE) {
                // Did the player try to cancel it?
                if (cancelled) {
                    // Yes, but it was too late. Then only show that it is in the gallery now, without changing the painting
                    close();
                } else {
                    // No, then show it right away
                    use(item.result(), true);
                }
                return;
            }
            error = item.error();
        }
        host.rebuild();
    }

    /**
     * A helper function to move the list, so the image that is being uploaded is visible
     */
    private void showActive() {
        int active = batch.activeIndex();
        // The height is not known before the menu is visible
        int visible = host == null ? 1 : visibleRows();
        if (active >= 0 && (active < first || active >= first + visible)) {
            first = active;
        }
    }

    /**
     * Helper to update the widgets, but only if the player did not close the menu in the meantime
     */
    private void refresh() {
        if (isOpen()) {
            host.rebuild();
        }
    }

    /**
     * Compress the image after the sliders stopped moving, and update the list when something changed
     */
    @Override
    public void tick() {
        super.tick();
        // Only one version is created at a time, and only the newest one
        if (compressTimer > 0 && !loading && --compressTimer == 0) {
            prepare();
        }
        if (batch != null && batch.version() != batchVersion) {
            batchVersion = batch.version();
            batchChanged();
        }
    }

    /**
     * Scroll through the list
     */
    @Override
    public void scroll(int direction) {
        if (isSingle()) return;

        first += direction;
        host.rebuild();
    }

    /**
     * Go back to the gallery, the results of a finished list are forgotten
     */
    @Override
    public void close() {
        // The player saw everything that went wrong
        if (isFinished()) {
            UploadBatch.dismiss();
        }
        super.close();
    }

    /**
     * Get the loaded image
     * @return the image, null if there is none yet
     */
    public ImageLoader.Prepared prepared() {
        return isReady() ? prepared : null;
    }

    /**
     * Get the images that are uploaded or that wait for it
     * @return the images, null if nothing was started and there is no list
     */
    public UploadBatch batch() {
        return batch;
    }

    /**
     * Get the last problem
     * @return the description, null if everything worked
     */
    public Text error() {
        return error;
    }

    // ---------- Drawing ----------

    /**
     * Helper to describe the size of a file
     */
    private static String fileSize(int bytes) {
        if (bytes < 1000 * 1024) return Math.max(1, bytes / 1024) + " KB";
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024);
    }

    /**
     * A helper function to create the line above the image or the list
     * @return the text, null if there is nothing to tell
     */
    private Text status() {
        if (reading) return Text.of("reading_clipboard");
        if (error != null) return error;
        if (!isSingle()) {
            if (isRunning()) return Text.of("uploading_list", batch.activeIndex() + 1, batch.items().size());
            if (isFinished()) return Text.of("upload_result", batch.count(UploadBatch.State.DONE), unfinished(batch));
            return Text.of("image_count", batch.items().size());
        }
        if (image == null) return null;
        // While it is uploaded the progress is shown below
        if (loading || compressTimer > 0) return Text.of(prepared == null ? "loading" : "compressing");
        if (prepared == null) return null;

        int fileWidth = prepared.artwork().width();
        int fileHeight = prepared.artwork().height();
        String newSize = fileSize(prepared.file().length);
        if (compression.isOff()) return Text.of("file_details", fileWidth, fileHeight, newSize);
        return Text.of("file_details_compressed", fileWidth, fileHeight, fileSize(prepared.originalSize()), newSize);
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        Text status = status();
        if (status != null) {
            canvas.centeredText(status, width / 2, 50, status == error ? Text.RED : Text.GRAY);
        }

        if (!isSingle()) {
            drawList(canvas, mouseX, mouseY);
        } else if (prepared != null) {
            ImageView.draw(canvas, prepared.artwork(), 20, TOP, width - 40, Math.max(20, height - 80 - TOP));
        } else if (image == null) {
            canvas.centeredText(Text.of("drop_hint", Clipboard.KEYS), width / 2, height / 2 - 10, Text.WHITE);
            canvas.centeredText(Text.of("drop_hint_many"), width / 2, height / 2 + 4, Text.GRAY);
        }

        if (isRunning()) {
            // The progress bar, next to the button or above it
            int left = left();
            int y = isSingle() ? height - 22 : height - 46;
            int length = isSingle() ? total() - 64 : total();
            float progress = batch.progress();
            canvas.fill(left, y, left + length, y + 12, 0xFF303030);
            canvas.fill(left, y, left + (int) (length * progress), y + 12, 0xFF40A040);
            canvas.centeredText(Text.of("uploading", (int) (progress * 100)), left + length / 2, y + 2, Text.WHITE);
        }
    }

    /**
     * A helper function to draw the list with the state of each image
     */
    private void drawList(Canvas canvas, int mouseX, int mouseY) {
        int left = left();
        int total = total();
        int visible = visibleRows();
        List<UploadBatch.Item> items = batch.items();
        int nameWidth = total * 11 / 20;
        UploadBatch.Item hovered = null;
        for (int i = first; i < Math.min(items.size(), first + visible); i++) {
            UploadBatch.Item item = items.get(i);
            int y = TOP + (i - first) * ROW;
            canvas.fill(left, y, left + total, y + ROW - 2, 0x60000000);
            canvas.shortText(Text.literal(item.name()), left + 4, y + 2, nameWidth - 8, Text.WHITE);
            Text state = describe(item);
            // Leave some space for the button that removes it
            canvas.shortText(state, left + nameWidth, y + 2, total - nameWidth - ROW - 2, state.color());
            if (mouseX >= left && mouseX < left + total && mouseY >= y && mouseY < y + ROW - 2) {
                hovered = item;
            }
        }
        ScrollBar.draw(canvas, left + total + 3, TOP, visible * ROW - 2, first, visible, items.size());

        // Names and errors can be too long for the list
        if (hovered != null) {
            Text name = Text.literal(hovered.name());
            canvas.tooltip(hovered.error() == null ? Collections.singletonList(name) : List.of(name, hovered.error()), mouseX, mouseY);
        }
    }

    /**
     * A helper function to describe the state of an image
     */
    private Text describe(UploadBatch.Item item) {
        return switch (item.state()) {
            case WAITING -> Text.of("state.waiting").colored(Text.GRAY);
            case LOADING -> Text.of("state.loading");
            case UPLOADING -> Text.of("uploading", (int) (Uploader.progress() * 100));
            case DONE -> Text.of("state.done").colored(Text.GREEN);
            case FAILED -> item.error();
            case CANCELLED -> Text.of("state.cancelled").colored(Text.GRAY);
        };
    }
}
