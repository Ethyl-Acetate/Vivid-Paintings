// `StylePage.java`: Shared parts of all menus that change a part of the look, and that go back to the style menu
package com.vividpaintings.client.gui;

import com.vividpaintings.network.Packets;

abstract class StylePage extends Menu {
    protected final StyleEditor editor;

    /**
     * Constructor
     * @param editor The one of the style menu, so both pages continue with the same changes
     */
    StylePage(Text title, StyleEditor editor) {
        super(title, editor.painting());
        this.editor = editor;
    }

    /**
     * Helper to add the two buttons at the bottom that leave this menu
     */
    protected void addExits() {
        host.button(StyleMenu.MARGIN, height - 24, StyleMenu.HALF, Text.of("back"), this::close);
        host.button(StyleMenu.SECOND, height - 24, StyleMenu.HALF, Text.of("done"), () -> open(null));
    }

    /**
     * Handle the answer of the server
     */
    @Override
    public void edited(Packets.PaintingEdited result) {
        if (editor.receive(result)) {
            // Show what the painting really looks like
            host.rebuild();
        }
    }

    /**
     * Send the latest changes to the server
     */
    @Override
    public void tick() {
        super.tick();
        editor.tick();
    }

    /**
     * Go back to the style menu
     */
    @Override
    public void close() {
        open(new StyleMenu(editor));
    }

    /**
     * Called when this page is gone for any reason
     */
    @Override
    public void closed() {
        // Do not lose the last change
        editor.finish();
    }

    /**
     * Only darken the area of the menu, so the painting stays visible
     */
    @Override
    public int panelWidth() {
        return StyleMenu.PANEL;
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.text(title(), StyleMenu.MARGIN, 7, Text.WHITE);
    }
}
