// `Content.java`: Everything both mod loaders register for this Minecraft version
package com.vividpaintings;

import com.mojang.serialization.Codec;
import com.vividpaintings.data.ByteReader;
import com.vividpaintings.data.ByteWriter;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.entity.NbtConverter;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.entity.WandItem;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.recipe.CopyRecipe;
import com.vividpaintings.recipe.UpgradeRecipe;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;

import java.io.IOException;
import java.util.function.Function;

public final class Content {
    // The ID shared by the painting item, its entity and the data of the item
    public static final ResourceLocation PAINTING_ID = id("painting");

    // The ID shared by the wand and its data
    public static final ResourceLocation WAND_ID = id("wand");

    public static final ResourceLocation COPY_RECIPE_ID = id("copy");
    public static final ResourceLocation UPGRADE_RECIPE_ID = id("upgrade");

    // The largest size of the data of an item in a packet, in bytes
    private static final int MAX_DATA = 32768;

    // The painting on the wall, it never moves on its own, so it needs no regular position updates
    public static final EntityType<PaintingEntity> PAINTING_ENTITY = EntityType.Builder
            .<PaintingEntity>of(PaintingEntity::new, MobCategory.MISC)
            .sized(0.5f, 0.5f)
            .clientTrackingRange(10)
            .updateInterval(Integer.MAX_VALUE)
            .build(PAINTING_ID.toString());

    // The content of a painting item, missing if it is blank and has no upgrades
    public static final DataComponentType<PaintingData> PAINTING_DATA = component(PaintingData.SCHEMA, PaintingData::save, PaintingData::load);

    // What a wand does and remembers, missing if it was never used
    public static final DataComponentType<Wand> WAND_DATA = component(Wand.SCHEMA, Wand::save, Wand::load);

    // The recipe that copies the content of a painting to a blank one
    public static final RecipeSerializer<CopyRecipe> COPY_RECIPE = new SimpleCraftingRecipeSerializer<>(CopyRecipe::new);

    // The recipes that add an upgrade to a painting
    public static final RecipeSerializer<UpgradeRecipe> UPGRADE_RECIPE = new UpgradeRecipe.Serializer();

    private static Item paintingItem;
    private static Item wandItem;

    private Content() {
    }

    /**
     * Create the ID of something that belongs to this mod
     */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(VividPaintings.MOD_ID, path);
    }

    /**
     * A helper function to describe data of an item, it is saved as NBT and sent in our own binary format
     */
    private static <T> DataComponentType<T> component(Schema<T> schema, Function<T, Tree> save, Function<Tree, T> load) {
        Codec<T> codec = CompoundTag.CODEC.xmap(tag -> load.apply(NbtConverter.fromNbt(tag)), value -> NbtConverter.toNbt(save.apply(value)));
        StreamCodec<FriendlyByteBuf, T> packetCodec = StreamCodec.of((buffer, value) -> {
            ByteWriter out = new ByteWriter();
            schema.write(out, value);
            buffer.writeByteArray(out.toBytes());
        }, buffer -> {
            try {
                ByteReader in = new ByteReader(buffer.readByteArray(MAX_DATA));
                T value = schema.read(in);
                in.finish();
                return value;
            } catch (IOException e) {
                throw new DecoderException(e);
            }
        });
        return DataComponentType.<T>builder().persistent(codec).networkSynchronized(packetCodec).build();
    }

    /**
     * Get the painting item
     * <br>It is created on first use, as items can only be created while the registries are open
     */
    public static Item paintingItem() {
        if (paintingItem == null) {
            paintingItem = new PaintingItem(new Item.Properties());
        }
        return paintingItem;
    }

    /**
     * Get the wand, it is also created on first use
     */
    public static Item wandItem() {
        if (wandItem == null) {
            wandItem = new WandItem(new Item.Properties().stacksTo(1));
        }
        return wandItem;
    }
}
