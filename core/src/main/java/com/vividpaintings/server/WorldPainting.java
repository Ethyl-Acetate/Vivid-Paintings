// `WorldPainting.java`: A painting in the world that a player wants to interact with
package com.vividpaintings.server;

import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;

import java.util.List;

public interface WorldPainting {
    PaintingState state();

    /**
     * Get the block in front of the one it hangs on
     */
    GridPos block();

    /**
     * Change the painting
     * @param block The block in front of the one it hangs on from now on
     */
    void place(GridPos block, PaintingState state);

    /**
     * Check whether a painting can hang on a block, without loading parts of the world for that
     */
    boolean isWall(GridPos block);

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
     * Check whether the painting would still be close enough to the player at another place
     */
    boolean isReachable(PaintingShape shape);

    /**
     * Check whether the player may also change it at another place, by the rules of Minecraft and of all other mods.
     * Otherwise paintings could be moved into the land of someone else
     */
    boolean isAllowedAt(GridPos block, PaintingState state);

    /**
     * Let the player attack the painting, only needed if Minecraft ignores attacks because the center is too far away
     */
    default void attack() {
    }
}
