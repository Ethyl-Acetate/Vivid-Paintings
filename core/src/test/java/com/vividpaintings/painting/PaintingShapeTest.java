// `PaintingShapeTest.java`: Tests where paintings are and which space they really take up
package com.vividpaintings.painting;

import com.vividpaintings.image.Hash;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintingShapeTest {
    // An image that is exactly twice as wide as high
    private static final Artwork WIDE = new Artwork(Hash.of(new byte[1]), "", 200, 100, false);

    private static final PaintingStyle STYLE = PaintingStyle.DEFAULT.withFrame("");

    /**
     * The same numbers that Minecraft used before this was moved to our own code
     */
    @Test
    void shapeIsCorrect() {
        // Two blocks wide and three high, on the north side of a block, so the right side is in the west
        PaintingState wall = PaintingState.DEFAULT.withStyle(PaintingStyle.DEFAULT.withSize(2, 3));
        assertEquals(Side.WEST, wall.right());
        PaintingShape shape = PaintingShape.of(wall, 10, 64, -5);
        assertEquals(9, shape.minX(), 1e-9);
        assertEquals(11, shape.maxX(), 1e-9);
        assertEquals(63, shape.minY(), 1e-9);
        assertEquals(66, shape.maxY(), 1e-9);
        assertEquals(-4, shape.maxZ(), 1e-9);
        assertEquals(-4 - PaintingShape.THICKNESS, shape.minZ(), 1e-9);
        assertTrue(shape.isInReach(10, 65, -8, 5));

        // On the floor with its top pointing to the east
        PaintingShape floor = PaintingShape.of(wall.withDirection(Side.UP, Side.EAST), 0, 0, 0);
        assertEquals(0, floor.minY(), 1e-9);
        assertEquals(3, floor.maxX() - floor.minX(), 1e-9);
        assertEquals(2, floor.maxZ() - floor.minZ(), 1e-9);
    }

    /**
     * A helper function to compare the layout of a painting that is 4 blocks wide and 4 blocks high
     */
    private static void checkLayout(PaintingStyle style, double width, double height, double imageWidth, double imageHeight) {
        PaintingLayout layout = PaintingLayout.of(WIDE, style.withSize(4, 4));
        assertEquals(width, layout.outerWidth(), 1e-9);
        assertEquals(height, layout.outerHeight(), 1e-9);
        assertEquals(imageWidth, layout.imageWidth(), 1e-9);
        assertEquals(imageHeight, layout.imageHeight(), 1e-9);
    }

    @Test
    void alignmentsFillTheSpace() {
        checkLayout(STYLE, 4, 2, 4, 2);
        checkLayout(STYLE.withRotation(1), 2, 4, 2, 4);
        checkLayout(STYLE.withAlignment(PaintingStyle.Alignment.STRETCH), 4, 4, 4, 4);
        checkLayout(STYLE.withAlignment(PaintingStyle.Alignment.FILL), 4, 4, 4, 2);
        checkLayout(STYLE.withAlignment(PaintingStyle.Alignment.CROP), 4, 4, 8, 4);
        checkLayout(STYLE.withAlignment(PaintingStyle.Alignment.CROP).withRotation(3), 4, 4, 4, 8);

        // The frame is a part of the painting, the outside still ends exactly at the edges of the blocks
        PaintingStyle framed = STYLE.withFrame(PaintingStyle.FRAMES.get(0));
        checkLayout(framed.withAlignment(PaintingStyle.Alignment.STRETCH), 4, 4, 3.875, 3.875);
        checkLayout(framed, 4, 2.0625, 3.875, 1.9375);

        // Empty space that shows nothing does not belong to the painting
        PaintingStyle transparent = STYLE.withAlignment(PaintingStyle.Alignment.FILL).withBackground(PaintingStyle.TRANSPARENT);
        checkLayout(transparent, 4, 2, 4, 2);
        checkLayout(transparent.withFrame(PaintingStyle.FRAMES.get(0)), 4, 4, 3.875, 1.9375);
        checkLayout(STYLE.withAlignment(PaintingStyle.Alignment.FILL).withFlat(true), 4, 2, 4, 2);
    }

    /**
     * The back side of an image is only visible if there is nothing behind it
     */
    @Test
    void backgroundHidesTheBackSide() {
        PaintingStyle style = STYLE.withTwoSided(true);
        for (String background : new String[]{PaintingStyle.WHITE, PaintingStyle.BLACK, PaintingStyle.CANVAS}) {
            assertFalse(style.withBackground(background).isVisibleFromBehind());
            assertTrue(style.withBackground(background).withFlat(true).isVisibleFromBehind());
        }
        assertTrue(style.withBackground(PaintingStyle.TRANSPARENT).isVisibleFromBehind());
        assertFalse(style.withBackground(PaintingStyle.TRANSPARENT).withTwoSided(false).isVisibleFromBehind());
    }

    @Test
    void shapeContainsOnlyWhatIsVisible() {
        PaintingState wall = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH).withArtwork(WIDE);
        // 3 blocks wide and 2 blocks high, so there is a quarter of a block above and below the image
        PaintingShape shape = PaintingShape.of(wall.withStyle(STYLE.withSize(3, 2)), 0, 0, 0);
        assertEquals(-1, shape.minX(), 1e-9);
        assertEquals(2, shape.maxX(), 1e-9);
        assertEquals(0.25, shape.minY(), 1e-9);
        assertEquals(1.75, shape.maxY(), 1e-9);
    }

    @Test
    void offsetMovesAlongTheWall() {
        for (Side facing : Side.values()) {
            PaintingState state = PaintingState.DEFAULT.withDirection(facing, Side.EAST);
            PaintingShape before = PaintingShape.of(state, 5, 6, 7);
            PaintingShape after = PaintingShape.of(state.withStyle(STYLE.withOffset(4, -8)), 5, 6, 7);
            assertEquals(0.25, after.center().sub(before.center(), new Vector3d()).dot(state.right().vector()), 1e-9);
            assertEquals(-0.5, after.center().sub(before.center(), new Vector3d()).dot(state.top().vector()), 1e-9);
            assertEquals(0, after.center().sub(before.center(), new Vector3d()).dot(facing.vector()), 1e-9);
        }
    }

    /**
     * A painting always covers a part of the block it hangs on
     */
    @Test
    void offsetIsLimited() {
        PaintingStyle far = STYLE.withOffset(200, -200);
        assertEquals(STYLE.withOffset(15, -15), PaintingState.DEFAULT.withStyle(far).style());
        // The center of an even size is already half a block to the right and to the top
        assertEquals(STYLE.withSize(2, 2).withOffset(15, -31), PaintingState.DEFAULT.withStyle(far.withSize(2, 2)).style());
        for (int size = 1; size <= PaintingStyle.MAX_SIZE; size++) {
            for (int direction : new int[]{-1, 1}) {
                PaintingShape shape = PaintingShape.of(PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH)
                        .withStyle(STYLE.withSize(size, size).withOffset(direction * 256, direction * 256)), 0, 0, 0);
                assertEquals(1 / 16.0, Math.min(1, shape.maxX()) - Math.max(0, shape.minX()), 1e-9);
                assertEquals(1 / 16.0, Math.min(1, shape.maxY()) - Math.max(0, shape.minY()), 1e-9);
            }
        }
        // An image that is so thin that it only touches its block can still hang there
        Artwork thin = new Artwork(Hash.of(new byte[1]), "", 1000, 1, false);
        PaintingStyle style = STYLE.withSize(4, 4).withOffset(0, 1);
        assertEquals(0, PaintingState.DEFAULT.withArtwork(thin).withStyle(style).style().offsetY());
    }

    @Test
    void turningLooksClockwise() {
        PaintingStyle style = STYLE.withSize(4, 2);
        assertEquals(STYLE.withSize(2, 4).withRotation(1), style.turned());
        assertEquals(style, style.turned().turned().turned().turned());
        // The image itself turns the other way around if it is mirrored afterwards
        PaintingStyle mirrored = style.withMirror(PaintingStyle.Mirroring.HORIZONTAL);
        assertEquals(3, mirrored.turned().rotation());
        // Only paintings with the shape of the image turn as a whole
        PaintingStyle cropped = style.withAlignment(PaintingStyle.Alignment.CROP);
        assertEquals(cropped.withRotation(1), cropped.turned());
    }

    @Test
    void obstructionsAreFound() {
        PaintingShape shape = PaintingShape.of(PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH).withStyle(STYLE.withSize(3, 1)), 0, 0, 0);
        int[] count = new int[1];
        assertEquals(Obstruction.NONE, Obstruction.of(shape, (x, y, z) -> {
            count[0]++;
            return Obstruction.NONE;
        }));
        assertEquals(3, count[0]);
        assertEquals(Obstruction.PARTIAL, Obstruction.of(shape, (x, y, z) -> x == -1 && y == 0 && z == 0 ? Obstruction.PARTIAL : Obstruction.NONE));
        assertEquals(Obstruction.FULL, Obstruction.of(shape, (x, y, z) -> x == 1 ? Obstruction.FULL : Obstruction.PARTIAL));
        assertTrue(Obstruction.of(shape, (x, y, z) -> x == 2 || z != 0 ? Obstruction.FULL : Obstruction.NONE) == Obstruction.NONE);
    }
}
