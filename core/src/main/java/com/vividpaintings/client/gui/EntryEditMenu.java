// `EntryEditMenu.java`: Changes the name, the suggested size and the tags of a picture after it was uploaded
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;

public class EntryEditMenu extends Menu {
    // The longest text with all tags, each one needs a comma and a space
    private static final int MAX_TAG_TEXT = GalleryEntry.MAX_TAGS * (GalleryEntry.MAX_TAG + 2);

    private final EntryMenu parent;
    private final GalleryEntry entry;
    private String name;
    private String tags;
    private int side; // The longer side in blocks

    /**
     * Constructor
     * @param parent   The menu to go back to
     * @param painting The painting whose gallery is open
     * @param entry    The picture to change
     */
    EntryEditMenu(EntryMenu parent, ClientPainting painting, GalleryEntry entry) {
        super(Text.of("edit_info"), painting);
        this.parent = parent;
        this.entry = entry;
        this.name = entry.name();
        this.tags = String.join(", ", entry.tags());
        this.side = Math.max(entry.width(), entry.height());
    }

    /**
     * Add the text boxes, the slider for the size and the buttons
     */
    @Override
    protected void build() {
        int total = Math.min(width - 20, 300);
        int left = (width - total) / 2;
        host.textBox(left + 1, 39, total - 2, 18, Text.of("name"), GalleryEntry.MAX_NAME, name, value -> name = value);
        host.textBox(left + 1, 77, total - 2, 18, Text.of("tags_example"), MAX_TAG_TEXT, tags, value -> tags = value);
        host.slider(left, 102, total, 1, PaintingStyle.MAX_SIZE, side, value -> {
            int[] blocks = blocks(value);
            return Text.of("default_size", blocks[0], blocks[1]);
        }, value -> side = value).setHint(Text.of("default_size_hint"));

        int half = (total - 4) / 2;
        host.button(left, height - 26, half, Text.of("save"), this::save);
        host.button(left + half + 4, height - 26, half, Text.of("cancel"), this::close);
    }

    /**
     * Helper to get the width and the height in blocks
     */
    private int[] blocks(int longerSide) {
        return PaintingStyle.fitBlocks(entry.artwork().width(), entry.artwork().height(), longerSide);
    }

    /**
     * Send the changes to the server, the gallery then shows the result
     */
    private void save() {
        int[] blocks = blocks(side);
        PaintingClient.send(new Packets.GalleryUpdate(entry.id(), name, blocks[0], blocks[1], GalleryEntry.parseTags(tags)));
        open(new GalleryMenu(painting));
    }

    /**
     * Go back without changing anything
     */
    @Override
    public void close() {
        open(parent);
    }

    /**
     * Draw the labels and the picture
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        int left = (width - Math.min(width - 20, 300)) / 2;
        canvas.text(Text.of("name"), left, 28, Text.GRAY);
        canvas.text(Text.of("tags_label", GalleryEntry.MAX_TAGS), left, 66, Text.GRAY);
        ImageView.drawEntry(canvas, entry, 20, 128, width - 40, Math.max(20, height - 160));
    }
}
