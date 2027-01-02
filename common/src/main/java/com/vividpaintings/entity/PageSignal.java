// `PageSignal.java`: Lets comparators behind the wall read which image of a slideshow is visible
package com.vividpaintings.entity;

import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.server.SlideSwitch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/**
 * Comparators do not look around on their own, something has to tell them that the signal is different.
 * <br>Each painting in the world has its own one, it is only used by the server
 */
final class PageSignal {
    // There is nothing to read
    static final int NONE = -1;

    private PaintingState state; // The painting as it was the last time, null if it is new
    private GridPos block; // Where it was the last time
    private BoundingBox wall; // The blocks it covered the last time
    private Direction toWall; // Where these blocks are
    private int page = NONE;

    /**
     * Find the signal of the slideshows in front of a block of a wall
     * @param front  The position on the other side of the wall
     * @param facing The direction the paintings there look to, which is also the one the comparator looks to
     * @return       its strength, `NONE` if there is no slideshow
     */
    static int read(Level level, BlockPos front, Direction facing) {
        int strongest = NONE;
        // Paintings that only touch this block do not count
        for (PaintingEntity painting : level.getEntitiesOfClass(PaintingEntity.class, new AABB(front).deflate(PaintingShape.THICKNESS / 4))) {
            if (painting.getFacing() == facing && painting.state().data().slideCount() > 1) {
                strongest = Math.max(strongest, Math.min(painting.page(), SlideSwitch.MAX_SIGNAL));
            }
        }
        return strongest;
    }

    /**
     * Tell the comparators if something is different than the last time, has to be called in each tick
     */
    void update(PaintingEntity painting) {
        // 1. This is nearly always the case
        PaintingState newState = painting.state();
        int newPage = newState.data().slideCount() > 1 ? painting.page() : NONE;
        boolean moved = newState != state || !painting.block().equals(block);
        if (newPage == page && (page == NONE || !moved)) return;

        // 2. Find the blocks it covers now
        BoundingBox oldWall = wall;
        Direction oldSide = toWall;
        boolean hadPage = page != NONE;
        state = newState;
        block = painting.block();
        wall = painting.wall();
        toWall = painting.getFacing().getOpposite();

        // 3. The result must already be right when the comparators ask for it
        boolean samePlace = wall.equals(oldWall) && toWall == oldSide;
        boolean samePage = newPage == page;
        page = newPage;
        if (samePlace && samePage) return;
        if (hadPage && !samePlace) {
            notify(painting.level(), oldWall, oldSide);
        }
        notify(painting.level(), wall, toWall);
    }

    /**
     * Tell the comparators that the painting is gone
     */
    void clear(Level level) {
        if (page == NONE) return;

        page = NONE;
        notify(level, wall, toWall);
    }

    /**
     * A helper function to let all comparators behind a wall check their signal again
     */
    private static void notify(Level level, BoundingBox wall, Direction toWall) {
        // Comparators can not stand on a side of a block
        if (toWall.getAxis().isVertical()) return;

        for (BlockPos covered : BlockPos.betweenClosed(wall.minX(), wall.minY(), wall.minZ(), wall.maxX(), wall.maxY(), wall.maxZ())) {
            BlockPos behind = covered.relative(toWall);
            // Never load a chunk for this
            if (!level.isLoaded(behind)) continue;

            BlockState blockState = level.getBlockState(behind);
            if (blockState.getBlock() instanceof ComparatorBlock) {
                level.neighborChanged(blockState, behind, level.getBlockState(covered).getBlock(), covered.immutable(), false);
            }
        }
    }
}
