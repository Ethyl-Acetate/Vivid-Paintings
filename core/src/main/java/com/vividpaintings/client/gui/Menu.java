// `Menu.java`: Shared parts of all menus of a painting, each Minecraft version only turns them into a real screen
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

import java.util.List;

public abstract class Menu {
    private final Text title;
    protected final ClientPainting painting; // Null if the menu does not need one

    // Set as soon as the menu is visible
    protected MenuHost host;
    protected int width;
    protected int height;

    protected Menu(Text title, ClientPainting painting) {
        this.title = title;
        this.painting = painting;
    }

    public Text title() {
        return title;
    }

    /**
     * Has to be called when the menu is opened, when the size of the window changes and after `MenuHost.rebuild`
     */
    public void build(MenuHost newHost, int newWidth, int newHeight) {
        host = newHost;
        width = newWidth;
        height = newHeight;
        build();
    }

    /**
     * Add all widgets
     */
    protected abstract void build();

    /**
     * Has to be called 20 times per second
     */
    public void tick() {
        // Close the menu if someone else removed the painting
        if (painting != null && painting.isGone()) {
            close();
        }
    }

    /**
     * Get the width of the area that has to be darkened
     * @return 0 for the normal background of Minecraft
     */
    public int panelWidth() {
        return 0;
    }

    /**
     * Draw everything that is not a widget, has to be called after drawing the widgets
     */
    public abstract void draw(Canvas canvas, int mouseX, int mouseY);

    /**
     * Handle a click that did not hit a widget
     * @param primary Whether it was the left mouse button
     * @return        true if it had an effect
     */
    public boolean click(double mouseX, double mouseY, boolean primary) {
        return false;
    }

    /**
     * Handle that the mouse wheel was turned
     * @param direction 1 for down, -1 for up
     */
    public void scroll(int direction) {
    }

    /**
     * Handle the answer of the server to a change of the painting
     */
    public void edited(Packets.PaintingEdited result) {
    }

    /**
     * Handle files that were dropped onto the window
     */
    public void dropFiles(List<String> paths) {
    }

    /**
     * Handle that the player pressed the keys to paste something, but not into a text box
     * @param text The text in the clipboard, empty if there is something else
     */
    public void paste(String text) {
    }

    /**
     * Has to be called when the player presses escape
     */
    public void close() {
        open(new GalleryMenu(painting));
    }

    /**
     * Has to be called after the menu disappeared for any reason
     */
    public void closed() {
    }

    /**
     * Open another menu
     * @param menu The menu, null to go back to the game
     */
    protected static void open(Menu menu) {
        PaintingClient.platform().open(menu);
    }

    protected boolean isOpen() {
        return PaintingClient.platform().menu() == this;
    }

    /**
     * Show a picture of the gallery on the painting, and let the player change how it looks
     * @param sizeChosen Whether the player has just chosen the size of this picture
     */
    protected void use(GalleryEntry entry, boolean sizeChosen) {
        StyleEditor editor = new StyleEditor(painting);
        editor.use(entry, sizeChosen);
        open(new StyleMenu(editor));
    }
}
