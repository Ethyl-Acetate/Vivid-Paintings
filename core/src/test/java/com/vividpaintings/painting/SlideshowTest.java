// `SlideshowTest.java`: Tests the images of a slideshow, when they are visible and where they are on the painting
package com.vividpaintings.painting;

import com.vividpaintings.data.ByteReader;
import com.vividpaintings.data.ByteWriter;
import com.vividpaintings.data.Tree;
import com.vividpaintings.image.Hash;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideshowTest {
    // A blank painting that can have several images
    private static final PaintingData UPGRADED = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW);

    /**
     * Helper to create an image
     */
    private static Slide slide(int number, int width, int height) {
        return new Slide(new Artwork(Hash.of(new byte[number + 1]), "", width, height, false), new UUID(5, number), "Player" + number, "");
    }

    /**
     * Helper to create several images
     */
    private static List<Slide> slides(int count) {
        List<Slide> slides = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            slides.add(slide(i, 300, 200));
        }
        return slides;
    }

    /**
     * There must be no way to show several images without the upgrade
     */
    @Test
    void slideshowsNeedTheUpgrade() {
        List<Slide> slides = slides(4);
        PaintingData data = UPGRADED.withSlides(slides, Slideshow.of(Slideshow.Mode.SIGNAL, 30));
        assertEquals(4, data.slideCount());
        assertEquals(slides, data.slides());
        assertEquals(slides.get(0).artwork(), data.artwork());
        assertEquals("Player0", data.uploaderName());

        // 1. Without the upgrade only the first image is left
        PaintingData normal = PaintingData.DEFAULT.withSlides(slides, Slideshow.of(Slideshow.Mode.SIGNAL, 30));
        assertEquals(slides.subList(0, 1), normal.slides());
        assertEquals(Slideshow.NONE, normal.slideshow());
        // A save that was changed by hand
        Tree forged = new Tree();
        data.save().values().forEach((name, value) -> {
            if (!name.equals("Upgrades")) {
                forged.put(name, value);
            }
        });
        assertEquals(normal, PaintingData.load(forged));

        // 2. Copying needs it as well, unless there is only one image
        assertFalse(PaintingData.DEFAULT.canCopy(data));
        assertTrue(PaintingData.DEFAULT.canCopy(normal));
        assertTrue(UPGRADED.canCopy(data));
        assertEquals(data.slideshow(), UPGRADED.withContentOf(data).slideshow());
        assertEquals(1, PaintingData.DEFAULT.withContentOf(data).slideCount());

        // 3. A blank painting has nothing that could follow
        assertEquals(UPGRADED, data.withArtwork(Artwork.BLANK));
    }

    /**
     * Items keep all images only if the player wants that
     */
    @Test
    void itemsKeepTheImages() throws Exception {
        PaintingData data = UPGRADED.withSlides(slides(Slideshow.MAX_SLIDES), Slideshow.of(Slideshow.Mode.PULSE, 30)).withOwner(new UUID(1, 2), "Alice");
        assertEquals(UPGRADED, data.asItem(false));
        assertEquals(data.slides(), data.asItem(true).slides());
        assertEquals(data, PaintingData.load(data.save()));

        ByteWriter out = new ByteWriter();
        PaintingData.SCHEMA.write(out, data);
        ByteReader in = new ByteReader(out.toBytes());
        assertEquals(data, PaintingData.SCHEMA.read(in));
        in.finish();
        // Items are limited to 8 KiB, and there are also 16 long names and preview files
        assertTrue(out.toBytes().length < 4000, "A full slideshow needs " + out.toBytes().length + " bytes");
    }

    /**
     * Images that can not be shown are left out, and there is a limit
     */
    @Test
    void imagesAreChecked() {
        List<Slide> slides = slides(40);
        assertEquals(slides.subList(0, Slideshow.MAX_SLIDES), UPGRADED.withSlides(slides, Slideshow.of(Slideshow.Mode.TIMER, 1)).slides());
        slides.set(1, new Slide(Artwork.BLANK, Slide.NOBODY, "", ""));
        assertEquals(slides.get(2), UPGRADED.withSlides(slides, Slideshow.of(Slideshow.Mode.TIMER, 1)).slide(1));

        PaintingData data = UPGRADED.withSlides(slides(3), Slideshow.of(Slideshow.Mode.TIMER, 1));
        assertEquals(slide(2, 300, 200), data.findSlide(slide(2, 1, 1).artwork().hash()));
        assertNull(data.findSlide(slide(3, 1, 1).artwork().hash()));
        assertNull(UPGRADED.findSlide(""));
        assertTrue(data.uses(slide(0, 1, 1).artwork().hash()) && data.uses(slide(2, 1, 1).artwork().hash()));
        assertFalse(data.uses(slide(3, 1, 1).artwork().hash()));
    }

    /**
     * The timer never stops, and the server decides about the highest speed
     */
    @Test
    void timerDependsOnTheWorld() {
        PaintingData data = UPGRADED.withSlides(slides(3), Slideshow.of(Slideshow.Mode.TIMER, 10));
        Slideshow slideshow = data.slideshow();
        assertEquals(3, slideshow.count());
        for (int time = 0; time < 100; time++) {
            assertEquals(time / 10 % 3, data.slideAt(SlidePosition.START, time, 5));
            assertEquals(time / 25 % 3, data.slideAt(SlidePosition.START, time, 25));
        }
        // Another mod could have set the time of the world to something strange
        assertEquals(1, data.slideAt(SlidePosition.START, -Slideshow.MAX_DELAY, 5));
        assertTrue(data.slideAt(SlidePosition.START, Long.MAX_VALUE, 1) < 3);

        // Someone turned the page at 1000, a client whose clock is a bit late must not show the image before that
        SlidePosition turned = new SlidePosition(1, 1000);
        assertEquals(1, data.slideAt(turned, 990, 5));
        assertEquals(1, data.slideAt(turned, 1009, 5));
        assertEquals(2, data.slideAt(turned, 1010, 5));
        assertEquals(0, data.slideAt(turned, 1020, 5));

        // The strength of a signal
        assertEquals(0, slideshow.indexFor(0));
        assertEquals(2, slideshow.indexFor(2));
        assertEquals(2, slideshow.indexFor(15));
        assertEquals(0, slideshow.indexFor(-5));
    }

    /**
     * The random order only depends on the images, and a signal always chooses the same one
     */
    @Test
    void randomOrderDependsOnTheImages() {
        Slideshow timer = Slideshow.of(Slideshow.Mode.TIMER, 10).withShuffle(true);
        PaintingData data = UPGRADED.withSlides(slides(8), timer);
        // 1. Everyone calculates the same, also after the painting was loaded again or got another look
        PaintingData loaded = PaintingData.load(data.save()).withStyle(PaintingStyle.DEFAULT.withSize(5, 5)).withOwner(new UUID(1, 2), "Alice");
        List<Integer> order = new ArrayList<>();
        for (int time = 0; time < 800; time += 10) {
            order.add(data.slideAt(SlidePosition.START, time, 5));
            assertEquals(order.get(order.size() - 1), loaded.slideAt(SlidePosition.START, time + 9, 5));
        }

        // 2. Other images have another order, this one is also different from the normal order
        PaintingData other = UPGRADED.withSlides(slides(9).subList(1, 9), timer);
        List<Integer> otherOrder = new ArrayList<>();
        List<Integer> normalOrder = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            otherOrder.add(other.slideAt(SlidePosition.START, i * 10L, 5));
            normalOrder.add(i % 8);
        }
        assertFalse(order.equals(otherOrder) || order.equals(normalOrder));

        // 3. Looking for an image always finds the next time it is shown
        for (int index = 0; index < 8; index++) {
            long step = data.slideshow().findStep(index, 5, data.slideSeed());
            assertTrue(step >= 5 && step < 5 + 16);
            assertEquals(index, data.slideshow().indexOf(step, data.slideSeed()));
        }

        // 4. Signals
        PaintingData signal = data.withSlides(data.slides(), timer.withMode(Slideshow.Mode.SIGNAL));
        assertFalse(signal.slideshow().isShuffled());
        for (int i = 0; i < 8; i++) {
            assertEquals(i, signal.slideAt(new SlidePosition(i, 0), 1234, 5));
        }
    }

    /**
     * Another image never changes the size of the painting
     */
    @Test
    void imagesShareTheSamePlace() {
        Artwork wide = slide(0, 400, 200).artwork();
        Artwork high = slide(1, 100, 200).artwork();
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(4, 4).withFrame("");

        // 1. The first image decides about the shape, the others are as big as possible inside of it
        PaintingLayout first = PaintingLayout.of(wide, style);
        assertEquals(new PaintingLayout(4, 2, 4, 2, 0), first);
        assertEquals(first, first.withImage(wide, style));
        assertEquals(new PaintingLayout(4, 2, 1, 2, 0), first.withImage(high, style));
        assertFalse(first.withImage(high, style).isCovered());
        assertEquals(new PaintingLayout(4, 2, 2, 1, 0).withImage(high, style.turned()), first.withImage(wide, style.turned()).withImage(high, style.turned()));

        // 2. The other alignments
        PaintingStyle cropped = style.withAlignment(PaintingStyle.Alignment.CROP);
        assertEquals(new PaintingLayout(4, 4, 4, 8, 0), PaintingLayout.of(wide, cropped).withImage(high, cropped));
        PaintingStyle stretched = style.withAlignment(PaintingStyle.Alignment.STRETCH);
        assertEquals(new PaintingLayout(4, 4, 4, 4, 0), PaintingLayout.of(wide, stretched).withImage(high, stretched));

        // 3. The area for clicks and for other paintings stays the same
        PaintingState state = PaintingState.DEFAULT.withData(UPGRADED.withSlides(List.of(slide(0, 400, 200), slide(1, 100, 200)), Slideshow.of(Slideshow.Mode.TIMER, 1))
                .withStyle(style));
        assertTrue(PaintingShape.of(state, 0, 0, 0).isSame(PaintingShape.of(PaintingState.DEFAULT.withArtwork(wide).withStyle(style), 0, 0, 0)));
    }
}
