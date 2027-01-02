// `SlideSwitch.java`: Decides which image of a slideshow is visible, as far as the server has to know it
package com.vividpaintings.server;

import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.SlidePosition;
import com.vividpaintings.painting.Slideshow;

/**
 * Each painting in the world has its own one. It is changed by players, by redstone signals and by commands.
 * <br>A timer does not change it, as everyone can calculate the image from the time
 */
public final class SlideSwitch {
    // The name of the number that is saved together with the painting
    public static final String KEY = "VividPaintingSlide";

    // The name of the time that belongs to it
    public static final String TIME_KEY = "VividPaintingSlideTime";

    // Ticks between two looks at the redstone signal. The shortest pulse of an observer or a repeater has the same length, so none is missed
    public static final int CHECK_INTERVAL = 2;

    // The strongest signal of Minecraft
    public static final int MAX_SIGNAL = 15;

    private SlidePosition position = SlidePosition.START; // What is visible
    private int wanted; // The step that belongs to the redstone signal, `position` can be behind it if the signal changes too fast
    private long changedAt; // When `position` changed for the last time
    private boolean powered; // Whether there was a signal the last time
    private boolean watching; // Whether `powered` is known, otherwise the next signal could have started long ago
    private PaintingData last; // The painting as it was the last time, null if it is not known yet

    /**
     * Get what the clients have to know
     */
    public SlidePosition position() {
        return position;
    }

    /**
     * Get what has to be saved, this also contains pulses that are not visible yet
     */
    public SlidePosition saved() {
        return new SlidePosition(wanted, position.since());
    }

    /**
     * Continue with what was saved
     */
    public void load(SlidePosition saved) {
        position = saved;
        wanted = saved.step();
        last = null;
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
     * Get the number of the image that is visible now, starting at 0
     * @param time    The age of the world in ticks
     * @param fastest The shortest time between two changes, in ticks
     */
    public int index(PaintingData data, long time, int fastest) {
        adapt(data, time, fastest);
        return data.slideAt(position, time, fastest);
    }

    /**
     * A helper function to keep the visible image after someone changed the slideshow
     */
    private void adapt(PaintingData data, long time, int fastest) {
        PaintingData previous = last;
        last = data;
        // This is nearly always the case
        if (previous == null || previous == data) return;

        Slideshow before = previous.slideshow();
        Slideshow after = data.slideshow();
        boolean same = before.mode() == after.mode() && before.isShuffled() == after.isShuffled() && before.count() == after.count() &&
                       previous.slideSeed() == data.slideSeed();
        if (same) return;

        if (after.mode() == Slideshow.Mode.TIMER) {
            // A new timer starts together with all others, so the same slideshows always show the same image
            if (before.mode() != after.mode()) {
                position = SlidePosition.START;
            }
        } else {
            // The image could have been the last one, and now there are fewer
            int index = Math.min(previous.slideAt(position, time, fastest), after.count() - 1);
            position = new SlidePosition((int) after.findStep(index, 0, data.slideSeed()), 0);
        }
        wanted = position.step();
        // The signal could have another meaning now
        watching = false;
    }

    /**
     * Helper to check whether the last change is long enough ago. The time can only go backward if someone edited the world
     */
    private static boolean isAllowed(long changed, long time, int fastest) {
        return time - changed >= fastest || time < changed;
    }

    /**
     * Handle the current redstone signal
     * @param signal  Its strength, 0 if there is none
     * @param time    The age of the world in ticks
     * @param fastest The shortest time between two changes, in ticks. No pulse is lost if they come faster, but some images are skipped
     */
    public void update(PaintingData data, int signal, long time, int fastest) {
        // 1. Find the image that belongs to the signal
        adapt(data, time, fastest);
        Slideshow slideshow = data.slideshow();
        if (slideshow.mode() == Slideshow.Mode.SIGNAL) {
            wanted = slideshow.indexFor(signal);
        } else if (watching && signal > 0 && !powered) {
            wanted = following(slideshow, wanted);
        }
        powered = signal > 0;
        watching = true;

        // 2. Show it, but not too soon after the last change
        if (wanted != position.step() && isAllowed(changedAt, time, fastest)) {
            position = new SlidePosition(wanted, position.since());
            changedAt = time;
        }
    }

    /**
     * Helper to get the next step. Only a random order needs to know how many images were shown before
     */
    private static int following(Slideshow slideshow, long step) {
        return slideshow.isShuffled() ? (int) (step + 1) : Math.floorMod(step + 1, slideshow.count());
    }

    /**
     * Show the next image because a player wants to see it. A timer starts again from there
     * @return true if it worked, false if the last change was too recent or if a redstone signal decides
     */
    public boolean turnPage(PaintingData data, long time, int fastest) {
        adapt(data, time, fastest);
        Slideshow slideshow = data.slideshow();
        if (slideshow.count() == 1 || slideshow.mode().usesRedstone() || !isReady(slideshow, time, fastest)) return false;

        moveTo(following(slideshow, slideshow.stepAt(position, time, fastest)), time);
        return true;
    }

    /**
     * Show a certain image because of a command
     * @param index The number of the image, starting at 0
     * @return      the name of the error, null if it worked
     */
    public String showPage(PaintingData data, int index, long time, int fastest) {
        adapt(data, time, fastest);
        Slideshow slideshow = data.slideshow();
        if (index < 0 || index >= slideshow.count()) return "no_page";
        // The next look at the signal would undo it
        if (slideshow.mode() == Slideshow.Mode.SIGNAL) return "page_signal";
        if (data.slideAt(position, time, fastest) == index) return "unchanged";
        if (!isReady(slideshow, time, fastest)) return "too_fast";

        long step = slideshow.stepAt(position, time, fastest);
        moveTo((int) slideshow.findStep(index, slideshow.isShuffled() ? step : 0, data.slideSeed()), time);
        return null;
    }

    /**
     * A helper function to check whether the visible image was there for long enough
     */
    private boolean isReady(Slideshow slideshow, long time, int fastest) {
        long changed = changedAt;
        if (slideshow.mode() == Slideshow.Mode.TIMER) {
            // The timer could have changed it just now
            long steps = slideshow.stepAt(position, time, fastest) - position.step();
            changed = Math.max(changed, position.since() + steps * Math.max(slideshow.interval(), fastest));
        }
        return isAllowed(changed, time, fastest);
    }

    /**
     * Helper to go to another step right now
     */
    private void moveTo(int step, long time) {
        position = new SlidePosition(step, time);
        wanted = step;
        changedAt = time;
    }
}
