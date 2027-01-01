// `ClientPainting.java`: A painting in the world as the client sees it
package com.vividpaintings.client;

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
     * Check whether blocks were placed in front of the painting
     */
    Obstruction obstruction();
}
