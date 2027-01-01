// `PaintingLayout.java`: Where the image and the frame are placed within the blocks of a painting
package com.vividpaintings.client.render;

import com.vividpaintings.Artwork;
import com.vividpaintings.entity.PaintingStyle;

/**
 * The visible size of a painting in blocks
 * <br>The image is never cropped or stretched. If its shape does not match the blocks, the whole painting gets smaller
 * and the frame follows the image, so there are no empty borders
 * @param width  Width of the image in blocks
 * @param height Height of the image in blocks
 */
public record PaintingLayout(double width, double height) {
    public static PaintingLayout of(Artwork artwork, PaintingStyle style) {
        double frame = style.hasFrame() ? 2 * PaintingStyle.FRAME_WIDTH : 0;
        double width = style.width() - frame;
        double height = style.height() - frame;
        if (artwork.isBlank()) return new PaintingLayout(width, height);

        double scale = Math.min(width / artwork.width(), height / artwork.height());
        return new PaintingLayout(artwork.width() * scale, artwork.height() * scale);
    }
}
