// `PictureStyleTest.java`: Tests the visible part of an image and its colors
package com.vividpaintings.painting;

import com.vividpaintings.data.ByteReader;
import com.vividpaintings.data.ByteWriter;
import com.vividpaintings.image.Hash;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PictureStyleTest {
    // Two blocks wide for each block of its height
    private static final Artwork WIDE = new Artwork(Hash.of(new byte[1]), "", 400, 200, false);

    private static final PaintingStyle CROPPED = PaintingStyle.DEFAULT.withSize(2, 2).withFrame("").withAlignment(PaintingStyle.Alignment.CROP);

    /**
     * Helper to check which part of the image is visible
     * @param expected The left, upper, right and lower edge as a part of the image
     */
    private static void assertVisible(PaintingStyle style, double... expected) {
        PaintingLayout layout = PaintingLayout.of(WIDE, style);
        assertEquals(style.width(), layout.width());
        // The center of the painting, and then its edges
        double x = 0.5 - layout.imageX() / layout.imageWidth();
        double y = 0.5 + layout.imageY() / layout.imageHeight();
        double halfWidth = layout.width() / layout.imageWidth() / 2;
        double halfHeight = layout.height() / layout.imageHeight() / 2;
        double[] actual = {x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight};
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], actual[i], 1e-3);
        }
    }

    /**
     * The window moves and zooms, but it never leaves the image
     */
    @Test
    void windowStaysInsideOfTheImage() {
        // 1. The center is the default, as in older versions
        assertEquals(CropWindow.DEFAULT, CROPPED.window());
        assertVisible(CROPPED, 0.25, 0, 0.75, 1);

        // 2. Only the longer side can be moved
        assertVisible(CROPPED.withWindow(CropWindow.DEFAULT.withCenter(0.3, 0.9)), 0.05, 0, 0.55, 1);
        assertVisible(CROPPED.withWindow(CropWindow.DEFAULT.withCenter(0, 0)), 0, 0, 0.5, 1);
        assertVisible(CROPPED.withWindow(CropWindow.DEFAULT.withCenter(7, 7)), 0.5, 0, 1, 1);

        // 3. Both of them while it is zoomed in
        CropWindow zoomed = CropWindow.DEFAULT.withZoom(200);
        assertVisible(CROPPED.withWindow(zoomed), 0.375, 0.25, 0.625, 0.75);
        assertVisible(CROPPED.withWindow(zoomed.withCenter(1, 0.3)), 0.75, 0.05, 1, 0.55);
        assertEquals(CropWindow.MIN_ZOOM, zoomed.withZoom(5).zoom());
        assertEquals(CropWindow.MAX_ZOOM, zoomed.withZoom(5000).zoom());

        // 4. Other alignments ignore it
        for (PaintingStyle.Alignment alignment : PaintingStyle.Alignment.values()) {
            PaintingStyle style = CROPPED.withAlignment(alignment);
            boolean same = PaintingLayout.of(WIDE, style).equals(PaintingLayout.of(WIDE, style.withWindow(zoomed.withCenter(1, 0.3))));
            assertEquals(alignment != PaintingStyle.Alignment.CROP, same);
        }
    }

    /**
     * The same part of the image stays visible when it is turned
     */
    @Test
    void windowTurnsWithTheImage() {
        CropWindow window = CropWindow.DEFAULT.withZoom(150).withCenter(0.4, 0.45);
        for (int rotation = 0; rotation < 4; rotation++) {
            for (PaintingStyle.Mirroring mirror : PaintingStyle.Mirroring.values()) {
                PaintingStyle style = CROPPED.withRotation(rotation).withMirror(mirror).withWindow(window);
                PaintingLayout layout = PaintingLayout.of(WIDE, style);
                assertEquals(window, layout.windowOf(style), "Rotation " + rotation + ", mirror " + mirror);
                // Otherwise there would be an empty space
                assertTrue(layout.isCovered());
                double[] center = style.toWall(0.4, 0.45);
                assertEquals((0.5 - center[0]) * layout.imageWidth(), layout.imageX(), 1e-6);
                assertEquals((center[1] - 0.5) * layout.imageHeight(), layout.imageY(), 1e-6);
            }
        }

        // A position that is too far away is corrected
        PaintingStyle outside = CROPPED.withWindow(CropWindow.DEFAULT.withCenter(0, 0));
        assertEquals(CropWindow.DEFAULT.withCenter(0.25, 0.5), PaintingLayout.of(WIDE, outside).windowOf(outside));
    }

    /**
     * All three values end up in a single color
     */
    @Test
    void coloringIsOneColor() {
        assertEquals(0xFFFFFFFF, Coloring.DEFAULT.color());
        assertFalse(Coloring.DEFAULT.isTranslucent());
        assertEquals(0xFF000000, Coloring.DEFAULT.withBrightness(0).color());
        assertEquals(0xFF804020, Coloring.DEFAULT.withTint(0x804020).color());
        assertEquals(0xFF402010, Coloring.DEFAULT.withTint(0x804020).withBrightness(50).color());
        assertEquals(0x80FFFFFF, Coloring.DEFAULT.withOpacity(50).color());
        assertTrue(Coloring.DEFAULT.withOpacity(99).isTranslucent());

        // Colors as text
        assertEquals(0x1234AB, Coloring.parseTint(" #1234aB "));
        assertEquals(0, Coloring.parseTint("000000"));
        for (String invalid : new String[]{"", "#", "#12345", "1234567", "-12345", "red", "##123456"}) {
            assertEquals(-1, Coloring.parseTint(invalid));
        }
        for (Dye dye : Dye.values()) {
            assertEquals(dye.color(), Coloring.parseTint(Coloring.formatTint(dye.color())));
        }

        // All colors of the game except white
        Set<Integer> colors = new HashSet<>();
        for (Dye dye : Dye.values()) {
            colors.add(dye.color());
        }
        assertEquals(15, colors.size());
    }

    /**
     * Everything is saved and sent, and older paintings look as before
     */
    @Test
    void newSettingsAreSaved() throws IOException {
        PaintingStyle style = CROPPED.withWindow(new CropWindow(1, 10000, 333)).withColoring(new Coloring(1, 2, 10));
        PaintingData data = PaintingData.DEFAULT.withArtwork(WIDE).withStyle(style).withLocked(true);
        assertEquals(data, PaintingData.load(data.save()));
        ByteWriter out = new ByteWriter();
        PaintingData.SCHEMA.write(out, data);
        ByteReader in = new ByteReader(out.toBytes());
        assertEquals(data, PaintingData.SCHEMA.read(in));
        in.finish();

        // Paintings of the last version do not contain any of these names
        PaintingData old = PaintingData.load(PaintingData.DEFAULT.withArtwork(WIDE).save());
        assertEquals(CropWindow.DEFAULT, old.style().window());
        assertEquals(Coloring.DEFAULT, old.style().coloring());
        assertFalse(old.locked());
        assertFalse(old.slideshow().shuffle());
        assertTrue(old.slideshow().clickable());
    }
}
