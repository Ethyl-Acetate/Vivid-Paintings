// `Surroundings.java`: What a painting needs to know about the world to find a place, used by the server and by the client
package com.vividpaintings.painting;

import java.util.List;

public interface Surroundings {
    PaintingState state();

    /**
     * Get the block in front of the one it hangs on
     */
    GridPos block();

    /**
     * Check whether a painting can hang on a block, without loading parts of the world for that
     */
    boolean isWall(GridPos block);

    /**
     * Get all other paintings that look to the same side and are at least partly within an area
     */
    List<PaintingShape> neighbors(PaintingShape area);
}
