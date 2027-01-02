// `UploadBatch.java`: Uploads several images one after another, also while the menu is closed
package com.vividpaintings.client;

import com.vividpaintings.client.gui.Text;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Only the current image is in the memory, so the number of images does not matter
 */
public final class UploadBatch {
    // The server allows only a few uploads per second, this only matters for tiny images. In milliseconds
    private static final int RETRY_DELAY = 2000;

    // How often to try again before giving up
    private static final int MAX_RETRIES = 5;

    // After these errors all other images would fail as well
    private static final List<String> FINAL_ERRORS = List.of("no_permission", "too_many", "gallery_damaged");

    // The batch that was started last, null if there is none or if the player does not need its results anymore
    private static UploadBatch current;

    private final List<Item> items = new ArrayList<>();
    private ImageLimits limits;
    private Compression compression = Compression.NONE;
    private boolean hidden;
    private List<String> tags = Collections.emptyList();
    private Item active; // Null if nothing is running
    private boolean cancelled; // Whether the player stopped it, the active image might still wait for the server
    private int version;

    public enum State {
        WAITING,
        LOADING, // Reading and compressing it
        UPLOADING,
        DONE,
        FAILED,
        CANCELLED
    }

    /**
     * One image
     */
    public static final class Item {
        private final ImageSource source;
        private final String name;
        private final int side; // The longer side in blocks, 0 if it is not chosen yet
        private ImageLoader.Prepared prepared; // Only as long as it is needed
        private State state = State.WAITING;
        private Text error;
        private GalleryEntry result;
        private int retries;

        private Item(ImageSource source, String name, int side, ImageLoader.Prepared prepared) {
            this.source = source;
            this.name = name;
            this.side = side;
            this.prepared = prepared;
        }

        public String name() {
            return name;
        }

        public State state() {
            return state;
        }

        /**
         * Get the reason why it failed
         * @return the description, null if it did not fail
         */
        public Text error() {
            return error;
        }

        /**
         * Get the new entry of the gallery
         * @return the entry, null if it is not uploaded
         */
        public GalleryEntry result() {
            return result;
        }
    }

    /**
     * Get the last batch that was started
     * @return the batch, null if there is none or if its results were already seen
     */
    public static UploadBatch current() {
        return current;
    }

    /**
     * Forget the current batch, nothing happens if it is still running
     */
    public static void dismiss() {
        if (current != null && !current.isRunning()) {
            current = null;
        }
    }

    /**
     * Stop without telling the server, has to be called when leaving a world
     */
    static void reset() {
        if (current != null) {
            current.active = null;
            current = null;
        }
    }

    /**
     * Add images to the end, they are uploaded automatically if the batch is already running
     */
    public void add(List<ImageSource> sources) {
        for (ImageSource source : sources) {
            items.add(new Item(source, source.name(), 0, null));
        }
        version++;
    }

    /**
     * Add an image that is already loaded
     * @param side The longer side in blocks
     */
    public void add(ImageLoader.Prepared prepared, String name, int side) {
        items.add(new Item(prepared.source(), name, side, prepared));
        version++;
    }

    /**
     * Remove an image from the list, the one that is being uploaded can not be removed
     */
    public void remove(Item item) {
        if (item == active) return;

        items.remove(item);
        version++;
    }

    /**
     * Get all images in their order, the list can not be changed
     */
    public List<Item> items() {
        return Collections.unmodifiableList(items);
    }

    /**
     * Start to upload all images that wait for it
     * @param newLimits What the server accepts
     * @param newTags   The tags that all images get
     */
    public void start(ImageLimits newLimits, Compression newCompression, boolean newHidden, List<String> newTags) {
        if (isRunning()) return;

        // The server only accepts one image at a time
        if (current != null && current.isRunning()) {
            current.cancel();
            current.stop();
        }
        current = this;
        cancelled = false;
        limits = newLimits;
        compression = newCompression;
        hidden = newHidden;
        tags = newTags;
        next();
    }

    /**
     * Try again to upload everything that did not work or that was cancelled
     */
    public void retry() {
        if (isRunning()) return;

        for (Item item : items) {
            if (item.state == State.FAILED || item.state == State.CANCELLED) {
                item.state = State.WAITING;
                item.error = null;
                item.retries = 0;
            }
        }
        start(limits, compression, hidden, tags);
    }

    /**
     * Stop after everything that is already finished
     * <br>If an image is being uploaded, this has to wait for the server. It could have finished the image just before,
     * and then trying it again would upload it twice
     */
    public void cancel() {
        if (!isRunning() || cancelled) return;

        cancelled = true;
        version++;
        if (active.state == State.UPLOADING) {
            Uploader.cancel();
        } else {
            stop();
        }
    }

