// `SpaceFinder.java`: Looks for the closest place where a painting does not cover others
package com.vividpaintings.server;

import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

final class SpaceFinder {
    // Paintings that overlap by less than this only touch each other, in blocks
    private static final double TOLERANCE = 1.0E-4;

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

    private SpaceFinder() {
    }

    /**
     * Find the closest place with enough space
     * @param painting The painting that is going to be changed
     * @param wanted   How it should look, its offset is where the search starts
     * @param maxSteps How far it can be moved in each direction, 0 to only check whether there is enough space
     * @return         the same state with the right offset, null if there is no such place
     */
    static PaintingState find(WorldPainting painting, PaintingState wanted, int maxSteps) {
        // 1. Get all paintings that could be in the way
        PaintingShape shape = painting.shapeOf(wanted);
        Side right = wanted.right();
        Side top = wanted.top();
        List<Obstacle> obstacles = new ArrayList<>();
        for (PaintingShape other : painting.neighbors(shape.grown(right, top, (double) maxSteps / PaintingStyle.STEPS))) {
            Vector3d distance = new Vector3d(other.center()).sub(shape.center());
            Vector3d size = new Vector3d(other.half()).add(shape.half());
            obstacles.add(new Obstacle(distance.dot(right.vector()), distance.dot(top.vector()),
                    Math.abs(size.dot(right.vector())), Math.abs(size.dot(top.vector()))));
        }

        // 2. In the closest place it is either not moved at all or it touches another painting, so only these positions are interesting
        Set<Integer> columns = new TreeSet<>(Set.of(0));
        Set<Integer> rows = new TreeSet<>(Set.of(0));
        for (Obstacle obstacle : obstacles) {
            addEdges(columns, obstacle.x, obstacle.width, maxSteps);
            addEdges(rows, obstacle.y, obstacle.height, maxSteps);
        }
        List<int[]> moves = new ArrayList<>();
        for (int x : columns) {
            for (int y : rows) {
                moves.add(new int[]{x, y});
            }
        }
        moves.sort(Comparator.comparingInt(move -> move[0] * move[0] + move[1] * move[1]));

        // 3. Take the first one that is free
        for (int[] move : moves) {
            if (obstacles.stream().anyMatch(obstacle -> obstacle.isHit(move[0], move[1]))) continue;

            PaintingStyle style = wanted.style().withOffset(wanted.style().offsetX() + move[0], wanted.style().offsetY() + move[1]);
            PaintingState moved = wanted.withStyle(style);
            // The offset was limited if the painting would lose its block, then it is not where we wanted it to be
            if (moved.style().equals(style)) return moved;
        }
        return null;
    }

    /**
     * A helper function to add the two positions where a painting touches an obstacle
     */
    private static void addEdges(Set<Integer> positions, double distance, double size, int maxSteps) {
        int before = (int) Math.floor((distance - size + TOLERANCE) * PaintingStyle.STEPS);
        int after = (int) Math.ceil((distance + size - TOLERANCE) * PaintingStyle.STEPS);
        for (int position : new int[]{before, after}) {
            if (Math.abs(position) <= maxSteps) {
                positions.add(position);
            }
        }
    }
}
