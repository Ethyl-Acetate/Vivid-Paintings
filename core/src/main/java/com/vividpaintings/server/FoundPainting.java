// `FoundPainting.java`: A painting somewhere in the loaded parts of the worlds
package com.vividpaintings.server;

import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingData;

/**
 * Describes where a painting is
 * @param world The ID of the dimension
 * @param block The block in front of the one it hangs on
 */
public record FoundPainting(String world, GridPos block, PaintingData data) {
}
