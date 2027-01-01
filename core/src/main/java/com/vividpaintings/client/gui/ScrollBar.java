// `ScrollBar.java`: Shows which part of a list is visible, the list itself is moved with the mouse wheel
package com.vividpaintings.client.gui;

final class ScrollBar {
    // The width of the bar
    private static final int WIDTH = 3;

    private ScrollBar() {
    }

    /**
     * Draw a scroll bar, but only if the list does not fit
     * @param first   The index of the first visible row
     * @param visible The number of visible rows
     * @param total   The number of all rows
     */
    static void draw(Canvas canvas, int x, int y, int height, int first, int visible, int total) {
        if (total <= visible) return;

        int size = Math.max(8, height * visible / total);
        int position = (height - size) * first / (total - visible);
        canvas.fill(x, y, x + WIDTH, y + height, 0x60000000);
        canvas.fill(x, y + position, x + WIDTH, y + position + size, 0xFFA0A0A0);
    }
}
