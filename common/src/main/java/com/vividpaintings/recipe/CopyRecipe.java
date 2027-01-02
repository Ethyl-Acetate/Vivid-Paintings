// `CopyRecipe.java`: Copies the image and the style of a painting to a blank one, like copying a written book
package com.vividpaintings.recipe;

import com.vividpaintings.Content;
import com.vividpaintings.entity.PaintingItem;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

public class CopyRecipe extends CustomRecipe {
    public CopyRecipe(CraftingBookCategory category) {
        super(category);
    }

    /**
     * Helper to check whether there is an image that can be copied
     */
    private static boolean hasImage(ItemStack stack) {
        return !PaintingItem.dataOf(stack).artwork().isBlank();
    }

    /**
     * A helper function to find one of the two paintings
     * @param image Whether to search for the one with an image
     * @return      the painting, an empty stack if the recipe does not match
     */
    private static ItemStack find(CraftingInput input, boolean image) {
        ItemStack found = ItemStack.EMPTY;
        int count = 0;
        for (ItemStack stack : input.items()) {
            if (stack.isEmpty()) continue;
            if (!stack.is(Content.paintingItem())) return ItemStack.EMPTY;

            count++;
            if (hasImage(stack) == image) {
                found = stack;
            }
        }
        return count == 2 ? found : ItemStack.EMPTY;
    }

    /**
     * Check whether there are exactly two paintings, and only one of them has an image
     * <br>A slideshow can only be copied to a painting with the same upgrade
     */
    @Override
    public boolean matches(CraftingInput input, Level level) {
        ItemStack original = find(input, true);
        ItemStack blank = find(input, false);
        return !original.isEmpty() && !blank.isEmpty() && PaintingItem.dataOf(blank).canCopy(PaintingItem.dataOf(original));
    }

    /**
     * Creates the copy, it keeps its own upgrades
     */
    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack original = find(input, true);
        ItemStack blank = find(input, false);
        if (original.isEmpty() || blank.isEmpty()) return ItemStack.EMPTY;

        // Start with the blank one, so its name and everything from other mods stays as well
        ItemStack copy = blank.copyWithCount(1);
        PaintingItem.setData(copy, PaintingItem.dataOf(blank).withContentOf(PaintingItem.dataOf(original)));
        return copy;
    }

    /**
     * The original stays in the grid
     */
    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.is(Content.paintingItem()) && hasImage(stack)) {
                remaining.set(i, stack.copyWithCount(1));
            }
        }
        return remaining;
    }

    /**
     * Check whether both paintings fit into the grid
     */
    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Content.COPY_RECIPE;
    }
}
