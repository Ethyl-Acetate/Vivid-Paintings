// `ImageView.java`: Draws images in menus, uses the same tiles as the paintings in the world
package com.vividpaintings.client.gui;

import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.Slide;

final class ImageView {
    // Loading order, menus go before everything in the world
    private static final double PRIORITY_ROOT = -2000;
    private static final double PRIORITY = -1500;

    private ImageView() {
    }

    /**
     * Where an image is drawn
     * @param x     The left side of the image
     * @param y     The top of the image
     * @param scale Units of the menu per pixel of the image
     */
    private record Place(Canvas canvas, Artwork artwork, double x, double y, double scale) {
        /**
         * Get the biggest place in the center of an area that has the shape of the image
         */
        private static Place inside(Canvas canvas, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
            double scale = Math.min((double) areaWidth / artwork.width(), (double) areaHeight / artwork.height());
            return new Place(canvas, artwork, areaX + (areaWidth - artwork.width() * scale) / 2,
                    areaY + (areaHeight - artwork.height() * scale) / 2, scale);
        }

        /**
         * Find the coarsest level that still has one texel per screen pixel
         */
        private int level(int finest, int coarsest) {
            return Math.clamp((int) Math.floor(-Math.log(scale * canvas.scale()) / Math.log(2)), finest, coarsest);
        }

        /**
         * Draw the area of one tile
         * @param tile  The tile with the pixels, it can also be a coarser one that covers more than the area
         * @param level The level that `tx` and `ty` belong to
         */
        private void draw(Tile tile, int level, int tx, int ty) {
            long span = (long) Pyramid.TILE << level;
            double px0 = tx * span;
            double py0 = ty * span;
            double px1 = Math.min(artwork.width(), px0 + span);
            double py1 = Math.min(artwork.height(), py0 + span);
            canvas.image(tile.texture(), x + px0 * scale, y + py0 * scale, x + px1 * scale, y + py1 * scale,
                    tile.u(px0), tile.v(py0), tile.u(px1), tile.v(py1));
        }
    }

    /**
     * Draw a picture of the gallery, unless the player does not want to see it, see `draw`
     */
    static void drawEntry(Canvas canvas, GalleryEntry entry, int areaX, int areaY, int areaWidth, int areaHeight) {
        drawSlide(canvas, Slide.of(entry), areaX, areaY, areaWidth, areaHeight);
    }

    /**
     * Draw an image of a painting, unless the player does not want to see it, see `draw`
     */
    static void drawSlide(Canvas canvas, Slide slide, int areaX, int areaY, int areaWidth, int areaHeight) {
        if (!MuteList.get().isMuted(slide)) {
            draw(canvas, slide.artwork(), areaX, areaY, areaWidth, areaHeight);
            return;
        }
        canvas.fill(areaX, areaY, areaX + areaWidth, areaY + areaHeight, 0xFF202020);
        canvas.centeredText(Text.of("muted"), areaX + areaWidth / 2, areaY + areaHeight / 2 - 4, Text.GRAY);
    }

    /**
     * Draw an image as big as possible in the center of an area, without changing its shape
     */
    static void draw(Canvas canvas, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        draw(Place.inside(canvas, artwork, areaX, areaY, areaWidth, areaHeight), 0);
    }

    /**
     * Draw an image like `draw`, but only with its preview file
     */
    static void drawPreview(Canvas canvas, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        draw(Place.inside(canvas, artwork, areaX, areaY, areaWidth, areaHeight), Pyramid.previewLevel(artwork.width(), artwork.height()));
    }

    /**
     * A helper function to draw an image
     * @param finest The finest level that may be used
     */
    private static void draw(Place place, int finest) {
        ClientImages images = ClientImages.get();
        Artwork artwork = place.artwork;
        ClientImage image = images.use(artwork);
        if (image.finestLevel() < 0) {
            // Still loading, show an empty area
            place.canvas.fill((int) place.x, (int) place.y, (int) (place.x + artwork.width() * place.scale),
                    (int) (place.y + artwork.height() * place.scale), 0x40FFFFFF);
            return;
        }

        int top = Pyramid.topLevel(artwork.width(), artwork.height());
        int level = place.level(finest, top);
        if (level < image.finestLevel()) {
            images.needOriginal(image, 0);
            level = image.finestLevel();
        }

        // Always load the coarsest tile first, so there is something to show
        images.tiles().want(image, top, 0, 0, PRIORITY_ROOT, images.frame());

        for (int ty = 0; ty < Pyramid.tilesAt(artwork.height(), level); ty++) {
            for (int tx = 0; tx < Pyramid.tilesAt(artwork.width(), level); tx++) {
                Tile tile = images.tiles().get(image, level, tx, ty, PRIORITY, images.frame());
                if (tile != null) {
                    place.draw(tile, level, tx, ty);
                }
            }
        }
    }

    /**
     * Draw an image like `draw`, but only with its original file and never with the preview
     * <br>Both files come from the uploader, and the server can not know whether they really show the same
     * @return why it is not completely visible, null if everything is there
     */
    static Text drawOriginal(Canvas canvas, Artwork artwork, int areaX, int areaY, int areaWidth, int areaHeight) {
        ClientImages images = ClientImages.get();
        ClientImage image = images.use(artwork);
        if (image.isOriginalMissing()) return Text.error("original_missing");
        images.needOriginal(image, 0);

        // The original file only contains the levels that the preview does not have, unless there is no preview at all
        int previewLevel = Pyramid.previewLevel(artwork.width(), artwork.height());
        int coarsest = previewLevel > 0 ? previewLevel - 1 : Pyramid.topLevel(artwork.width(), artwork.height());
        Place place = Place.inside(canvas, artwork, areaX, areaY, areaWidth, areaHeight);
        int level = place.level(0, coarsest);
        boolean complete = true;
        for (int ty = 0; ty < Pyramid.tilesAt(artwork.height(), level); ty++) {
            for (int tx = 0; tx < Pyramid.tilesAt(artwork.width(), level); tx++) {
                // Other tiles that cover the same area could come from the preview
                Tile tile = images.tiles().want(image, level, tx, ty, PRIORITY, images.frame());
                if (tile.isFailed()) return Text.error("original_missing");
                if (tile.isReady()) {
                    place.draw(tile, level, tx, ty);
                } else {
                    complete = false;
                }
            }
        }
        return complete ? null : Text.of("loading");
    }
}
