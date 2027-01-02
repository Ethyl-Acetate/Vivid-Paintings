// `Slideshow.java`: The additional images of a painting, and when to switch between them
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The first image is the normal one of the painting, so a painting without a slideshow is nothing special
 * @param others   All images behind the first one
 * @param mode     What decides which image is visible
 * @param interval Ticks until the next image follows, only used by `Mode.TIMER`.
 *                 The server can have a higher limit, which is not stored here
 */
public record Slideshow(List<Slide> others, Mode mode, int interval) {
    // The maximum number of images including the first one, there is one for each strength of a redstone signal
    public static final int MAX_SLIDES = 16;

    // The longest interval is one hour
    public static final int MAX_INTERVAL = 72000;

    // No additional images
    public static final Slideshow NONE = new Slideshow(Collections.emptyList(), Mode.TIMER, 100);

    public static final Schema<Slideshow> SCHEMA = Schema.<Slideshow>builder()
            .add("Others", Type.list(Slide.SCHEMA, MAX_SLIDES - 1), NONE.others, Slideshow::others)
            .add("Mode", Type.choice(Mode.class), NONE.mode, Slideshow::mode)
            .add("Interval", Type.integer(1, MAX_INTERVAL), NONE.interval, Slideshow::interval)
            .build(v -> new Slideshow(v.next(), v.next(), v.next()));

    public enum Mode {
        TIMER, // The next image follows after some time
        PULSE, // The next image follows each time a redstone signal starts
        SIGNAL; // The strength of the redstone signal is the number of the image, starting at 0

        /**
         * Check whether the server has to look at redstone signals
         */
        public boolean usesRedstone() {
            return this != TIMER;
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
     * Get the number of images including the first one
     */
    public int count() {
        return others.size() + 1;
    }

    /**
     * Find the image that belongs to a moment, this gives the same result for all players without sending anything
     * @param time    The age of the world in ticks
     * @param fastest The shortest interval the server allows, in ticks
     */
    public int indexAt(long time, int fastest) {
        long step = Math.floorDiv(time, (long) Math.max(interval, fastest));
        return (int) Math.floorMod(step, (long) count());
    }

    /**
     * Find the image that belongs to a redstone signal, signals without an own image show the last one
     */
    public int indexFor(int signal) {
        return Math.max(0, Math.min(count() - 1, signal));
    }
}
