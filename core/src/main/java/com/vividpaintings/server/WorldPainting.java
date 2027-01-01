// `WorldPainting.java`: A painting in the world that a player wants to interact with
package com.vividpaintings.server;

import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;

import java.util.List;

public interface WorldPainting {
    PaintingState state();

    void setState(PaintingState state);

    /**
     * Get the place the painting would take up with another state
     */
    PaintingShape shapeOf(PaintingState state);

    /**
     * Get all other paintings that look to the same side and are at least partly within an area
     */
    List<PaintingShape> neighbors(PaintingShape area);

    /**
     * Check whether the player is close enough and allowed to build here by the rules of Minecraft
     */
    boolean isEditable();

    /**
     * Ask all other mods whether the player may interact with the painting, the same way as if the player clicked on it.
     * This is how mods that protect land can prevent changes
     */
    boolean isAllowedByOtherMods();

    /**
     * Let the player attack the painting, only needed if Minecraft ignores attacks because the center is too far away
     */
    default void attack() {
    }
}
