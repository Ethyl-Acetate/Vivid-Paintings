// `CropMenu.java`: Chooses which part of an image is visible on a painting that cuts it off
package com.vividpaintings.client.gui;

import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.CropWindow;
import com.vividpaintings.painting.PaintingLayout;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;

/**
 * Shows the whole image as it is in its file, together with the window that is visible on the wall
 */
public class CropMenu extends StylePage {
    // Each step of the slider changes the zoom by this many percent
    private static final int ZOOM_STEP = 10;

    // How much one step of the mouse wheel changes the zoom
    private static final double WHEEL_STEP = 1.15;

    // Where the image starts, and the height of the widgets below it including some space
    private static final int TOP = 20;
    private static final int BOTTOM = 74;

    // The color of everything that is not visible on the painting
    private static final int SHADOW = 0xA0000000;

    // From the mouse to the center of the window while it is dragged, as a part of the image
    private double grabbedX;
    private double grabbedY;

    /**
     * Where the image is in this menu
     */
    private record Area(double x, double y, double width, double height) {
    }

    /**
     * The visible part of the image, everything is a part of its width or height
     * @param x The center of the window
     */
    private record Window(double x, double y, double width, double height) {
    }

    public CropMenu(StyleEditor editor) {
        super(Text.of("crop"), editor);
    }

    /**
     * Add the widgets below the image
     */
    @Override
    protected void build() {
        int y = height - 70;
        CropWindow window = editor.style().window();
        host.slider(StyleMenu.MARGIN, y, StyleMenu.INNER, CropWindow.MIN_ZOOM / ZOOM_STEP, CropWindow.MAX_ZOOM / ZOOM_STEP, window.zoom() / ZOOM_STEP,
                value -> Text.of("crop_zoom", value * ZOOM_STEP), value -> change(editor.style().window().withZoom(value * ZOOM_STEP)))
                .setHint(Text.of("crop_zoom_hint"));
        host.button(StyleMenu.MARGIN, y + 22, StyleMenu.INNER, Text.of("crop_reset"), () -> {
            change(CropWindow.DEFAULT);
            host.rebuild();
        });
        addExits();
    }

    private void change(CropWindow window) {
        editor.apply(editor.style().withWindow(window));
    }

    /**
     * Helper to get the image that is visible on the painting right now, all images of a slideshow share the same window
     */
    private Slide slide() {
        Slide visible = painting.slides().visible(painting);
        // The painting does not know yet what was changed just now
        return editor.slides().contains(visible) ? visible : editor.slides().get(0);
    }

    /**
     * A helper function to find the place for the whole image
     */
    private Area area() {
        Artwork artwork = slide().artwork();
        int maxHeight = Math.min(StyleMenu.INNER, height - TOP - BOTTOM);
        double scale = Math.min((double) StyleMenu.INNER / artwork.width(), (double) maxHeight / artwork.height());
        double areaWidth = artwork.width() * scale;
        double areaHeight = artwork.height() * scale;
        return new Area(StyleMenu.MARGIN + (StyleMenu.INNER - areaWidth) / 2, TOP + (maxHeight - areaHeight) / 2, areaWidth, areaHeight);
    }

    /**
     * A helper function to find the part of the image that is visible on the wall
     */
    private Window window() {
        PaintingStyle style = editor.style();
        PaintingLayout layout = PaintingLayout.of(editor.artwork(), style).withImage(slide().artwork(), style);
        CropWindow center = layout.windowOf(style);
        double horizontal = layout.width() / layout.imageWidth();
        double vertical = layout.height() / layout.imageHeight();
        boolean sideways = style.isSideways();
        return new Window((double) center.x() / CropWindow.EDGE, (double) center.y() / CropWindow.EDGE,
                sideways ? vertical : horizontal, sideways ? horizontal : vertical);
    }

    /**
     * Grab the window, a click next to it moves it there
     */
    @Override
    public boolean click(double mouseX, double mouseY, boolean primary) {
        Area area = area();
        double x = (mouseX - area.x) / area.width;
        double y = (mouseY - area.y) / area.height;
        if (!primary || x < 0 || x > 1 || y < 0 || y > 1) return false;

        Window window = window();
        boolean inside = Math.abs(x - window.x) <= window.width / 2 && Math.abs(y - window.y) <= window.height / 2;
        grabbedX = inside ? window.x - x : 0;
        grabbedY = inside ? window.y - y : 0;
        drag(mouseX, mouseY);
        return true;
    }

    /**
     * Move the window, it always stays inside of the image
     */
    @Override
    public void drag(double mouseX, double mouseY) {
        Area area = area();
        Window window = window();
        double x = (mouseX - area.x) / area.width + grabbedX;
        double y = (mouseY - area.y) / area.height + grabbedY;
        change(editor.style().window().withCenter(Math.clamp(x, window.width / 2, 1 - window.width / 2),
                Math.clamp(y, window.height / 2, 1 - window.height / 2)));
    }

    /**
     * Zoom with the mouse wheel
     */
    @Override
    public void scroll(int direction) {
        CropWindow window = editor.style().window();
        double zoom = window.zoom() * (direction < 0 ? WHEEL_STEP : 1 / WHEEL_STEP);
        // The slider can only show whole steps
        int rounded = (int) Math.round(zoom / ZOOM_STEP) * ZOOM_STEP;
        change(window.withZoom(rounded == window.zoom() ? rounded - direction * ZOOM_STEP : rounded));
        host.rebuild();
    }

    /**
     * Draw the whole image, and make everything darker that is not visible on the wall
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        super.draw(canvas, mouseX, mouseY);
        // 1. The image
        Area area = area();
        int x0 = (int) Math.round(area.x);
        int y0 = (int) Math.round(area.y);
        int x1 = (int) Math.round(area.x + area.width);
        int y1 = (int) Math.round(area.y + area.height);
        ImageView.drawSlide(canvas, slide(), x0, y0, x1 - x0, y1 - y0);

        // 2. The window
        Window window = window();
        int left = (int) Math.round(area.x + (window.x - window.width / 2) * area.width);
        int right = (int) Math.round(area.x + (window.x + window.width / 2) * area.width);
        int top = (int) Math.round(area.y + (window.y - window.height / 2) * area.height);
        int bottom = (int) Math.round(area.y + (window.y + window.height / 2) * area.height);
        canvas.fill(x0, y0, x1, top, SHADOW);
        canvas.fill(x0, bottom, x1, y1, SHADOW);
        canvas.fill(x0, top, left, bottom, SHADOW);
        canvas.fill(right, top, x1, bottom, SHADOW);

        // 3. Its border
        canvas.fill(left, top, right, top + 1, Text.WHITE);
        canvas.fill(left, bottom - 1, right, bottom, Text.WHITE);
        canvas.fill(left, top, left + 1, bottom, Text.WHITE);
        canvas.fill(right - 1, top, right, bottom, Text.WHITE);
    }
}
