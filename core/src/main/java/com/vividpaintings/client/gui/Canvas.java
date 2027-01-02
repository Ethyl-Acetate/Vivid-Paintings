// `Canvas.java`: Draws things in a menu that are not widgets, all positions are in units of the menu
package com.vividpaintings.client.gui;

import com.vividpaintings.client.tile.AtlasTexture;

import java.util.List;

public interface Canvas {
    /**
     * Get the number of screen pixels per unit
     */
    double scale();

    /**
     * Fill a rectangle
     * @param color The color as `0xAARRGGBB`
     */
    void fill(int x0, int y0, int x1, int y1, int color);

    void text(Text text, int x, int y, int color);

    /**
     * Draw a text that is shortened if it needs more space than `maxWidth`
     */
    void shortText(Text text, int x, int y, int maxWidth, int color);

    void centeredText(Text text, int x, int y, int color);

    /**
     * Draw a text that ends at `right`
     */
    void rightText(Text text, int right, int y, int color);

    /**
     * Show a box next to the mouse, each text starts a new line and has its own color. Long texts need several lines
     */
    void tooltip(List<Text> lines, int x, int y);

    /**
     * Draw the texture of a block with a size of 16x16, the same one that is used for frames and backgrounds
     */
    void block(String id, int x, int y);

    /**
     * Draw an item of Minecraft as it looks in an inventory, with a size of 16x16
     */
    void item(String id, int x, int y);

    /**
     * Draw a part of a texture, `u` and `v` are its texture coordinates
     */
    void image(AtlasTexture texture, double x0, double y0, double x1, double y1, float u0, float v0, float u1, float v1);
}
