// `SlideSwitch.java`: Decides which image of a slideshow is visible if it is controlled by redstone
package com.vividpaintings.server;

import com.vividpaintings.painting.Slideshow;

/**
 * Each painting in the world has its own one. Slideshows with a timer do not need it, as every client knows the time
 */
public final class SlideSwitch {
    // The name of the number that is saved together with the painting
    public static final String KEY = "VividPaintingSlide";

    // Ticks between two looks at the redstone signal. The shortest pulse of an observer or a repeater has the same length, so none is missed
    public static final int CHECK_INTERVAL = 2;

    // The strongest signal of Minecraft
    public static final int MAX_SIGNAL = 15;

    private int wanted; // The image that belongs to the signal
    private int visible; // Can be behind `wanted` if the signal changes too fast
    private long changedAt; // When `visible` changed for the last time
    private boolean powered; // Whether there was a signal the last time
    private boolean watching; // Whether `powered` is known, otherwise the next signal could have started long ago

    /**
     * Get the number that has to be saved
     */
    public int saved() {
        return wanted;
    }

    /**
     * Continue with the image that was saved, a number that is too large is corrected later
     */
    public void load(int saved) {
        wanted = Math.max(0, saved);
        visible = wanted;
        watching = false;
    }

    /**
     * Has to be called while the signal is not important, so an old one does not count as a new pulse afterward
     */
    public void pause() {
        watching = false;
    }

    /**
     * Get the weakest signal where it is not necessary to look for a stronger one
     */
    public static int enough(Slideshow.Mode mode) {
        return mode == Slideshow.Mode.SIGNAL ? MAX_SIGNAL : 1;
    }

    /**
     * Handle the current signal
     * @param signal  Its strength, 0 if there is none
     * @param time    The age of the world in ticks
     * @param fastest The shortest time between two changes, in ticks. No pulse is lost if they come faster, but some images are skipped
     * @return        the image that has to be visible now
     */
    public int update(Slideshow slideshow, int signal, long time, int fastest) {
        // 1. Find the image that belongs to the signal
        if (slideshow.mode() == Slideshow.Mode.SIGNAL) {
            wanted = slideshow.indexFor(signal);
        } else {
            // Someone could have removed images in the meantime
            wanted = Math.min(wanted, slideshow.count() - 1);
            if (watching && signal > 0 && !powered) {
                wanted = (wanted + 1) % slideshow.count();
            }
        }
        powered = signal > 0;
        watching = true;

        // 2. Show it, but not too soon after the last change. The time can only go backwards if someone edited the world
        boolean allowed = time - changedAt >= fastest || time < changedAt;
        if (wanted != visible && allowed) {
            visible = wanted;
            changedAt = time;
        }
        return Math.min(visible, slideshow.count() - 1);
    }
}
