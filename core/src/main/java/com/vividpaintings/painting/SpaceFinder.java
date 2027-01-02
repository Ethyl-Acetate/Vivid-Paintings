// `SpaceFinder.java`: Looks for the closest place where a painting covers no others, and for the block it hangs on there
package com.vividpaintings.painting;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * All positions are as seen by someone looking at the painting: `x` goes to the right and `y` to the top,
 * both start at the center of the block that the painting hangs on right now
 */
public final class SpaceFinder {
    // Paintings that overlap by less than this only touch each other, in blocks
    private static final double TOLERANCE = 1.0E-4;

    /**
     * A place that was found
     * @param block The block in front of the one the painting hangs on
     * @param state The painting with the right offset from this block
     */
    public record Place(GridPos block, PaintingState state) {
    }

    /**
     * The result of a search
     * @param place Where the painting can hang, null if there is no such place
     * @param error What is wrong with the place the player wanted, only used if there is no other one
     */
    public record Result(Place place, String error) {
    }

    /**
     * Another painting as seen from the one that needs a place, in blocks
     * @param x      Distance between both centers to the right
     * @param y      Distance between both centers to the top
     * @param width  The smallest horizontal distance where they do not overlap
     * @param height The smallest vertical distance where they do not overlap
     */
    private record Obstacle(double x, double y, double width, double height) {
        /**
         * Check whether both overlap after moving the painting by some steps
         */
        private boolean isHit(int stepsX, int stepsY) {
            return Math.abs(x - (double) stepsX / PaintingStyle.STEPS) < width - TOLERANCE &&
                   Math.abs(y - (double) stepsY / PaintingStyle.STEPS) < height - TOLERANCE;
        }
    }

    private final Surroundings painting;
    private final PaintingState wanted; // Its offset is always 0
    private final int offsetX;
    private final int offsetY;
    private final int maxSteps;
    private final boolean placed;

    private final Side right;
    private final Side top;
    private final PaintingShape shape; // At the place the player wanted

    // The center of the painting at this place
    private final double centerX;
    private final double centerY;

    // The largest distance between the center and a block the painting can hang on
    private final double reachX;
    private final double reachY;

    // All blocks the painting could hang on, the first one has the position (`firstX`, `firstY`)
    private final int firstX;
    private final int firstY;
    private final boolean[][] walls;

    /**
     * Constructor
     * <br>Looks at the blocks behind the painting, see `find` for the parameters
     */
    private SpaceFinder(Surroundings painting, PaintingState state, int offsetX, int offsetY, int maxSteps, boolean placed) {
        this.painting = painting;
        this.wanted = state.withStyle(state.style().withOffset(0, 0));
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.maxSteps = maxSteps;
        this.placed = placed;
        this.right = state.right();
        this.top = state.top();

        // 1. Get the place without any search. The offset can not be a part of the state yet, as it is limited there
        GridPos block = painting.block();
        this.shape = PaintingShape.of(wanted, block)
                .moved(right, (double) offsetX / PaintingStyle.STEPS).moved(top, (double) offsetY / PaintingStyle.STEPS);
        Vector3d center = new Vector3d(shape.center()).sub(block.x() + 0.5, block.y() + 0.5, block.z() + 0.5);
        this.centerX = center.dot(right.vector());
        this.centerY = center.dot(top.vector());
        this.reachX = PaintingShape.reach(2 * Math.abs(shape.half().dot(right.vector())));
        this.reachY = PaintingShape.reach(2 * Math.abs(shape.half().dot(top.vector())));

        // 2. Find all blocks that are solid, also those that are only covered after moving the painting
        double distance = (double) maxSteps / PaintingStyle.STEPS + TOLERANCE;
        this.firstX = (int) Math.ceil(centerX - reachX - distance);
        this.firstY = (int) Math.ceil(centerY - reachY - distance);
        int lastX = (int) Math.floor(centerX + reachX + distance);
        int lastY = (int) Math.floor(centerY + reachY + distance);
        this.walls = new boolean[lastX - firstX + 1][lastY - firstY + 1];
        for (int x = firstX; x <= lastX; x++) {
            for (int y = firstY; y <= lastY; y++) {
                walls[x - firstX][y - firstY] = painting.isWall(blockAt(x, y).move(state.facing().opposite(), 1));
            }
        }
    }

    /**
     * Find the closest place with enough space and a block to hang on
     * <br>The client uses this as well to show a painting before it is placed, so both always find the same place
     * @param painting The painting that is going to be changed
     * @param state    How it should look, its offset is ignored
     * @param offsetX  Where the search starts, in steps from the block it hangs on right now. It can be any distance
     * @param maxSteps How far it can be moved in each direction, 0 to only check this place
     * @param placed   Whether the painting already hangs there, and is not only about to be hung up
     */
    public static Result find(Surroundings painting, PaintingState state, int offsetX, int offsetY, int maxSteps, boolean placed) {
        return new SpaceFinder(painting, state, offsetX, offsetY, maxSteps, placed).search();
    }

