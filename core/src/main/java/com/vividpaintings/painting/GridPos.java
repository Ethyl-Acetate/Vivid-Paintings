// `GridPos.java`: The position of a block in the world
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

public record GridPos(int x, int y, int z) {
    private static final Type<Integer> NUMBER = Type.integer(Integer.MIN_VALUE, Integer.MAX_VALUE);

    public static final Schema<GridPos> SCHEMA = Schema.<GridPos>builder()
            .require("x", NUMBER, GridPos::x)
            .require("y", NUMBER, GridPos::y)
            .require("z", NUMBER, GridPos::z)
            .build(v -> new GridPos(v.next(), v.next(), v.next()));

    /**
     * Get a block that is some blocks away
     */
    public GridPos move(Side side, int blocks) {
        return new GridPos(x + side.x * blocks, y + side.y * blocks, z + side.z * blocks);
    }

    /**
     * Get how far away another block is in one direction, negative if it is on the opposite side
     * <br>The result is a `long`, as someone could send us any position
     */
    public long distanceTo(GridPos other, Side side) {
        return ((long) other.x - x) * side.x + ((long) other.y - y) * side.y + ((long) other.z - z) * side.z;
    }
}
