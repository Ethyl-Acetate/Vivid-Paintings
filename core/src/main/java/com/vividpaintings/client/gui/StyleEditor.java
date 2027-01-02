// `StyleEditor.java`: Sends changes of a painting to the server and remembers what became of them,
// shared by everything that changes the same painting
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class StyleEditor {
    // Ticks between two changes that are sent, a slider creates many more while it is moved
    private static final int SEND_INTERVAL = 2;

    // The number of the last change, the answer of the server contains it
    private static int lastId;

    private final ClientPainting painting;
    private PaintingData data; // The images the player wants, its style is not used
    private PaintingStyle style; // What the player wants, its offset is the last one they chose on their own

    // All offsets start at this block. The server can choose another one with each change
    private GridPos block;

    // Where the painting really is. The server can move it to find enough space.
    // This is not stored in `style`, so the painting comes back when it gets smaller again
    private int offsetX;
    private int offsetY;

    // The gallery entries of images that were added here, the server does not know them before. The key is the hash of the image
    private final Map<String, UUID> added = new HashMap<>();

    private boolean unsent;
    private boolean unsentSlides; // The same for the slideshow, which has its own packet
    private boolean exact; // Whether the last change was only a movement
    private int sendTimer;

    public StyleEditor(ClientPainting painting) {
        this.painting = painting;
        this.data = painting.state().data();
        this.style = painting.state().style();
        this.block = painting.block();
        this.offsetX = style.offsetX();
        this.offsetY = style.offsetY();
    }

    ClientPainting painting() {
        return painting;
    }

    Artwork artwork() {
        return data.artwork();
    }

    /**
     * Get all images of the painting, the first one decides about its shape
     */
    List<Slide> slides() {
        return data.slides();
    }

    Slideshow slideshow() {
        return data.slideshow();
    }

    /**
     * Check whether there is no space for another image
     */
    boolean isFull() {
        return data.slideCount() >= Slideshow.MAX_SLIDES;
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
        Artwork artwork = data.artwork();
        // Nothing has to change if the painting already shows this image, its size was chosen for this wall
        boolean sameImage = entry.artwork().hash().equals(artwork.hash());
        // If the player chose a shape that is independent of the image, the next image gets the same one
        boolean fitsImage = artwork.isBlank() || style.alignment() == PaintingStyle.Alignment.FIT;
        if (fitsImage && (sizeChosen || !sameImage)) {
            // The size was suggested by the uploader, who does not know about the rotation
            style = style.isSideways() ? style.withSize(entry.height(), entry.width()) : style.withSize(entry.width(), entry.height());
        }
        data = data.withPicture(entry);
        exact = false;
        send(Optional.of(entry.id()));
    }

    /**
     * Add a picture of the gallery behind all other images
     */
    void addSlide(GalleryEntry entry) {
        if (isFull()) return;

        added.put(entry.artwork().hash(), entry.id());
        List<Slide> slides = data.slides();
        slides.add(Slide.of(entry));
        setSlides(slides, data.slideshow());
    }

    /**
     * Change the images or when to switch between them
     * @param settings Its own images are ignored
     */
    void setSlides(List<Slide> slides, Slideshow settings) {
        data = data.withSlides(slides, settings);
        unsentSlides = true;
        sendLater();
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
     * Change the size while an edge of the painting is dragged, see `dragTo`
     */
    public void scaleTo(int width, int height, int x, int y) {
        style = style.withSize(width, height);
        dragTo(x, y);
    }

    /**
     * Lock the painting, after this it can not be changed anymore
     */
    void lock() {
        // The server would reject everything that arrives later
        finish();
        PaintingClient.send(new Packets.LockPainting(painting.entityId()));
    }

    /**
     * A helper function to send everything that changed, unless the last change was sent just before
     */
    private void sendLater() {
        if (sendTimer > 0) return;

        if (unsentSlides) {
            sendSlides();
        }
        if (unsent) {
            send(Optional.empty());
        }
    }

    /**
     * Helper to get the number of the next change
     */
    private static int nextId() {
        // Must not be negative
        lastId = lastId + 1 & Integer.MAX_VALUE;
        return lastId;
    }

    /**
     * A helper function to send the slideshow
     */
    private void sendSlides() {
        unsentSlides = false;
        sendTimer = SEND_INTERVAL;
        List<Packets.SlideChoice> choices = data.slides().stream().map(Slide::artwork)
                .map(artwork -> new Packets.SlideChoice(artwork.hash(), Optional.ofNullable(added.get(artwork.hash())))).toList();
        PaintingClient.send(new Packets.EditSlides(nextId(), painting.entityId(), choices, data.slideshow().withOthers(Collections.emptyList())));
    }

    private void send(Optional<UUID> entry) {
        unsent = false;
        sendTimer = SEND_INTERVAL;
        PaintingClient.send(new Packets.EditPainting(nextId(), painting.entityId(), block, entry, style, exact));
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
        if (unsent || unsentSlides || result.id() != lastId) return false;

        // 1. The painting can hang on another block now, this does not change where the player wanted it to be
        PaintingState state = painting.state();
        int blocksX = (int) result.block().distanceTo(block, state.right());
        int blocksY = (int) result.block().distanceTo(block, state.top());
        style = style.withOffset(style.offsetX() + blocksX * PaintingStyle.STEPS, style.offsetY() + blocksY * PaintingStyle.STEPS);
        block = result.block();

        // 2. Compare the rest
        PaintingStyle real = result.data().style();
        offsetX = real.offsetX();
        offsetY = real.offsetY();
        boolean accepted = result.data().artwork().equals(data.artwork()) && result.data().slideshow().equals(data.slideshow()) &&
                           real.equals(style.withOffset(offsetX, offsetY));
        if (!accepted || exact) {
            data = result.data();
            style = real;
        }
        return !accepted;
    }
}