    /**
     * A helper function to look for the closest place where the painting fits
     * @return the place, or the reason why there is none
     */
    private Result search() {
        // 1. Without any change of its shape the painting just stays where it is
        if (placed && shape.isSame(PaintingShape.of(painting.state(), painting.block()))) {
            return new Result(placeAt(0, 0, 0, 0), null);
        }

        // 2. Get all paintings that could be in the way
        List<Obstacle> obstacles = new ArrayList<>();
        for (PaintingShape other : painting.neighbors(shape.grown(right, top, (double) maxSteps / PaintingStyle.STEPS))) {
            Vector3d distance = new Vector3d(other.center()).sub(shape.center());
            Vector3d size = new Vector3d(other.half()).add(shape.half());
            obstacles.add(new Obstacle(distance.dot(right.vector()), distance.dot(top.vector()),
                    Math.abs(size.dot(right.vector())), Math.abs(size.dot(top.vector()))));
        }

        // 3. In the closest place it is either not moved at all, or it touches another painting,
        // or it would lose its last block if it was moved any less. So only these positions are interesting
        Set<Integer> columns = new TreeSet<>(Set.of(0));
        Set<Integer> rows = new TreeSet<>(Set.of(0));
        for (Obstacle obstacle : obstacles) {
            addOutside(columns, obstacle.x, obstacle.width);
            addOutside(rows, obstacle.y, obstacle.height);
        }
        for (int i = 0; i < walls.length; i++) {
            addInside(columns, firstX + i - centerX, reachX);
        }
        for (int i = 0; i < walls[0].length; i++) {
            addInside(rows, firstY + i - centerY, reachY);
        }
        List<int[]> moves = new ArrayList<>();
        for (int x : columns) {
            for (int y : rows) {
                moves.add(new int[]{x, y});
            }
        }
        moves.sort(Comparator.comparingInt(move -> move[0] * move[0] + move[1] * move[1]));

        // 4. Take the first one that is free
        for (int[] move : moves) {
            if (isHit(obstacles, move[0], move[1])) continue;

            Place place = hangUp(move[0], move[1]);
            if (place != null) return new Result(place, null);
        }
        return new Result(null, isHit(obstacles, 0, 0) ? "no_space" : "no_wall");
    }

    /**
     * Helper to check whether something is in the way after moving the painting
     */
    private static boolean isHit(List<Obstacle> obstacles, int stepsX, int stepsY) {
        for (Obstacle obstacle : obstacles) {
            if (obstacle.isHit(stepsX, stepsY)) return true;
        }
        return false;
    }

    /**
     * A helper function to choose the block that the painting hangs on. It is the one that is closest to the center,
     * so players can guess which one it is
     * @return the painting at this place, null if there is no solid block behind it
     */
    private Place hangUp(int stepsX, int stepsY) {
        double x = centerX + (double) stepsX / PaintingStyle.STEPS;
        double y = centerY + (double) stepsY / PaintingStyle.STEPS;
        double closest = Double.MAX_VALUE;
        int closestX = 0;
        int closestY = 0;
        for (int i = 0; i < walls.length; i++) {
            for (int j = 0; j < walls[0].length; j++) {
                double distanceX = Math.abs(firstX + i - x);
                double distanceY = Math.abs(firstY + j - y);
                if (!walls[i][j] || distanceX > reachX + PaintingShape.TOLERANCE || distanceY > reachY + PaintingShape.TOLERANCE) continue;

                // If several blocks are equally close, the painting stays where it is
                boolean current = firstX + i == 0 && firstY + j == 0;
                double distance = distanceX * distanceX + distanceY * distanceY - (current ? TOLERANCE : 0);
                if (distance < closest - TOLERANCE / 2) {
                    closest = distance;
                    closestX = firstX + i;
                    closestY = firstY + j;
                }
            }
        }
        return closest == Double.MAX_VALUE ? null : placeAt(closestX, closestY, stepsX, stepsY);
    }

    /**
     * Helper to describe a place
     * @param blockX The block the painting hangs on
     * @param stepsX How far it is moved away from the place the player wanted
     */
    private Place placeAt(int blockX, int blockY, int stepsX, int stepsY) {
        PaintingStyle style = wanted.style().withOffset(offsetX + stepsX - blockX * PaintingStyle.STEPS, offsetY + stepsY - blockY * PaintingStyle.STEPS);
        return new Place(blockAt(blockX, blockY), wanted.withStyle(style));
    }

    private GridPos blockAt(int x, int y) {
        return painting.block().move(right, x).move(top, y);
    }

    /**
     * A helper function to add the two closest positions where the distance to something is not smaller than `size`
     */
    private void addOutside(Set<Integer> positions, double distance, double size) {
        add(positions, Math.floor((distance - size + TOLERANCE) * PaintingStyle.STEPS));
        add(positions, Math.ceil((distance + size - TOLERANCE) * PaintingStyle.STEPS));
    }

    /**
     * A helper function to add the two farthest positions where the distance to something is not larger than `size`
     */
    private void addInside(Set<Integer> positions, double distance, double size) {
        add(positions, Math.ceil((distance - size - PaintingShape.TOLERANCE) * PaintingStyle.STEPS));
        add(positions, Math.floor((distance + size + PaintingShape.TOLERANCE) * PaintingStyle.STEPS));
    }

    /**
     * Helper to remember a position, but only if it is close enough
     */
    private void add(Set<Integer> positions, double position) {
        if (Math.abs(position) <= maxSteps) {
            positions.add((int) position);
        }
    }
}
