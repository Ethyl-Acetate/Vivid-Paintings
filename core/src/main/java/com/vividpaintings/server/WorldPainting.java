// `WorldPainting.java`: A painting in the world that a player or a command wants to change
package com.vividpaintings.server;

import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.Surroundings;

/**
 * A command belongs to no player, so it does not have to ask whether a player could reach the painting
 */
public interface WorldPainting extends Surroundings {
    /**
     * Change the painting
     * @param block The block in front of the one it hangs on from now on
     */
    void place(GridPos block, PaintingState state);

    /**
     * Show a certain image of a slideshow
     * @param index The number of the image, starting at 0
     * @return      the name of the error, null if it worked
     */
    String showPage(int index);

    /**
     * Check whether the player is close enough and allowed to build here by the rules of Minecraft
     */
    default boolean isEditable() {
        return true;
    }

    /**
     * Ask all other mods whether the player may interact with the painting, the same way as if the player clicked on it.
     * This is how mods that protect land can prevent changes
     */
    default boolean isAllowedByOtherMods() {
        return true;
    }

    /**
     * Check whether the painting would still be close enough to the player at another place
     */
    default boolean isReachable(PaintingShape shape) {
        return true;
    }

    /**
     * Check whether the player may also change it at another place, by the rules of Minecraft and of all other mods.
     * Otherwise paintings could be moved into the land of someone else
     */
    default boolean isAllowedAt(GridPos block, PaintingState state) {
        return true;
    }

    /**
     * Let the player attack the painting, only needed if Minecraft ignores attacks because the center is too far away
     */
    default void attack() {
    }
}
