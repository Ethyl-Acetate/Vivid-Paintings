// `Slideshow.java`: The additional images of a painting, and when to switch between them
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The first image is the normal one of the painting, so a painting without a slideshow is nothing special
 * @param others    All images behind the first one
 * @param mode      What decides which image is visible
 * @param interval  Ticks until the next image follows, only used by `Mode.TIMER`.
 *                  The server can have a higher limit, which is not stored here
 * @param clickable Whether players can go to the next image with a click, has no effect if a redstone signal decides
 * @param shuffle   Whether the images follow in a random order, has no effect in the mode `SIGNAL`
 */
public record Slideshow(List<Slide> others, Mode mode, int interval, boolean clickable, boolean shuffle) {
    // The maximum number of images including the first one, there is one for each strength of a redstone signal
    public static final int MAX_SLIDES = 16;

    // The longest interval is one hour
    public static final int MAX_INTERVAL = 72000;

    // The time of a client can be behind the one of the server by less than this many ticks
    public static final int MAX_DELAY = 200;

    // No additional images
    public static final Slideshow NONE = new Slideshow(Collections.emptyList(), Mode.TIMER, 100, true, false);

    public static final Schema<Slideshow> SCHEMA = Schema.<Slideshow>builder()
            .add("Others", Type.list(Slide.SCHEMA, MAX_SLIDES - 1), NONE.others, Slideshow::others)
            .add("Mode", Type.choice(Mode.class), NONE.mode, Slideshow::mode)
            .add("Interval", Type.integer(1, MAX_INTERVAL), NONE.interval, Slideshow::interval)
            .add("Clickable", Type.bool(), NONE.clickable, Slideshow::clickable)
            .add("Shuffle", Type.bool(), NONE.shuffle, Slideshow::shuffle)
            .build(v -> new Slideshow(v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Mode {
        STILL, // Nothing happens until a player clicks on it
        TIMER, // The next image follows after some time
        PULSE, // The next image follows each time a redstone signal starts
        SIGNAL; // The strength of the redstone signal is the number of the image, starting at 0

        /**
         * Check whether the server has to look at redstone signals
         */
        public boolean usesRedstone() {
            return this == PULSE || this == SIGNAL;
        }

        /**
         * Check whether the images can follow in a random order
         */
        public boolean canShuffle() {
            return this != SIGNAL;
        }
    }

    /**
     * Constructor
     * <br>Leaves out images that can not be shown, and everything above the limit
     */
    public Slideshow {
        List<Slide> valid = new ArrayList<>();
        for (Slide slide : others) {
            if (!slide.artwork().isBlank() && valid.size() < MAX_SLIDES - 1) {
                valid.add(slide);
            }
        }
        others = Collections.unmodifiableList(valid);
    }

    /**
     * Get the settings of a slideshow that has no images yet
     */
    public static Slideshow of(Mode mode, int interval) {
        return NONE.withMode(mode).withInterval(interval);
    }

    /**
     * Create a copy with the same settings and other images
     */
    public Slideshow withOthers(List<Slide> slides) {
        return new Slideshow(slides, mode, interval, clickable, shuffle);
    }

    public Slideshow withMode(Mode value) {
        return new Slideshow(others, value, interval, clickable, shuffle);
    }

    public Slideshow withInterval(int value) {
        return new Slideshow(others, mode, value, clickable, shuffle);
    }

    public Slideshow withClickable(boolean value) {
        return new Slideshow(others, mode, interval, value, shuffle);
    }

    public Slideshow withShuffle(boolean value) {
        return new Slideshow(others, mode, interval, clickable, value);
    }

    /**
     * Get the number of images including the first one
     */
    public int count() {
        return others.size() + 1;
    }

    /**
     * Check whether a click with an empty hand shows the next image, instead of opening the menu
     */
    public boolean turnsOnClick() {
        return count() > 1 && clickable && !mode.usesRedstone();
    }

    /**
     * Check whether the order of the images is random
     */
    public boolean isShuffled() {
        return shuffle && mode.canShuffle();
    }

    /**
     * Find out how often the image changed until a moment, this gives the same result for all players without sending anything
     * @param position What the server knows
     * @param time     The age of the world in ticks
     * @param fastest  The shortest interval the server allows, in ticks
     */
    public long stepAt(SlidePosition position, long time, int fastest) {
        if (mode != Mode.TIMER) return position.step();

        long elapsed = time - position.since();
        // Someone just turned the page, but our clock is a bit too slow. Do not show the previous image again
        if (elapsed < 0 && elapsed > -MAX_DELAY) {
            elapsed = 0;
        }
        return position.step() + Math.floorDiv(elapsed, (long) Math.max(interval, fastest));
    }

    /**
     * Find the image that belongs to a step
     * @param seed Decides about a random order, see `PaintingData.slideSeed`
     */
    public int indexOf(long step, long seed) {
        if (mode == Mode.SIGNAL) return indexFor((int) step);
        return isShuffled() ? SlideOrder.at(step, count(), seed) : Math.floorMod(step, count());
    }

    /**
     * Find the closest following step that shows a certain image
     * @param step The first step that is allowed
     */
    public long findStep(int index, long step, long seed) {
        if (mode == Mode.SIGNAL) return index;

        // Each round contains all images, and a round can start in the middle of this search
        for (long next = step; next < step + 2L * count(); next++) {
            if (indexOf(next, seed) == index) return next;
        }
        throw new IllegalArgumentException("There is no image with the number " + index + ".");
    }

    /**
     * Find the image that belongs to a redstone signal, signals without an own image show the last one
     */
    public int indexFor(int signal) {
        return Math.max(0, Math.min(count() - 1, signal));
    }
}
