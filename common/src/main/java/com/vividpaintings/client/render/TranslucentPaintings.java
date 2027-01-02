// `TranslucentPaintings.java`: Draws paintings at the right moment if stained glass, water or something similar is behind them
package com.vividpaintings.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.Slide;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Minecraft draws all entities before all translucent blocks. A half transparent painting hides the blocks behind it this way,
 * as nothing can be added below it later. So these paintings have to wait until the blocks are there.
 * <br>If something translucent is in front of the painting, the normal order is already the right one
 */
public final class TranslucentPaintings {
    // The largest number of points in each direction that are checked for something in front of the painting
    private static final int MAX_POINTS = 9;

    // The paintings that wait for the blocks in this frame, and the light they are drawn with
    private static final Map<PaintingEntity, Integer> WAITING = new LinkedHashMap<>();

    // The results of the last check, as it is not necessary in each frame
    private static final Map<PaintingEntity, Decision> DECISIONS = new WeakHashMap<>();

    /**
     * Whether a painting has to wait
     * @param time When this was checked, as the age of the world in ticks
     */
    private record Decision(long time, boolean waits) {
    }

    private TranslucentPaintings() {
    }

    /**
     * Let a painting wait if this is necessary
     * @param eye The position of the camera
     * @return    true if it has to wait, false if it has to be drawn right now
     */
    static boolean add(PaintingEntity painting, Vec3 eye, int light) {
        // The best graphics setting sorts everything on its own, and the view of the sun only needs the shape
        if (!isTranslucent(painting.state()) || Minecraft.useShaderTransparency() || ShaderPacks.drawsShadows()) return false;

        long time = painting.worldTime();
        Decision decision = DECISIONS.get(painting);
        if (decision == null || decision.time != time) {
            decision = new Decision(time, isSeeThrough(painting) && !isCovered(painting, eye));
            DECISIONS.put(painting, decision);
        }
        if (decision.waits) {
            WAITING.put(painting, light);
        }
        return decision.waits;
    }

    /**
     * Draw everything that waited, has to be called after Minecraft has drawn the translucent blocks
     */
    public static void draw(Camera camera) {
        if (WAITING.isEmpty()) return;

        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        WAITING.forEach((painting, light) -> PaintingRenderer.draw(painting, camera, new PoseStack(), buffers, light, PaintingRenderer.OPAQUE));
        WAITING.clear();
        buffers.endBatch();
    }

    /**
     * Helper to check whether something behind the image can be visible at all
     */
    private static boolean isTranslucent(PaintingState state) {
        return state.style().coloring().isTranslucent() || state.data().slides().stream().map(Slide::artwork).anyMatch(artwork -> artwork.alpha());
    }

    /**
     * Helper to check whether the player can see what is behind the wall
     */
    private static boolean isSeeThrough(PaintingEntity painting) {
        Level level = painting.level();
        BoundingBox wall = painting.wall();
        for (BlockPos pos : BlockPos.betweenClosed(wall.minX(), wall.minY(), wall.minZ(), wall.maxX(), wall.maxY(), wall.maxZ())) {
            if (!level.getBlockState(pos).isSolidRender(level, pos)) return true;
        }
        return false;
    }

    /**
     * A helper function to check whether something translucent is between the player and the painting
     */
    private static boolean isCovered(PaintingEntity painting, Vec3 eye) {
        PaintingState state = painting.state();
        PaintingShape shape = painting.shape();
        Vector3d right = state.right().vector();
        Vector3d top = state.top().vector();
        double width = 2 * shape.half().dot(new Vector3d(right).absolute());
        double height = 2 * shape.half().dot(new Vector3d(top).absolute());
        int columns = points(width);
        int rows = points(height);
        for (int i = 0; i < columns; i++) {
            for (int j = 0; j < rows; j++) {
                // The middle of each part, as the edges also touch blocks that are not in front of the painting
                Vector3d point = new Vector3d(shape.center()).fma(((i + 0.5) / columns - 0.5) * width, right)
                        .fma(((j + 0.5) / rows - 0.5) * height, top);
                if (isCovered(painting.level(), eye, new Vec3(point.x, point.y, point.z))) return true;
            }
        }
        return false;
    }

    /**
     * Helper to get the number of points to check, at least one for each block if the painting is not too big
     */
    private static int points(double size) {
        return Math.max(1, Math.min(MAX_POINTS, (int) Math.ceil(size)));
    }

    /**
     * A helper function to check whether something translucent is between two points
     */
    private static boolean isCovered(Level level, Vec3 from, Vec3 to) {
        BlockPos start = BlockPos.containing(from);
        // Water only has a surface where it starts or ends. Without one, someone who dives sees everything directly
        Fluid[] previous = {level.getFluidState(start).getType()};
        return BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
            BlockState block = world.getBlockState(pos);
            Fluid fluid = block.getFluidState().getType();
            boolean surface = !fluid.isSame(previous[0]) && (isTranslucent(fluid) || isTranslucent(previous[0]));
            previous[0] = fluid;
            boolean translucent = !block.isAir() && !pos.equals(start) && ItemBlockRenderTypes.getChunkRenderType(block) == RenderType.translucent();
            // Anything except null ends the search
            return surface || translucent ? Boolean.TRUE : null;
        }, world -> Boolean.FALSE);
    }

    private static boolean isTranslucent(Fluid fluid) {
        return ItemBlockRenderTypes.getRenderLayer(fluid.defaultFluidState()) == RenderType.translucent();
    }
}
