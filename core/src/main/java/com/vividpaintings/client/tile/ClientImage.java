// `ClientImage.java`: An image that is currently in use on this computer, and what is available of it
package com.vividpaintings.client.tile;

import com.vividpaintings.image.Pyramid;
import com.vividpaintings.image.TileFile;
import com.vividpaintings.painting.Artwork;

import java.util.HashMap;
import java.util.Map;

public final class ClientImage {
    enum State {
        NONE,
        LOADING, // Downloading, or being cut into tiles
        READY,
        MISSING // It does not exist or is damaged
    }

    final Artwork artwork;
    final Map<Long, Tile> tiles = new HashMap<>();

    // The preview contains the coarse levels, small images consist only of the original instead
    State previewState = State.NONE;
    State originalState = State.NONE;
    TileFile preview;
    TileFile original;

    long lastUsed; // The last frame it was needed
    long lastPreloaded; // The last frame it was expected to be needed soon
    double distance = Double.MAX_VALUE; // How far away the closest painting that needs the original is
    boolean checked; // Whether the server was asked if the image still exists
    long retryAt = Long.MAX_VALUE; // When to ask the server again if it is missing, in milliseconds
    volatile boolean closed;

    ClientImage(Artwork artwork) {
        this.artwork = artwork;
    }

    public Artwork artwork() {
        return artwork;
    }

    /**
     * Check whether the image can not be shown at all
     */
    public boolean isMissing() {
        return (artwork.hasPreview() ? previewState : originalState) == State.MISSING;
    }

    /**
     * Check whether the original can not be shown, the preview could still be visible
     */
    public boolean isOriginalMissing() {
        return originalState == State.MISSING;
    }

    /**
     * Get the finest level that can be shown now
     * @return the level, -1 if nothing is available yet
     */
    public int finestLevel() {
        if (original != null) return 0;
        return preview != null ? Pyramid.previewLevel(artwork.width(), artwork.height()) : -1;
    }

    /**
     * Get the file that contains a level
     * @return the file, null if it is not available yet
     */
    TileFile fileFor(int level) {
        if (preview != null && level >= preview.firstLevel()) return preview;
        return original != null && level <= original.lastLevel() ? original : null;
    }
}
