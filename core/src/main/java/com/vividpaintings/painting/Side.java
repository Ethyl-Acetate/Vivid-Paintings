// `Side.java`: The six directions, in the order all Minecraft versions use for their own numbers
package com.vividpaintings.painting;

import org.joml.Vector3d;

public enum Side {
    DOWN(0, -1, 0),
    UP(0, 1, 0),
    NORTH(0, 0, -1),
    SOUTH(0, 0, 1),
    WEST(-1, 0, 0),
    EAST(1, 0, 0);

    public final int x;
    public final int y;
    public final int z;

    Side(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /**
     * Get a direction by the number Minecraft uses for it
     */
    public static Side of(int index) {
        return values()[index];
    }

    public boolean isVertical() {
        return y != 0;
    }

    public Side opposite() {
        // Opposite directions are next to each other
        return values()[ordinal() ^ 1];
    }

    public Vector3d vector() {
        return new Vector3d(x, y, z);
    }

    /**
     * Get the direction that is perpendicular to this one and another one
     */
    Side cross(Side other) {
        int cx = y * other.z - z * other.y;
        int cy = z * other.x - x * other.z;
        int cz = x * other.y - y * other.x;
        for (Side side : values()) {
            if (side.x == cx && side.y == cy && side.z == cz) return side;
        }
        throw new IllegalArgumentException("The directions are parallel.");
    }
}
