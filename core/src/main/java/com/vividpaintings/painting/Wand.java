// `Wand.java`: What the painting wand does and what it remembers, saved as a part of the item
package com.vividpaintings.painting;

import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

/**
 * Describes a wand
 * @param mode       What happens with a painting that is clicked
 * @param copied     The painting that is going to be copied, a blank one if there is none
 * @param frame      The block for new frames, empty if none was chosen
 * @param background The background as in `PaintingStyle`, empty if none was chosen
 */
public record Wand(Mode mode, PaintingData copied, String frame, String background) {
    public static final Wand DEFAULT = new Wand(Mode.COPY, PaintingData.DEFAULT, "", "");

    public static final Schema<Wand> SCHEMA = Schema.<Wand>builder()
            .add("Mode", Type.choice(Mode.class), DEFAULT.mode, Wand::mode)
            .add("Copied", PaintingData.SCHEMA, DEFAULT.copied, Wand::copied)
            .add("Frame", Type.text(PaintingStyle.MAX_ID, PaintingStyle::isFrame), DEFAULT.frame, Wand::frame)
            .add("Background", Type.text(PaintingStyle.MAX_ID, text -> text.isEmpty() || PaintingStyle.isBackground(text)), DEFAULT.background, Wand::background)
            .build(v -> new Wand(v.next(), v.next(), v.next(), v.next()));

    public enum Mode {
        COPY,
        ROTATE,
        MIRROR,
        FRAME,
        BACKGROUND,
        MOVE;

        /**
         * Check whether the player has to choose a block first
         */
        public boolean needsBlock() {
            return this == FRAME || this == BACKGROUND;
        }
    }

    /**
     * Convert it for saving
     */
    public Tree save() {
        return DataFormat.mark(SCHEMA.save(this));
    }

    /**
     * Read a wand, missing or invalid values are replaced by their defaults
     */
    public static Wand load(Tree tree) {
        return SCHEMA.load(DataFormat.upgrade(tree));
    }

    /**
     * Check whether there is something to copy
     */
    public boolean hasCopied() {
        return !copied.artwork().isBlank();
    }

    /**
     * Create a copy that remembers the content of a painting
     */
    public Wand withCopied(PaintingData value) {
        return new Wand(mode, value, frame, background);
    }

    /**
     * Switch to the next mode, everything that was chosen before is kept
     */
    public Wand withNextMode() {
        return new Wand(Mode.values()[(mode.ordinal() + 1) % Mode.values().length], copied, frame, background);
    }

    /**
     * Choose a block
     * @param block The ID of the block
     * @return      the changed wand, or the same one if the mode needs no block
     */
    public Wand withBlock(String block) {
        if (!mode.needsBlock() || !PaintingStyle.isBlock(block)) return this;
        return mode == Mode.FRAME ? new Wand(mode, copied, block, background) : new Wand(mode, copied, frame, block);
    }

    /**
     * Use the wand without pointing at anything
     * @return the changed wand, or the same one if this has no effect in its mode
     */
    public Wand usedInAir() {
        // Forget the painting, so another one can be copied
        if (mode == Mode.COPY) return hasCopied() ? withCopied(PaintingData.DEFAULT) : this;
        if (mode != Mode.BACKGROUND) return this;

        // Go through everything that is not a block
        String next = switch (background) {
            case PaintingStyle.TRANSPARENT -> PaintingStyle.WHITE;
            case PaintingStyle.WHITE -> PaintingStyle.BLACK;
            default -> PaintingStyle.TRANSPARENT;
        };
        return new Wand(mode, copied, frame, next);
    }
}
