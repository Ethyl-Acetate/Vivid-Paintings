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

    /**
     * What a mode is for, the menu shows each group in its own column
     */
    public enum Group {
        CONTENT,
        LOOK,
        PLACE
    }

    /**
     * The menu and the mouse wheel use the same order
     */
    public enum Mode {
        COPY(Group.CONTENT), // Copies the images together with the style
        COPY_STYLE(Group.CONTENT),
        EDIT(Group.CONTENT), // Opens the menu of the painting, as a click with an empty hand can have another meaning
        LOCK(Group.CONTENT), // Locks the painting or unlocks it
        ROTATE(Group.LOOK),
        MIRROR(Group.LOOK),
        FRAME(Group.LOOK),
        BACKGROUND(Group.LOOK),
        MOVE(Group.PLACE),
        SCALE(Group.PLACE);

        private final Group group;

        Mode(Group group) {
            this.group = group;
        }

        public Group group() {
            return group;
        }

        /**
         * Check whether the player has to choose a block first
         */
        public boolean needsBlock() {
            return this == FRAME || this == BACKGROUND;
        }

        /**
         * Check whether the wand has to remember another painting first
         */
        public boolean copies() {
            return this == COPY || this == COPY_STYLE;
        }

        /**
         * Check whether the player has to hold the button and to look somewhere else
         */
        public boolean drags() {
            return this == MOVE || this == SCALE;
        }

        /**
         * Get another mode, the last one is followed by the first one
         * @param distance How many modes to go forward, negative to go back
         */
        public Mode next(int distance) {
            return values()[Math.floorMod(ordinal() + distance, values().length)];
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
     * Switch to another mode, everything that was chosen before is kept
     */
    public Wand withMode(Mode value) {
        return new Wand(value, copied, frame, background);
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
        if (mode.copies()) return hasCopied() ? withCopied(PaintingData.DEFAULT) : this;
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
