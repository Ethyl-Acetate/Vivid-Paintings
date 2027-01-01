// `VividPaintings.java`: Holds everything that is registered when the game starts
package com.vividpaintings;

import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import net.minecraft.entity.EntityClassification;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class VividPaintings {
    // The ID of this mod
    public static final String MOD_ID = "vividpaintings";

    public static final String MOD_NAME = "Vivid Paintings";

    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    // The ID shared by the painting item and its entity
    public static final ResourceLocation PAINTING_ID = id("painting");

    // The painting on the wall, it never moves on its own, so it needs no regular position updates
    public static final EntityType<PaintingEntity> PAINTING_ENTITY = EntityType.Builder
            .<PaintingEntity>of(PaintingEntity::new, EntityClassification.MISC)
            .sized(0.5f, 0.5f)
            .clientTrackingRange(10)
            .updateInterval(Integer.MAX_VALUE)
            .build(PAINTING_ID.toString());

    private static Item paintingItem;

    private VividPaintings() {
    }

    /**
     * Create the ID of something that belongs to this mod
     */
    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }

    /**
     * Get the painting item
     * <br>It is created on first use, as items can only be created while the registries are open
     */
    public static Item paintingItem() {
        if (paintingItem == null) {
            paintingItem = new PaintingItem(new Item.Properties().tab(ItemGroup.TAB_DECORATIONS));
        }
        return paintingItem;
    }
}
