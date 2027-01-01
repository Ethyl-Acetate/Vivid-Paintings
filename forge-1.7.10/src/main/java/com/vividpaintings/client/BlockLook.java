// `BlockLook.java`: Finds the blocks of this old Minecraft version by the IDs that newer versions use
package com.vividpaintings.client;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import java.util.HashMap;
import java.util.Map;

/**
 * One kind of a block
 * @param meta Blocks that only differ in their color or wood share one ID in this version, this number tells them apart
 */
public record BlockLook(Block block, int meta) {
    private static final Map<String, BlockLook> ALL = new HashMap<>();

    static {
        // 1. Everything that has a different name
        String[] woods = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak"};
        for (int i = 0; i < woods.length; i++) {
            ALL.put("minecraft:" + woods[i] + "_planks", new BlockLook(Blocks.planks, i));
        }
        ALL.put("minecraft:white_wool", new BlockLook(Blocks.wool, 0));
        ALL.put("minecraft:smooth_stone", new BlockLook(Blocks.double_stone_slab, 8));

        // 2. Everything that is still the same
        ALL.put("minecraft:gold_block", new BlockLook(Blocks.gold_block, 0));
        ALL.put("minecraft:iron_block", new BlockLook(Blocks.iron_block, 0));
        ALL.put("minecraft:diamond_block", new BlockLook(Blocks.diamond_block, 0));
        ALL.put("minecraft:emerald_block", new BlockLook(Blocks.emerald_block, 0));
        ALL.put("minecraft:quartz_block", new BlockLook(Blocks.quartz_block, 0));
    }

    static boolean exists(String id) {
        return ALL.containsKey(id);
    }

    /**
     * Get a block
     * @return the block, white wool if it does not exist in this version
     */
    private static BlockLook of(String id) {
        return ALL.getOrDefault(id, ALL.get("minecraft:white_wool"));
    }

    static String name(String id) {
        BlockLook look = of(id);
        // Some blocks have no item, so there is no name for them
        ItemStack stack = new ItemStack(look.block, 1, look.meta);
        return stack.getItem() == null ? id : stack.getDisplayName();
    }

    /**
     * Get the texture of a block
     */
    public static IIcon icon(String id) {
        BlockLook look = of(id);
        // The side of a block, where wood and stone look the same as everywhere else
        return look.block.getIcon(2, look.meta);
    }
}
