// `StyleEditor.java`: Sends changes of a painting to the server and remembers what became of them,
// shared by all menus that change the same painting
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;

import java.util.Optional;
import java.util.UUID;

final class StyleEditor {
    // Ticks between two changes that are sent, a slider creates many more while it is moved
    private static final int SEND_INTERVAL = 2;

    // The number of the last change, the answer of the server contains it
    private static int lastId;

    private final ClientPainting painting;
    private Artwork artwork;
    private PaintingStyle style; // What the player wants, its offset is the last one they chose on their own

    // Where the painting really is. The server can move it to find enough space.
    // This is not stored in `style`, so the painting comes back when it gets smaller again
    private int offsetX;
    private int offsetY;

    private boolean unsent;
    private boolean exact; // Whether the last change was only a movement
    private int sendTimer;

    StyleEditor(ClientPainting painting) {
        this.painting = painting;
        this.artwork = painting.state().artwork();
        this.style = painting.state().style();
        this.offsetX = style.offsetX();
        this.offsetY = style.offsetY();
    }

    ClientPainting painting() {
        return painting;
    }

    Artwork artwork() {
        return artwork;
    }

    PaintingStyle style() {
        return style;
    }

    int offsetX() {
        return offsetX;
    }

    int offsetY() {
        return offsetY;
    }

    /**
     * Show a picture of the gallery
     */
    void use(GalleryEntry entry) {
        // If the player chose a shape that is independent of the image, the next image gets the same one
        if (artwork.isBlank() || style.alignment() == PaintingStyle.Alignment.FIT) {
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
        style = moved(x, y);
        offsetX = style.offsetX();
        offsetY = style.offsetY();
        exact = true;
        unsent = true;
        sendLater();
    }

    /**
     * Check whether the painting can be moved that far without losing the block it hangs on
     */
    boolean canMove(int x, int y) {
        PaintingStyle moved = moved(x, y);
        return moved.offsetX() == offsetX + x && moved.offsetY() == offsetY + y;
    }

    /**
     * A helper function to calculate the style after a movement, which stops when the painting would lose its block
     */
    private PaintingStyle moved(int x, int y) {
        PaintingState state = painting.state();
        return state.withData(state.data().withArtwork(artwork).withStyle(style.withOffset(offsetX + x, offsetY + y))).style();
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
        PaintingClient.send(new Packets.EditPainting(lastId, painting.entityId(), entry, style, exact));
    }

    /**
     * Has to be called 20 times per second
     */
    void tick() {
        if (sendTimer > 0) {
            sendTimer--;
        }
        sendLater();
    }

    /**
     * Send the last change right away, has to be called before the menu disappears
     */
    void finish() {
        sendTimer = 0;
        sendLater();
    }

    /**
     * Handle the answer of the server
     * @return true if the painting does not look like the player wanted it to
     */
    boolean receive(Packets.PaintingEdited result) {
        // The player already changed something else, so there will be another answer
        if (unsent || result.id() != lastId) return false;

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
