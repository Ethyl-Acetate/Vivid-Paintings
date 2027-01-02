// `PaintingAccess.java`: Lets the shared code look at a painting and change it, without asking who wants to do that
package com.vividpaintings.entity;

import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.server.WorldPainting;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * The painting does not have to be a part of the world yet. Clients also use this to find a place for it
 */
public class PaintingAccess implements WorldPainting {
    protected final PaintingEntity painting;

    public PaintingAccess(PaintingEntity painting) {
        this.painting = painting;
    }

    @Override
    public PaintingState state() {
        return painting.state();
    }

    @Override
    public GridPos block() {
        return painting.block();
    }

    @Override
    public void place(GridPos block, PaintingState state) {
        painting.place(block, state);
    }

    @Override
    public String showPage(int index) {
        return painting.showPage(index);
    }

    /**
     * Blocks that are not loaded do not count as a wall
     */
    @Override
    public boolean isWall(GridPos block) {
        BlockPos pos = PaintingEntity.toBlockPos(block);
        return painting.level().isLoaded(pos) && painting.isWall(pos);
    }

    @Override
    public List<PaintingShape> neighbors(PaintingShape area) {
        return painting.neighbors(area).stream().map(PaintingEntity::shape).toList();
    }
}
