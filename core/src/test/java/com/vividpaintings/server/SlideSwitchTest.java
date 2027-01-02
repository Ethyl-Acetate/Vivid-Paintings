// `SlideSwitchTest.java`: Tests how redstone signals, players and commands switch the images of a slideshow
package com.vividpaintings.server;

import com.vividpaintings.image.Hash;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.SlidePosition;
import com.vividpaintings.painting.Slideshow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideSwitchTest {
    /**
     * Helper to create a painting with a slideshow
     */
    private static PaintingData painting(int count, Slideshow settings) {
        List<Slide> slides = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            slides.add(new Slide(new Artwork(Hash.of(new byte[i + 1]), "", 30, 20, false), Slide.NOBODY, "", ""));
        }
        return PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, settings);
    }

    private static PaintingData painting(int count, Slideshow.Mode mode) {
        return painting(count, Slideshow.of(mode, 100));
    }

    /**
     * Helper to handle a signal
     * @return the number of the image that is visible afterward
     */
    private static int update(SlideSwitch slideSwitch, PaintingData data, int signal, long time, int fastest) {
        slideSwitch.update(data, signal, time, fastest);
        return slideSwitch.index(data, time, fastest);
    }

    /**
     * Only the start of a signal counts, and it starts again after the last image
     */
    @Test
    void pulsesShowTheNextImage() {
        PaintingData data = painting(3, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        long time = 1000;
        // The signal was already there when the painting was hung up
        assertEquals(0, update(slideSwitch, data, 15, time, 5));
        for (int pulse = 1; pulse <= 7; pulse++) {
            time += 20;
            assertEquals((pulse - 1) % 3, update(slideSwitch, data, 0, time, 5));
            assertEquals(pulse % 3, update(slideSwitch, data, 1 + pulse, time + 2, 5));
            // Another strength is not a new pulse
            assertEquals(pulse % 3, update(slideSwitch, data, 15, time + 10, 5));
        }
        // A click would only confuse whatever counts the pulses
        assertFalse(slideSwitch.turnPage(data, time + 1000, 5));
    }

    /**
     * No pulse gets lost if they are too fast, but not every image is shown
     */
    @Test
    void changesAreLimited() {
        PaintingData data = painting(16, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        int visible = update(slideSwitch, data, 0, 0, 5);
        long changed = -100;
        int pulses = 0;
        for (int time = 2; time < 400; time += 2) {
            boolean powered = time % 4 == 2;
            pulses += powered ? 1 : 0;
            int next = update(slideSwitch, data, powered ? 15 : 0, time, 5);
            if (next != visible) {
                assertTrue(time - changed >= 5, "Changed after " + (time - changed) + " ticks");
                changed = time;
                visible = next;
            }
        }
        assertEquals(pulses % 16, slideSwitch.saved().step());
        // The last pulse is shown a bit later, without any other signal
        assertEquals(pulses % 16, update(slideSwitch, data, 0, 410, 5));
        // Someone set the time of the world back
        slideSwitch.update(data, 15, 10, 1200);
        assertEquals((pulses + 1) % 16, update(slideSwitch, data, 15, 12, 1200));
    }

    /**
     * The strength of the signal is the number of the image
     */
    @Test
    void strengthChoosesTheImage() {
        SlideSwitch slideSwitch = new SlideSwitch();
        for (int signal = 0; signal <= SlideSwitch.MAX_SIGNAL; signal++) {
            assertEquals(signal, update(slideSwitch, painting(16, Slideshow.Mode.SIGNAL), signal, 100 * signal, 5));
        }
        assertEquals(3, update(slideSwitch, painting(4, Slideshow.Mode.SIGNAL), 15, 5000, 5));
        assertEquals(0, update(slideSwitch, painting(4, Slideshow.Mode.SIGNAL), 0, 6000, 5));
        assertFalse(slideSwitch.turnPage(painting(4, Slideshow.Mode.SIGNAL), 7000, 5));
        assertEquals("page_signal", slideSwitch.showPage(painting(4, Slideshow.Mode.SIGNAL), 1, 7000, 5));
    }

    /**
     * The painting continues where it was after the world was closed
     */
    @Test
    void savedImageStays() {
        PaintingData data = painting(5, Slideshow.Mode.PULSE);
        SlideSwitch slideSwitch = new SlideSwitch();
        slideSwitch.load(new SlidePosition(3, 0));
        // This signal started before it was saved
        assertEquals(3, update(slideSwitch, data, 15, 7, 1200));
        assertEquals(3, slideSwitch.saved().step());

        // 1. Nothing counts while nobody looks at the signal
        slideSwitch.update(data, 0, 9, 5);
        slideSwitch.pause();
        assertEquals(3, update(slideSwitch, data, 15, 5000, 5));

        // 2. Damaged saves
        for (int step : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE, -1}) {
            slideSwitch.load(new SlidePosition(step, Long.MIN_VALUE));
            assertEquals(Math.floorMod(step, 5), update(slideSwitch, data, 0, 6000, 5));
        }
    }

    /**
     * A click shows the next image and nothing else
     */
    @Test
    void playersTurnThePage() {
        PaintingData data = painting(3, Slideshow.Mode.STILL);
        SlideSwitch slideSwitch = new SlideSwitch();
        assertEquals(0, slideSwitch.index(data, 100, 10));
        assertEquals(0, slideSwitch.index(data, 1_000_000, 10));
        for (int click = 1; click <= 7; click++) {
            assertTrue(slideSwitch.turnPage(data, 1000 + 20 * click, 10));
            assertEquals(click % 3, slideSwitch.index(data, 1000 + 20 * click, 10));
            // Too fast, but it does not count as another click
            assertFalse(slideSwitch.turnPage(data, 1009 + 20 * click, 10));
            assertEquals(click % 3, slideSwitch.index(data, 1010 + 20 * click, 10));
        }
        assertFalse(slideSwitch.turnPage(painting(1, Slideshow.Mode.STILL), 9000, 10));
    }

    /**
     * After a click the next image has its full time
     */
    @Test
    void clicksRestartTheTimer() {
        PaintingData data = painting(3, Slideshow.Mode.TIMER);
        SlideSwitch slideSwitch = new SlideSwitch();
        assertEquals(SlidePosition.START, slideSwitch.position());
        assertEquals(1, slideSwitch.index(data, 150, 10));
        assertTrue(slideSwitch.turnPage(data, 150, 10));
        SlidePosition turned = slideSwitch.position();
        assertEquals(new SlidePosition(2, 150), turned);
        assertEquals(2, slideSwitch.index(data, 249, 10));
        assertEquals(0, slideSwitch.index(data, 250, 10));
        assertEquals(1, slideSwitch.index(data, 350, 10));
        // The clients calculate this on their own, so nothing else changed
        assertEquals(turned, slideSwitch.position());

        // The timer changed the image just before the click
        assertFalse(slideSwitch.turnPage(data, 355, 10));
        assertTrue(slideSwitch.turnPage(data, 360, 10));
        assertEquals(2, slideSwitch.index(data, 360, 10));
    }

    /**
     * Each round of a random order contains all images once, also if players turn the pages
     */
    @Test
    void randomOrderContainsEverything() {
        for (Slideshow.Mode mode : new Slideshow.Mode[]{Slideshow.Mode.STILL, Slideshow.Mode.TIMER}) {
            PaintingData data = painting(5, Slideshow.of(mode, 100).withShuffle(true));
            SlideSwitch slideSwitch = new SlideSwitch();
            int last = slideSwitch.index(data, 0, 10);
            for (int round = 0; round < 20; round++) {
                Set<Integer> shown = new HashSet<>(Set.of(last));
                for (int i = 1; i < 5; i++) {
                    assertTrue(slideSwitch.turnPage(data, 1000L * round + 20 * i, 10) || mode == Slideshow.Mode.TIMER);
                    last = slideSwitch.index(data, 1000L * round + 20 * i, 10);
                    shown.add(last);
                }
                if (mode == Slideshow.Mode.STILL) {
                    assertEquals(5, shown.size());
                }
                int previous = last;
                slideSwitch.turnPage(data, 1000L * round + 100, 10);
                last = slideSwitch.index(data, 1000L * round + 100, 10);
                assertNotEquals(previous, last);
            }
        }
    }

    /**
     * Commands can go to every image
     */
    @Test
    void commandsChooseTheImage() {
        for (Slideshow.Mode mode : new Slideshow.Mode[]{Slideshow.Mode.STILL, Slideshow.Mode.TIMER, Slideshow.Mode.PULSE}) {
            for (boolean shuffle : new boolean[]{false, true}) {
                PaintingData data = painting(6, Slideshow.of(mode, 100).withShuffle(shuffle));
                SlideSwitch slideSwitch = new SlideSwitch();
                long time = 50;
                for (int page : new int[]{3, 5, 0, 1, 4, 2}) {
                    time += 30;
                    String expected = slideSwitch.index(data, time, 10) == page ? "unchanged" : null;
                    assertEquals(expected, slideSwitch.showPage(data, page, time, 10));
                    assertEquals(page, slideSwitch.index(data, time, 10));
                }
                assertEquals("unchanged", slideSwitch.showPage(data, 2, time, 10));
                assertEquals("too_fast", slideSwitch.showPage(data, 3, time + 5, 10));
                assertEquals("no_page", slideSwitch.showPage(data, 6, time + 50, 10));
                assertEquals("no_page", slideSwitch.showPage(data, -1, time + 50, 10));
                assertEquals(2, slideSwitch.index(data, time + 50, 10));
            }
        }
    }

    /**
     * The visible image stays if someone changes the settings, as long as it still exists
     */
    @Test
    void settingsKeepTheImage() {
        SlideSwitch slideSwitch = new SlideSwitch();
        PaintingData timer = painting(5, Slideshow.Mode.TIMER);
        assertEquals(3, slideSwitch.index(timer, 350, 10));
        PaintingData still = painting(5, Slideshow.Mode.STILL);
        assertEquals(3, slideSwitch.index(still, 350, 10));
        assertEquals(3, slideSwitch.index(still, 9999, 10));
        // Another order has other steps
        PaintingData shuffled = painting(5, Slideshow.of(Slideshow.Mode.STILL, 100).withShuffle(true));
        assertEquals(3, slideSwitch.index(shuffled, 9999, 10));
        assertEquals(1, slideSwitch.index(painting(2, Slideshow.Mode.STILL), 9999, 10));
        // A timer always starts together with all others
        assertEquals(4, slideSwitch.index(timer, 450, 10));
        assertEquals(SlidePosition.START, slideSwitch.position());
        assertNull(slideSwitch.showPage(timer, 1, 480, 10));
    }
}
