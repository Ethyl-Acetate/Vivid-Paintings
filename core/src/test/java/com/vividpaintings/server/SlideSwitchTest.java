// `SlideSwitchTest.java`: Tests how redstone signals switch the images of a slideshow
package com.vividpaintings.server;

import com.vividpaintings.image.Hash;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideSwitchTest {
    /**
     * Helper to create a slideshow
     */
    private static Slideshow slideshow(int count, Slideshow.Mode mode) {
        Slide slide = new Slide(new Artwork(Hash.of(new byte[1]), "", 30, 20, false), Slide.NOBODY, "");
        return new Slideshow(Collections.nCopies(count - 1, slide), mode, 100);
    }

    /**
     * Only the start of a signal counts, and it starts again after the last image
     */
    @Test
    void pulsesShowTheNextImage() {
        Slideshow slideshow = slideshow(3, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        long time = 1000;
        // The signal was already there when the painting was hung up
        assertEquals(0, slideSwitch.update(slideshow, 15, time, 5));
        for (int pulse = 1; pulse <= 7; pulse++) {
            time += 20;
            assertEquals((pulse - 1) % 3, slideSwitch.update(slideshow, 0, time, 5));
            assertEquals(pulse % 3, slideSwitch.update(slideshow, 1 + pulse, time + 2, 5));
            // Another strength is not a new pulse
            assertEquals(pulse % 3, slideSwitch.update(slideshow, 15, time + 10, 5));
        }
    }

    /**
     * No pulse gets lost if they are too fast, but not every image is shown
     */
    @Test
    void changesAreLimited() {
        Slideshow slideshow = slideshow(16, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        int visible = slideSwitch.update(slideshow, 0, 0, 5);
        long changed = -100;
        int pulses = 0;
        for (int time = 2; time < 400; time += 2) {
            boolean powered = time % 4 == 2;
            pulses += powered ? 1 : 0;
            int next = slideSwitch.update(slideshow, powered ? 15 : 0, time, 5);
            if (next != visible) {
                assertTrue(time - changed >= 5, "Changed after " + (time - changed) + " ticks");
                changed = time;
                visible = next;
            }
        }
        assertEquals(pulses % 16, slideSwitch.saved());
        // The last pulse is shown a bit later, without any other signal
        assertEquals(pulses % 16, slideSwitch.update(slideshow, 0, 410, 5));
        // Someone set the time of the world back
        slideSwitch.update(slideshow, 15, 10, 1200);
        assertEquals((pulses + 1) % 16, slideSwitch.update(slideshow, 15, 12, 1200));
    }

    /**
     * The strength of the signal is the number of the image
     */
    @Test
    void strengthChoosesTheImage() {
        SlideSwitch slideSwitch = new SlideSwitch();
        for (int signal = 0; signal <= SlideSwitch.MAX_SIGNAL; signal++) {
            assertEquals(signal, slideSwitch.update(slideshow(16, Slideshow.Mode.SIGNAL), signal, 100 * signal, 5));
        }
        assertEquals(3, slideSwitch.update(slideshow(4, Slideshow.Mode.SIGNAL), 15, 5000, 5));
        assertEquals(0, slideSwitch.update(slideshow(4, Slideshow.Mode.SIGNAL), 0, 6000, 5));
    }

    /**
     * The painting continues where it was after the world was closed
     */
    @Test
    void savedImageStays() {
        Slideshow slideshow = slideshow(5, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        slideSwitch.load(3);
        // This signal started before it was saved
        assertEquals(3, slideSwitch.update(slideshow, 15, 7, 1200));
        assertEquals(3, slideSwitch.saved());

        // 1. Nothing counts while nobody looks at the signal
        slideSwitch.update(slideshow, 0, 9, 5);
        slideSwitch.pause();
        assertEquals(3, slideSwitch.update(slideshow, 15, 5000, 5));

        // 2. Damaged saves and images that were removed
        slideSwitch.load(Integer.MIN_VALUE);
        assertEquals(0, slideSwitch.update(slideshow, 0, 6000, 5));
        slideSwitch.load(Integer.MAX_VALUE);
        assertEquals(4, slideSwitch.update(slideshow, 0, 7000, 5));
        assertEquals(1, slideSwitch.update(slideshow(2, Slideshow.Mode.PULSE), 0, 7002, 5));
    }
}