    /**
     * Check whether the player stopped it, it can still be running until the server answers
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * A helper function to cancel everything that is not finished
     */
    private void stop() {
        active = null;
        for (Item item : items) {
            if (!isFinished(item)) {
                finish(item, State.CANCELLED, null);
            }
        }
    }

    /**
     * Check whether an image is being uploaded, the next one follows automatically
     */
    public boolean isRunning() {
        return active != null;
    }

    /**
     * Helper to check whether there is nothing left to do for an image
     */
    private static boolean isFinished(Item item) {
        return item.state == State.DONE || item.state == State.FAILED || item.state == State.CANCELLED;
    }

    /**
     * Get the position of the image that is being uploaded
     * @return the index, -1 if nothing is running
     */
    public int activeIndex() {
        return items.indexOf(active);
    }

    /**
     * Count the images with the given state
     */
    public int count(State state) {
        return (int) items.stream().filter(item -> item.state == state).count();
    }

    /**
     * Get a number that changes each time when an image gets another state
     */
    public int version() {
        return version;
    }

    /**
     * Get the progress of all images together
     * @return a number from 0 to 1
     */
    public float progress() {
        if (items.isEmpty()) return 0;

        long finished = items.stream().filter(UploadBatch::isFinished).count();
        return (finished + Uploader.progress()) / items.size();
    }

    /**
     * A helper function to continue with the next image that waits for it, unless the player stopped it
     */
    private void next() {
        if (cancelled) {
            stop();
            return;
        }
        active = items.stream().filter(item -> item.state == State.WAITING).findFirst().orElse(null);
        version++;
        if (active != null) {
            load(active);
        }
    }

    /**
     * A helper function to prepare the active image
     */
    private void load(Item item) {
        item.state = State.LOADING;
        if (item.prepared != null) {
            send(item);
            return;
        }
        Uploader.prepare(item.source, compression, limits, prepared -> {
            // It could have been cancelled in the meantime
            if (item != active || item.state != State.LOADING) return;
            item.prepared = prepared;
            send(item);
        }, reason -> {
            if (item != active || item.state != State.LOADING) return;
            finish(item, State.FAILED, reason);
            next();
        });
    }

    /**
     * A helper function to send the active image to the server
     */
    private void send(Item item) {
        ImageLoader.Prepared prepared = item.prepared;
        int side = item.side > 0 ? item.side : PaintingStyle.bestSide(prepared.artwork().width(), prepared.artwork().height());
        int[] blocks = PaintingStyle.fitBlocks(prepared.artwork().width(), prepared.artwork().height(), side);
        item.state = State.UPLOADING;
        version++;
        Uploader.upload(prepared, item.name, hidden, blocks[0], blocks[1], tags, new Uploader.Listener() {
            /**
             * Remember the new entry and continue with the next image
             */
            @Override
            public void uploaded(GalleryEntry entry) {
                item.result = entry;
                finish(item, State.DONE, null);
                next();
            }

            /**
             * Decide whether the other images can still be uploaded
             */
            @Override
            public void failed(String error) {
                // The reason does not matter if the player does not want it anymore
                if (cancelled) {
                    stop();
                    return;
                }
                if (error.equals("too_fast") && item.retries++ < MAX_RETRIES) {
                    sendLater(item);
                    return;
                }
                finish(item, State.FAILED, Text.error(error));
                if (FINAL_ERRORS.contains(error)) {
                    items.stream().filter(other -> other.state == State.WAITING)
                            .forEach(other -> finish(other, State.FAILED, Text.error(error)));
                }
                next();
            }
        });
    }

    /**
     * A helper function to send an image again after a short time
     */
    private void sendLater(Item item) {
        ClientPlatform platform = PaintingClient.platform();
        item.state = State.LOADING;
        Thread.ofPlatform().daemon().name("Vivid Paintings upload timer").start(() -> {
            try {
                Thread.sleep(RETRY_DELAY);
            } catch (InterruptedException e) {
                // Only happens when the game stops
                return;
            }
            platform.execute(() -> {
                // If it was cancelled and started again in the meantime, it is still being loaded and has no data yet
                if (item == active && item.state == State.LOADING && item.prepared != null) {
                    send(item);
                }
            });
        });
    }

    /**
     * Helper to end the upload of an image, its data is not needed anymore
     */
    private void finish(Item item, State state, Text error) {
        item.state = state;
        item.error = error;
        item.prepared = null;
        version++;
    }
}
