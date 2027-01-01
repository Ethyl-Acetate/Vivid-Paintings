// `BlockLook.java`: How a block looks when a painting is made of it
package com.vividpaintings.client;

import com.vividpaintings.painting.PaintingStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Describes the side of a block
 * @param sprite The texture
 * @param color  The color the texture is multiplied with as `0xRRGGBB`, for example leaves have a gray texture
 * @param layer  Whether it is transparent
 */
public record BlockLook(TextureAtlasSprite sprite, int color, Layer layer) {
    private static final int WHITE = 0xFFFFFF;

    private static final Map<String, BlockLook> CACHE = new HashMap<>();

    // The models `CACHE` was created from, they are replaced when resource packs change
    private static BakedModel cachedModels;

    // Each mod loader has its own way to choose the layer of a block
    private static Function<BlockState, RenderType> layers;

    public enum Layer {
        SOLID,
        CUTOUT, // Each pixel is either visible or not
        TRANSLUCENT
    }

    static void start(Function<BlockState, RenderType> newLayers) {
        layers = newLayers;
    }

    static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    /**
     * Get the look of a block
     * @param id The ID of the block, white wool is used instead if it does not exist anymore
     */
    public static BlockLook of(String id) {
        BakedModel models = Minecraft.getInstance().getModelManager().getMissingModel();
        if (models != cachedModels) {
            CACHE.clear();
            cachedModels = models;
        }

        BlockLook look = CACHE.get(id);
        if (look == null) {
            BlockState state = block(id).defaultBlockState();
            look = find(state.isAir() ? block(PaintingStyle.CANVAS).defaultBlockState() : state);
            CACHE.put(id, look);
        }
        return look;
    }

    /**
     * Check whether the block has a texture, some only exist for technical reasons
     */
    boolean isVisible() {
        return !sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation());
    }

    /**
     * A helper function to get the look from the model of a block
     */
    private static BlockLook find(BlockState state) {
        Minecraft minecraft = Minecraft.getInstance();
        BakedModel model = minecraft.getBlockRenderer().getBlockModel(state);

        // 1. The side of a block is what people think of first. Plants have no sides, but surfaces without a direction
        List<BakedQuad> quads = model.getQuads(state, Direction.NORTH, RandomSource.create(0));
        if (quads.isEmpty()) {
            quads = model.getQuads(state, null, RandomSource.create(0));
        }
        // Chests and similar blocks have no normal model, but their particles fit
        TextureAtlasSprite sprite = quads.isEmpty() ? model.getParticleIcon() : quads.getFirst().getSprite();

        // 2. The color, without a place in the world Minecraft uses the one from the inventory
        int color = WHITE;
        if (!quads.isEmpty() && quads.getFirst().isTinted()) {
            color = minecraft.getBlockColors().getColor(state, null, null, quads.getFirst().getTintIndex()) & WHITE;
        }

        // 3. The layer
        RenderType type = layers.apply(state);
        Layer layer = type == RenderType.solid() ? Layer.SOLID : type == RenderType.translucent() ? Layer.TRANSLUCENT : Layer.CUTOUT;
        return new BlockLook(sprite, color, layer);
    }
}
