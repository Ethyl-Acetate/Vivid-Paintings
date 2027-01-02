// `PaintingBlocks.java`: Decides which blocks can be used for frames and backgrounds
package com.vividpaintings.entity;

import com.vividpaintings.painting.PaintingStyle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PaintingBlocks {
    // All of them, null until someone needs them. Blocks can only be added while the game starts, so this never changes
    private static List<String> ids;

    private PaintingBlocks() {
    }

    /**
     * Get the ID of a block
     */
    public static String idOf(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    /**
     * Check whether players can get a block as an item, and whether it is visible
     */
    public static boolean isUsable(BlockState state) {
        return state.getBlock().asItem() != Items.AIR && state.getRenderShape() != RenderShape.INVISIBLE && PaintingStyle.isBlock(idOf(state));
    }

    /**
     * Get the IDs of all usable blocks, including the ones of other mods
     */
    public static synchronized List<String> ids() {
        if (ids == null) {
            List<String> found = new ArrayList<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                if (isUsable(block.defaultBlockState())) {
                    found.add(idOf(block.defaultBlockState()));
                }
            }
            ids = Collections.unmodifiableList(found);
        }
        return ids;
    }
}
