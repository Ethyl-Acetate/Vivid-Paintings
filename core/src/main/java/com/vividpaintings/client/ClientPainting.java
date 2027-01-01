// `ClientPainting.java`: A painting in the world as the client sees it
package com.vividpaintings.client;

import com.vividpaintings.painting.PaintingState;

public interface ClientPainting {
    /**
     * Get the ID of the entity
     */
    int entityId();

    boolean isGone();

    PaintingState state();
}
