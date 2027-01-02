// `ImageTooltip.java`: Draws the image in the tooltip of a painting item
package com.vividpaintings.client.gui;

import com.vividpaintings.entity.PaintingImage;
import com.vividpaintings.painting.PaintingData;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;

public final class ImageTooltip implements ClientTooltipComponent {
    private final PaintingData data;
    private final boolean visible; // Whether the player wants to see it

    /**
     * Constructor
     * <br>Muted images are not shown and not downloaded either
     */
    public ImageTooltip(PaintingImage image) {
        this.data = image.data();
        this.visible = PaintingTooltip.isVisible(data);
    }

    @Override
    public int getHeight() {
        return visible ? PaintingTooltip.height(data) : 0;
    }

    @Override
    public int getWidth(Font font) {
        return visible ? PaintingTooltip.width(data) : 0;
    }

    /**
     * Draw the image, it is loaded first if it is not there yet
     */
    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
        if (visible) {
            PaintingTooltip.draw(new GameCanvas(graphics), data, x, y);
        }
    }
}
