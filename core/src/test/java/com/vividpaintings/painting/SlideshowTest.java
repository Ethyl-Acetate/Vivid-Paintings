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
        return new Slide(new Artwork(Hash.of(new byte[number + 1]), "", width, height, false), new UUID(5, number), "Player" + number);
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
        PaintingData data = UPGRADED.withSlides(slides, Slideshow.Mode.SIGNAL, 30);
        assertEquals(4, data.slideCount());
        assertEquals(slides, data.slides());
        assertEquals(slides.get(0).artwork(), data.artwork());
        assertEquals("Player0", data.uploaderName());

        // 1. Without the upgrade only the first image is left
        PaintingData normal = PaintingData.DEFAULT.withSlides(slides, Slideshow.Mode.SIGNAL, 30);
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
        PaintingData data = UPGRADED.withSlides(slides(Slideshow.MAX_SLIDES), Slideshow.Mode.PULSE, 30).withOwner(new UUID(1, 2), "Alice");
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
        assertEquals(slides.subList(0, Slideshow.MAX_SLIDES), UPGRADED.withSlides(slides, Slideshow.Mode.TIMER, 1).slides());
        slides.set(1, new Slide(Artwork.BLANK, Slide.NOBODY, ""));
        assertEquals(slides.get(2), UPGRADED.withSlides(slides, Slideshow.Mode.TIMER, 1).slide(1));

        PaintingData data = UPGRADED.withSlides(slides(3), Slideshow.Mode.TIMER, 1);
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
        Slideshow slideshow = new Slideshow(slides(2), Slideshow.Mode.TIMER, 10);
        assertEquals(3, slideshow.count());
        for (int time = 0; time < 100; time++) {
            assertEquals(time / 10 % 3, slideshow.indexAt(time, 5));
            assertEquals(time / 25 % 3, slideshow.indexAt(time, 25));
        }
        assertEquals(2, slideshow.indexAt(-1, 5));
        assertTrue(slideshow.indexAt(Long.MAX_VALUE, 1) < 3);

        // The strength of a signal
        assertEquals(0, slideshow.indexFor(0));
        assertEquals(2, slideshow.indexFor(2));
        assertEquals(2, slideshow.indexFor(15));
        assertEquals(0, slideshow.indexFor(-5));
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
        PaintingState state = PaintingState.DEFAULT.withData(UPGRADED.withSlides(List.of(slide(0, 400, 200), slide(1, 100, 200)), Slideshow.Mode.TIMER, 1)
                .withStyle(style));
        assertTrue(PaintingShape.of(state, 0, 0, 0).isSame(PaintingShape.of(PaintingState.DEFAULT.withArtwork(wide).withStyle(style), 0, 0, 0)));
    }
}
