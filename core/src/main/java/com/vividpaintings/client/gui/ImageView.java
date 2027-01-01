// `ImageView.java`: Draws images in menus, uses the same tiles as the paintings in the world
package com.vividpaintings.client.gui;

import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;

final class ImageView {
    // Loading order, menus go before everything in the world
    private static final double PRIORITY_ROOT = -2000;
    private static final double PRIORITY = -1500;

    private ImageView() {
    }

    /**
     * Draw a picture of the gallery, unless the player does not want to see it, see `draw`
     */
    static void drawEntry(Canvas canvas, GalleryEntry entry, int areaX, int areaY, int areaWidth, int areaHeight) {
        if (!MuteList.get().isMuted(entry)) {
            draw(canvas, entry.artwork(), areaX, areaY, areaWidth, areaHeight);
            return;
        }
        canvas.fill(areaX, areaY, areaX + areaWidth, areaY + areaHeight, 0xFF202020);
        canvas.centeredText(Text.of("muted"), areaX + areaWidth / 2, areaY + areaHeight / 2 - 4, Text.GRAY);
    }

    /**
     * Draw an image as big as possible in the center of an area, without changing its shape
     */
    static void draw(Canvas canvas, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        ClientImages images = ClientImages.get();
        ClientImage image = images.use(artwork);
        double scale = Math.min((double) areaWidth / artwork.width(), (double) areaHeight / artwork.height());
        double x = areaX + (areaWidth - artwork.width() * scale) / 2;
        double y = areaY + (areaHeight - artwork.height() * scale) / 2;

        if (image.finestLevel() < 0) {
            // Still loading, show an empty area
            canvas.fill((int) x, (int) y, (int) (x + artwork.width() * scale), (int) (y + artwork.height() * scale), 0x40FFFFFF);
            return;
        }

        // Find the coarsest level that still has one texel per screen pixel
        double pixelsPerTexel = scale * canvas.scale();
        int top = Pyramid.topLevel(artwork.width(), artwork.height());
        int level = Math.clamp((int) Math.floor(-Math.log(pixelsPerTexel) / Math.log(2)), 0, top);
        if (level < image.finestLevel()) {
            images.needOriginal(image, 0);
            level = image.finestLevel();
        }

        // Always load the coarsest tile first, so there is something to show
        images.tiles().want(image, top, 0, 0, PRIORITY_ROOT, images.frame());

        long span = (long) Pyramid.TILE << level;
        for (int ty = 0; ty < Pyramid.tilesAt(artwork.height(), level); ty++) {
            for (int tx = 0; tx < Pyramid.tilesAt(artwork.width(), level); tx++) {
                Tile tile = images.tiles().get(image, level, tx, ty, PRIORITY, images.frame());
                if (tile == null) continue;

                double px0 = tx * span;
                double py0 = ty * span;
                double px1 = Math.min(artwork.width(), px0 + span);
                double py1 = Math.min(artwork.height(), py0 + span);
                canvas.image(tile.texture(), x + px0 * scale, y + py0 * scale, x + px1 * scale, y + py1 * scale,
                        tile.u(px0), tile.v(py0), tile.u(px1), tile.v(py1));
            }
        }
    }
}
