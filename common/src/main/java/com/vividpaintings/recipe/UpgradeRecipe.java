// `UpgradeRecipe.java`: Adds an upgrade to a painting and keeps everything else
package com.vividpaintings.recipe;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.vividpaintings.Content;
import com.vividpaintings.data.Type;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.painting.PaintingData;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * For Minecraft this is a normal shapeless recipe, so the recipe book and other mods can show it
 */
public class UpgradeRecipe extends ShapelessRecipe {
    private final PaintingData.Upgrade upgrade;
    private final List<Ingredient> materials;

    /**
     * Constructor
     * @param materials Everything that is needed in addition to the painting
     */
    public UpgradeRecipe(PaintingData.Upgrade upgrade, List<Ingredient> materials) {
        super("", CraftingBookCategory.MISC, PaintingItem.stackOf(PaintingData.DEFAULT.withUpgrade(upgrade)), ingredients(materials));
        this.upgrade = upgrade;
        this.materials = materials;
    }

    /**
     * Helper to put the painting in front of the other materials
     */
    private static NonNullList<Ingredient> ingredients(List<Ingredient> materials) {
        NonNullList<Ingredient> ingredients = NonNullList.create();
        ingredients.add(Ingredient.of(Content.paintingItem()));
        ingredients.addAll(materials);
        return ingredients;
    }

    /**
     * Helper to get the painting from the crafting grid
     * @return the painting, an empty stack if there is none
     */
    private static ItemStack painting(CraftingInput input) {
        return input.items().stream().filter(stack -> stack.is(Content.paintingItem())).findFirst().orElse(ItemStack.EMPTY);
    }

    /**
     * Nobody should waste material for an upgrade that the painting already has
     */
    @Override
    public boolean matches(CraftingInput input, Level level) {
        return super.matches(input, level) && !PaintingItem.dataOf(painting(input)).has(upgrade);
    }

    /**
     * Creates the painting with the upgrade
     */
    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack painting = painting(input);
        if (painting.isEmpty()) return ItemStack.EMPTY;

        ItemStack result = painting.copyWithCount(1);
        PaintingItem.setData(result, PaintingItem.dataOf(painting).withUpgrade(upgrade));
        return result;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Content.UPGRADE_RECIPE;
    }

    /**
     * Reads the recipe from a data pack, and sends it to clients
     */
    public static final class Serializer implements RecipeSerializer<UpgradeRecipe> {
        // The crafting grid has 9 slots, and the painting needs one of them
        private static final int MAX_MATERIALS = 8;

        private static final Type<PaintingData.Upgrade> UPGRADE = Type.choice(PaintingData.Upgrade.class);

        private static final Codec<PaintingData.Upgrade> UPGRADE_CODEC = Codec.STRING.comapFlatMap(name -> {
            PaintingData.Upgrade upgrade = UPGRADE.load(name);
            return upgrade == null ? DataResult.error(() -> "Unknown upgrade: " + name) : DataResult.success(upgrade);
        }, upgrade -> (String) UPGRADE.save(upgrade));

        private static final MapCodec<UpgradeRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                UPGRADE_CODEC.fieldOf("upgrade").forGetter(recipe -> recipe.upgrade),
                Ingredient.CODEC_NONEMPTY.listOf(1, MAX_MATERIALS).fieldOf("materials").forGetter(recipe -> recipe.materials)
        ).apply(instance, UpgradeRecipe::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, UpgradeRecipe> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.fromCodec(UPGRADE_CODEC), recipe -> recipe.upgrade,
                Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list(MAX_MATERIALS)), recipe -> recipe.materials,
                UpgradeRecipe::new);

        @Override
        public MapCodec<UpgradeRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, UpgradeRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
