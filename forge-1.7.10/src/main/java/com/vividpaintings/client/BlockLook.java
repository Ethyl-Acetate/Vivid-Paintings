// `BlockLook.java`: Finds the blocks of this old Minecraft version by the IDs that newer versions use
package com.vividpaintings.client;

import com.vividpaintings.painting.PaintingStyle;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One kind of a block
 * @param meta Blocks that only differ in their color or wood share one ID in this version, this number tells them apart
 */
public record BlockLook(Block block, int meta) {
    // Blocks by their ID, those with a different name in newer versions come first
    private static final Map<String, BlockLook> ALL = new LinkedHashMap<>();

    private static final int WHITE = 0xFFFFFF;

    // The side of a block, where wood and stone look the same as everywhere else
    private static final int SIDE = 2;

    /**
     * A helper function to collect all blocks of the game and of other mods, they are complete as soon as a world is open
     */
    @SuppressWarnings("unchecked")
    private static Map<String, BlockLook> all() {
        if (!ALL.isEmpty()) return ALL;

        // 1. Everything that has a different name
        String[] woods = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak"};
        for (int i = 0; i < woods.length; i++) {
            ALL.put("minecraft:" + woods[i] + "_planks", new BlockLook(Blocks.planks, i));
        }
        String[] colors = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
                "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
        for (int i = 0; i < colors.length; i++) {
            ALL.put("minecraft:" + colors[i] + "_wool", new BlockLook(Blocks.wool, i));
            ALL.put("minecraft:" + colors[i] + "_stained_glass", new BlockLook(Blocks.stained_glass, i));
            ALL.put("minecraft:" + colors[i] + "_terracotta", new BlockLook(Blocks.stained_hardened_clay, i));
        }
        ALL.put("minecraft:smooth_stone", new BlockLook(Blocks.double_stone_slab, 8));

        // 2. Everything else. The prototype writes the kind behind the ID, newer versions do not know these names
        for (Object object : Block.blockRegistry) {
            Block block = (Block) object;
            Item item = Item.getItemFromBlock(block);
            if (item == null) continue;

            String id = Block.blockRegistry.getNameForObject(block).toLowerCase(Locale.ROOT);
            List<ItemStack> kinds = new ArrayList<>();
            item.getSubItems(item, block.getCreativeTabToDisplayOn(), kinds);
            for (ItemStack kind : kinds) {
                // Some items add more to this number when they are placed, like the rotation of an anvil. That would only be confusing here
                BlockLook look = new BlockLook(block, kind.getItemDamage());
                String name = look.meta == 0 ? id : id + "/" + look.meta;
                if (!ALL.containsValue(look) && PaintingStyle.isBlock(name) && look.icon() != null) {
                    ALL.putIfAbsent(name, look);
                }
            }
        }
        return ALL;
    }

    static List<String> ids() {
        return new ArrayList<>(all().keySet());
    }

    /**
     * Get a block
     * @return the block, white wool if it does not exist in this version
     */
    public static BlockLook of(String id) {
        return all().getOrDefault(id, all().get(PaintingStyle.CANVAS));
    }

    String name() {
        // Some blocks have no item, so there is no name for them
        ItemStack stack = new ItemStack(block, 1, meta);
        return stack.getItem() == null ? block.getLocalizedName() : stack.getDisplayName();
    }

    /**
     * Get the texture of a block
     */
    public IIcon icon() {
        return block.getIcon(SIDE, meta);
    }

    /**
     * Get the color the texture is multiplied with as `0xRRGGBB`, for example leaves have a gray texture
     */
    public int color() {
        // The color of grass is only meant for its top
        return block == Blocks.grass ? WHITE : block.getRenderColor(meta) & WHITE;
    }

    public boolean isTranslucent() {
        return block.getRenderBlockPass() == 1;
    }
}
