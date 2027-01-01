// `PaintingState.java`: Everything that is saved for a painting on a wall, floor or ceiling
package com.vividpaintings.painting;

import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

/**
 * The position is not part of it, as Minecraft saves the block itself
 * @param data   The content, which also stays the same as an item
 * @param facing The side of the block it hangs on, so the direction it looks to
 * @param lying  Where its top points to if it lies on the floor or hangs on the ceiling, always horizontal
 */
public record PaintingState(PaintingData data, Side facing, Side lying) {
    // The name of our part of the data Minecraft saves for the entity
    public static final String KEY = "VividPainting";

    public static final PaintingState DEFAULT = new PaintingState(PaintingData.DEFAULT, Side.NORTH, Side.NORTH);

    private static final Schema<PaintingState> SCHEMA = Schema.<PaintingState>builder()
            .add("Data", PaintingData.SCHEMA, DEFAULT.data, PaintingState::data)
            .add("Facing", Type.choice(Side.class), DEFAULT.facing, PaintingState::facing)
            .add("Top", Type.choice(Side.class), DEFAULT.lying, PaintingState::lying)
            .build(v -> new PaintingState(v.next(), v.next(), v.next()));

    /**
     * Constructor
     * <br>Repairs values that do not fit together, so every painting has a valid place
     */
    public PaintingState {
        if (lying.isVertical()) {
            lying = Side.NORTH;
        }
        data = data.withStyle(PaintingShape.limitOffset(data.artwork(), data.style()));
    }

    /**
     * Convert it for saving, or for sending it to clients the way Minecraft does it
     */
    public Tree save() {
        return DataFormat.mark(SCHEMA.save(this));
    }

    /**
     * Read a painting, missing or invalid values are replaced by their defaults
     */
    public static PaintingState load(Tree tree) {
        return SCHEMA.load(DataFormat.upgrade(tree));
    }

    public PaintingState withData(PaintingData value) {
        return new PaintingState(value, facing, lying);
    }

    public PaintingState withArtwork(Artwork value) {
        return withData(data.withArtwork(value));
    }

    public PaintingState withStyle(PaintingStyle value) {
        return withData(data.withStyle(value));
    }

    public PaintingState withDirection(Side newFacing, Side newLying) {
        return new PaintingState(data, newFacing, newLying);
    }

    public Artwork artwork() {
        return data.artwork();
    }

    public PaintingStyle style() {
        return data.style();
    }

    /**
     * Get the direction from the center of the painting to its top
     */
    public Side top() {
        return facing.isVertical() ? lying : Side.UP;
    }

    /**
     * Get the direction from the center to the right side, as seen by someone looking at the painting
     */
    public Side right() {
        return facing.opposite().cross(top());
    }
}
