// `ClientPainting.java`: A painting in the world as the client sees it
package com.vividpaintings.client;

import com.vividpaintings.client.render.SlidePlayer;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingState;

public interface ClientPainting {
    /**
     * Get the ID of the entity
     */
    int entityId();

    boolean isGone();

    PaintingState state();

    /**
     * Get the block in front of the one it hangs on
     */
    GridPos block();

    /**
     * Check whether blocks were placed in front of the painting
     */
    Obstruction obstruction();

    /**
     * Get what remembers the visible image of a slideshow, it always has to be the same object for the same painting
     */
    SlidePlayer slides();

    /**
     * Get the number of the image that the server chose, starting at 0. Only used if the slideshow is controlled by redstone
     */
    int slide();

    /**
     * Get the shortest time between two images of a slideshow that the server allows, in ticks
     */
    int fastestSlides();

    /**
     * Get the age of the world in ticks. It must not depend on the time of day, which can be stopped
     */
    long worldTime();
}
