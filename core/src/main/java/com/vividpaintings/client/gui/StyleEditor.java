// `StyleEditor.java`: Sends changes of a painting to the server and remembers what became of them,
// shared by everything that changes the same painting
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;

import java.util.Optional;
import java.util.UUID;

public final class StyleEditor {
    // Ticks between two changes that are sent, a slider creates many more while it is moved
    private static final int SEND_INTERVAL = 2;

    // The number of the last change, the answer of the server contains it
    private static int lastId;

    private final ClientPainting painting;
    private Artwork artwork;
    private PaintingStyle style; // What the player wants, its offset is the last one they chose on their own

    // All offsets start at this block. The server can choose another one with each change
    private GridPos block;

    // Where the painting really is. The server can move it to find enough space.
    // This is not stored in `style`, so the painting comes back when it gets smaller again
    private int offsetX;
    private int offsetY;

    private boolean unsent;
    private boolean exact; // Whether the last change was only a movement
    private int sendTimer;

    public StyleEditor(ClientPainting painting) {
        this.painting = painting;
        this.artwork = painting.state().artwork();
        this.style = painting.state().style();
        this.block = painting.block();
        this.offsetX = style.offsetX();
        this.offsetY = style.offsetY();
    }

    ClientPainting painting() {
        return painting;
    }

    Artwork artwork() {
        return artwork;
    }

    public PaintingStyle style() {
        return style;
    }

    /**
     * Get the block that the offset of the style starts at
     */
    public GridPos block() {
        return block;
    }

    /**
     * Get the steps to the right from the closest position where the painting lines up with the blocks
     */
    int stepsX() {
        return stepsFromGrid(offsetX);
    }

    int stepsY() {
        return stepsFromGrid(offsetY);
    }

    /**
     * Helper to get the distance to the closest multiple of a whole block
     */
    private static int stepsFromGrid(int offset) {
        int half = PaintingStyle.STEPS / 2;
        return half - Math.floorMod(half - offset, PaintingStyle.STEPS);
    }

    /**
     * Show a picture of the gallery
     * @param sizeChosen Whether the player has just chosen the size of this picture, otherwise it is only a suggestion
     */
    void use(GalleryEntry entry, boolean sizeChosen) {
        // Nothing has to change if the painting already shows this image, its size was chosen for this wall
        boolean sameImage = entry.artwork().hash().equals(artwork.hash());
        // If the player chose a shape that is independent of the image, the next image gets the same one
        boolean fitsImage = artwork.isBlank() || style.alignment() == PaintingStyle.Alignment.FIT;
        if (fitsImage && (sizeChosen || !sameImage)) {
            // The size was suggested by the uploader, who does not know about the rotation
            style = style.isSideways() ? style.withSize(entry.height(), entry.width()) : style.withSize(entry.width(), entry.height());
        }
        artwork = entry.artwork();
        exact = false;
        send(Optional.of(entry.id()));
    }

    /**
     * Change the look, if there is not enough space the server moves the painting a bit
     */
    void apply(PaintingStyle newStyle) {
        style = newStyle;
        exact = false;
        unsent = true;
        sendLater();
    }

    /**
     * Move the painting along the wall
     * @param x Steps to the right
     * @param y Steps to the top
     */
    void move(int x, int y) {
        offsetX += x;
        offsetY += y;
        style = style.withOffset(offsetX, offsetY);
        exact = true;
        unsent = true;
        sendLater();
    }

    /**
     * Move the painting to the closest free place
     * @param x The new offset in steps to the right, starting at `block`
     * @param y The same to the top
     */
    public void dragTo(int x, int y) {
        int max = PaintingStyle.MAX_OFFSET;
        apply(style.withOffset(Math.clamp(x, -max, max), Math.clamp(y, -max, max)));
    }

    /**
     * A helper function to send the newest style, unless the last one was sent just before
     */
    private void sendLater() {
        if (unsent && sendTimer <= 0) {
            send(Optional.empty());
        }
    }

    private void send(Optional<UUID> entry) {
        unsent = false;
        sendTimer = SEND_INTERVAL;
        // Must not be negative
        lastId = lastId + 1 & Integer.MAX_VALUE;
        PaintingClient.send(new Packets.EditPainting(lastId, painting.entityId(), block, entry, style, exact));
    }

    /**
     * Has to be called 20 times per second
     */
    public void tick() {
        if (sendTimer > 0) {
            sendTimer--;
        }
        sendLater();
    }

    /**
     * Send the last change right away, has to be called before the editor is not used anymore
     */
    public void finish() {
        sendTimer = 0;
        sendLater();
    }

    /**
     * Handle the answer of the server
     * @return true if the painting does not look like the player wanted it to
     */
    public boolean receive(Packets.PaintingEdited result) {
        // The player already changed something else, so there will be another answer
        if (unsent || result.id() != lastId) return false;

        // 1. The painting can hang on another block now, this does not change where the player wanted it to be
        PaintingState state = painting.state();
        int blocksX = (int) result.block().distanceTo(block, state.right());
        int blocksY = (int) result.block().distanceTo(block, state.top());
        style = style.withOffset(style.offsetX() + blocksX * PaintingStyle.STEPS, style.offsetY() + blocksY * PaintingStyle.STEPS);
        block = result.block();

        // 2. Compare the rest
        offsetX = result.style().offsetX();
        offsetY = result.style().offsetY();
        boolean accepted = result.artwork().equals(artwork) && result.style().equals(style.withOffset(offsetX, offsetY));
        if (!accepted || exact) {
            artwork = result.artwork();
            style = result.style();
        }
        return !accepted;
    }
}
