// `SlidePlayer.java`: Chooses the image that a painting shows at the moment, and loads the next one in time
package com.vividpaintings.client.render;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.SlidePosition;
import com.vividpaintings.painting.Slideshow;

/**
 * Each painting in the world has its own one. Must only be used on the render thread
 */
public final class SlidePlayer {
    private Slide shown; // What was visible in the last frame, null if nothing was drawn yet
    private long time; // The age of the world
    private SlidePosition position = SlidePosition.START; // What the server told us about the slideshow the last time

    /**
     * Get the image that has to be visible in this frame, has to be called whenever the painting is drawn
     * <br>The previous image stays until something of the next one can be shown, so there is never an empty painting in between
     */
    Slide update(ClientPainting painting) {
        PaintingData data = painting.state().data();
        if (data.slideCount() == 1) {
            shown = null;
            return data.slide(0);
        }

        // 1. Find the image that should be visible now
        Slideshow slideshow = data.slideshow();
        long seed = data.slideSeed();
        long step = stepOf(painting, slideshow);
        Slide wanted = data.slide(slideshow.indexOf(step, seed));
        if (shown == null || !data.slides().contains(shown) || !shown.equals(wanted) && isReady(wanted)) {
            shown = wanted;
        }

        // 2. Load what could follow
        if (slideshow.mode() == Slideshow.Mode.SIGNAL) {
            // The signal can jump to any strength. Only get the files, all images together could need too much video memory
            for (int i = 0; i < data.slideCount(); i++) {
                prepare(data.slide(i), false);
            }
        } else {
            prepare(data.slide(slideshow.indexOf(step + 1, seed)), true);
        }
        return shown;
    }

    /**
     * A helper function to find out how often the image changed until now
     */
    private long stepOf(ClientPainting painting, Slideshow slideshow) {
        // The server corrects the time of the client every second. If the client was too fast, the time goes back a bit.
        // Do not go back to the previous image because of this, unless the page was turned in the meantime
        long now = painting.worldTime();
        boolean corrected = now < time && time - now < Slideshow.MAX_DELAY && painting.slidePosition().equals(position);
        time = corrected ? time : now;
        position = painting.slidePosition();
        return slideshow.stepAt(position, time, painting.fastestSlides());
    }

    /**
     * Get the image that is visible now, for everything that is not drawn in the world
     */
    public Slide visible(ClientPainting painting) {
        PaintingData data = painting.state().data();
        return shown != null && data.slides().contains(shown) ? shown : data.slide(0);
    }

    /**
     * A helper function to check whether at least a coarse version of an image can be drawn, starts to load it if not
     */
    private static boolean isReady(Slide slide) {
        // A muted image is never loaded, the painting is empty instead
        if (MuteList.get().isMuted(slide)) return true;

        // The painting needs this image now, so it is as important as everything else that is visible
        return hasRoot(ClientImages.get().use(slide.artwork()), PaintingPainter.PRIORITY_ROOT);
    }

    /**
     * A helper function to load an image that is not needed yet
     * @param pixels Whether to also move its coarsest version into the video memory, otherwise it only gets the file
     */
    private static void prepare(Slide slide, boolean pixels) {
        if (MuteList.get().isMuted(slide)) return;

        ClientImage image = ClientImages.get().preload(slide.artwork());
        if (pixels) {
            hasRoot(image, PaintingPainter.PRIORITY_PRELOAD);
        }
    }

    /**
     * Helper to check whether the coarsest tile is in the video memory, which covers the whole image
     */
    private static boolean hasRoot(ClientImage image, double priority) {
        if (image.finestLevel() < 0) return false;

        int top = Pyramid.topLevel(image.artwork().width(), image.artwork().height());
        ClientImages images = ClientImages.get();
        return images.tiles().want(image, top, 0, 0, priority, images.frame()).isReady();
    }
}
