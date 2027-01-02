// `PaintingImage.java`: The image in the tooltip of a painting item, clients know how to draw it
package com.vividpaintings.entity;

import com.vividpaintings.painting.PaintingData;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

/**
 * @param data The content of the item
 */
public record PaintingImage(PaintingData data) implements TooltipComponent {
}
