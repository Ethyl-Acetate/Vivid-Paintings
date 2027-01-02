// `SlidePlayerTest.java`: Tests that slideshows never show an empty painting, and that they do not slow down anything else
package com.vividpaintings.client.render;

import com.vividpaintings.client.ImageSource;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.TestClient;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlidePlayerTest {
    // The number of images on the server
    private static final int IMAGES = 6;

    @TempDir
    Path directory;

    private TestClient client;
    private List<Slide> slides;

    /**
     * Upload some images and forget them again, as if another player had done it
     */
    @BeforeEach
    void start() throws Exception {
        client = new TestClient(directory, 640, 360);
        List<ImageSource> sources = new ArrayList<>();
        for (int i = 0; i < IMAGES; i++) {
            // Big enough for a preview
            int[] pixels = new int[1200 * 700];
            Arrays.fill(pixels, 0xFF336600 + i);
            Path file = Files.write(directory.resolve("image" + i + ".png"), ImageCodec.encodePng(new PixelBuffer(1200, 700, pixels)));
            sources.add(ImageSource.of(file.toString()));
        }
        UploadMenu upload = new UploadMenu(new TestClient.Painting(Artwork.BLANK), new ImageLimits(8192, 50_000_000, 1 << 26));
        client.open(upload);
        upload.load(sources);
        client.host().find("upload_all").click();
        client.waitFor(() -> client.server().gallery().all().size() == IMAGES && !upload.batch().isRunning());
        client.open(null);
        slides = client.server().gallery().all().stream().sorted(Comparator.comparing(GalleryEntry::name)).map(Slide::of).toList();
        boolean[] done = new boolean[1];
        ClientImages.get().clearCache(size -> done[0] = true);
        client.waitFor(() -> done[0]);
    }

    /**
     * Stop the server
     */
    @AfterEach
    void stop() {
        client.close();
    }

    /**
     * Helper to hang up a slideshow
     */
    private static TestClient.Painting painting(List<Slide> slides, Slideshow.Mode mode, int interval) {
        PaintingData data = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, Slideshow.of(mode, interval));
        return new TestClient.Painting(PaintingState.DEFAULT.withData(data));
    }

    /**
     * Draw a frame
     * @return the number of the visible image
     */
    private int draw(TestClient.Painting painting) {
        Slide slide = painting.slides().update(painting);
        assertEquals(slide, painting.slides().visible(painting));
        // The painter always needs the visible image
        ClientImages.get().use(slide.artwork());
        isReady(slide);
        client.work();
        return painting.state().data().slides().indexOf(slide);
    }

    /**
     * Helper to check whether anything of an image can be drawn
     */
    private static boolean isReady(Slide slide) {
        ClientImages images = ClientImages.get();
        ClientImage image = images.use(slide.artwork());
        int top = Pyramid.topLevel(slide.artwork().width(), slide.artwork().height());
        return image.finestLevel() >= 0 && images.tiles().want(image, top, 0, 0, 0, images.frame()).isReady();
    }

    /**
     * The timer is much faster than the network, so most images have to wait
     */
    @Test
    void paintingIsNeverEmpty() {
        TestClient.Painting painting = painting(slides, Slideshow.Mode.TIMER, 1);
        painting.fastestSlides = 3;
        client.waitFor(() -> draw(painting) == 0 && isReady(slides.get(0)));
        Set<Integer> shown = new HashSet<>();
        client.waitFor(() -> {
            painting.worldTime++;
            int index = draw(painting);
            assertTrue(isReady(slides.get(index)), "Image " + index + " is empty");
            shown.add(index);
            return shown.size() == IMAGES;
        });

        // 1. As soon as everything is loaded, nothing is late anymore
        for (int i = 0; i < 100; i++) {
            painting.worldTime++;
            assertEquals(painting.worldTime / 3 % IMAGES, draw(painting));
        }

        // 2. An image is skipped if it was deleted, unless it is already visible
        painting.worldTime = 3000 * IMAGES;
        assertEquals(0, draw(painting));
        Artwork deleted = slides.get(2).artwork();
        ClientImages.get().gone(deleted.hash());
        ClientImages.get().gone(deleted.preview());
        for (int i = 0; i < 100; i++) {
            painting.worldTime++;
            int expected = (int) (painting.worldTime / 3 % IMAGES);
            assertEquals(expected == 2 ? 1 : expected, draw(painting));
        }
    }

    /**
     * The server corrects the time of the client, this must not be visible
     */
    @Test
    void smallCorrectionsAreIgnored() {
        TestClient.Painting painting = painting(slides, Slideshow.Mode.TIMER, 20);
        client.waitFor(() -> {
            draw(painting);
            return slides.stream().allMatch(SlidePlayerTest::isReady);
        });
        painting.worldTime = 40;
        assertEquals(2, draw(painting));
        painting.worldTime = 39;
        assertEquals(2, draw(painting));
        painting.worldTime = 60;
        assertEquals(3, draw(painting));
        // Another world, or a command
        painting.worldTime = 60_000;
        draw(painting);
        painting.worldTime = 20;
        assertEquals(1, draw(painting));
    }

    /**
     * Images are loaded before they are visible, but everything that is visible goes first
     */
    @Test
    void nextImageIsLoadedInTime() {
        // 1. The next one of a timer
        TestClient.Painting timer = painting(slides.subList(0, 3), Slideshow.Mode.TIMER, 20);
        ClientImages images = ClientImages.get();
        client.waitFor(() -> {
            draw(timer);
            boolean loaded = images.preload(slides.get(1).artwork()).finestLevel() >= 0;
            assertTrue(!loaded || images.use(slides.get(0).artwork()).finestLevel() >= 0);
            return loaded;
        });
        timer.worldTime = 20;
        client.waitFor(() -> draw(timer) == 1);
        assertTrue(images.preload(slides.get(5).artwork()).finestLevel() < 0);

        // 2. All of them if the signal could have any strength
        TestClient.Painting signal = painting(slides, Slideshow.Mode.SIGNAL, 20);
        client.waitFor(() -> {
            draw(signal);
            return slides.stream().allMatch(slide -> images.preload(slide.artwork()).finestLevel() >= 0);
        });
        signal.slide = 5;
        client.waitFor(() -> draw(signal) == 5);
        // There are less images than the server thinks for a moment
        signal.slide = 15;
        assertEquals(5, draw(signal));
        signal.slide = -3;
        client.waitFor(() -> draw(signal) == 0);
    }

    /**
     * Muted images are never loaded, and the previous image must not stay instead of them
     */
    @Test
    void mutedImagesAreNotLoaded() {
        MuteList list = MuteList.get();
        List<Slide> mixed = new ArrayList<>(slides.subList(0, 3));
        UUID bob = new UUID(3, 4);
        mixed.set(1, new Slide(slides.get(1).artwork(), bob, "Bob", ""));
        list.setUploader(bob, "Bob", true);
        TestClient.Painting painting = painting(mixed, Slideshow.Mode.PULSE, 20);
        client.waitFor(() -> draw(painting) == 0 && isReady(mixed.get(0)));
        painting.slide = 1;
        assertEquals(mixed.get(1), painting.slides().update(painting));
        for (int i = 0; i < 20; i++) {
            painting.slides().update(painting);
            client.work();
        }
        assertTrue(ClientImages.get().preload(mixed.get(1).artwork()).finestLevel() < 0);
        assertFalse(ClientImages.get().preload(mixed.get(2).artwork()).finestLevel() < 0);
        list.setUploader(bob, "Bob", false);
    }

    /**
     * Changing the images takes effect right away
     */
    @Test
    void removedImagesDisappear() {
        TestClient.Painting painting = painting(slides, Slideshow.Mode.PULSE, 20);
        painting.slide = 1;
        client.waitFor(() -> draw(painting) == 1 && isReady(slides.get(1)));
        painting.place(painting.block(), painting.state().withData(painting.state().data().withSlides(slides.subList(3, 5), Slideshow.of(Slideshow.Mode.PULSE, 20))));
        assertEquals(slides.get(3), painting.slides().visible(painting));
        assertEquals(slides.get(4), painting.slides().update(painting));
        painting.place(painting.block(), painting.state().withData(painting.state().data().withSlides(slides.subList(5, 6), Slideshow.of(Slideshow.Mode.PULSE, 20))));
        assertEquals(slides.get(5), painting.slides().update(painting));
    }
}
