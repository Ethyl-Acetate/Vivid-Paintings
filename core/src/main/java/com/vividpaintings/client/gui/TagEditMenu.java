// `TagEditMenu.java`: Adds tags to several pictures at once, or removes them
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

import java.util.List;
import java.util.UUID;

public class TagEditMenu extends Menu {
    // Height of a row of the list
    private static final int ROW = 12;

    // Where the result starts
    private static final int TOP = 62;

    // How many ticks to wait for the answer of the server before the player can try it again
    private static final int MAX_WAIT = 60;

    private final GalleryMenu parent;
    private final List<UUID> entries;
    private String added = "";
    private String removed = "";
    private MenuHost.Control apply;
    private int waiting; // Ticks until the player can try it again, 0 if we do not wait for the server
    private Packets.TagsEdited result; // The answer of the server, null if there is none yet
    private int first; // The first visible row of the list

    /**
     * Constructor
     * @param parent   The menu to go back to
     * @param painting The painting whose gallery is open
     * @param entries  The IDs of all pictures that are going to be changed
     */
    TagEditMenu(GalleryMenu parent, ClientPainting painting, List<UUID> entries) {
        super(Text.of("edit_tags"), painting);
        this.parent = parent;
        this.entries = entries;
    }

    /**
     * Add the text boxes and the buttons, after the change there is nothing left to do
     */
    @Override
    protected void build() {
        int total = total();
        int left = (width - total) / 2;
        int bottom = height - 26;
        if (result != null) {
            host.button(width / 2 - 50, bottom, 100, Text.of("back"), this::close);
            return;
        }

        host.textBox(left + 1, 51, total - 2, 18, Text.of("tags_example"), GalleryEntry.MAX_TAG_TEXT, added, value -> {
            added = value;
            apply.setEnabled(canApply());
        });
        host.textBox(left + 1, 91, total - 2, 18, Text.of("tags_example"), GalleryEntry.MAX_TAG_TEXT, removed, value -> {
            removed = value;
            apply.setEnabled(canApply());
        });
        int half = (total - 4) / 2;
        apply = host.button(left, bottom, half, Text.of("edit_tags_apply", entries.size()), this::apply).setEnabled(canApply());
        host.button(left + half + 4, bottom, half, Text.of("cancel"), this::close);
    }

    private int total() {
        return Math.min(width - 20, 300);
    }

    private boolean canApply() {
        return waiting == 0 && !(GalleryEntry.parseTags(added).isEmpty() && GalleryEntry.parseTags(removed).isEmpty());
    }

    /**
     * Send the change to the server
     */
    private void apply() {
        waiting = MAX_WAIT;
        PaintingClient.send(new Packets.EditTags(entries, GalleryEntry.parseTags(added), GalleryEntry.parseTags(removed)));
        host.rebuild();
    }

    /**
     * Let the player try it again if there is no answer, for example because they changed too much in a short time
     */
    @Override
    public void tick() {
        super.tick();
        if (waiting == 0) return;

        waiting--;
        if (waiting == 0) {
            apply.setEnabled(canApply());
        }
    }

    /**
     * Show the answer of the server
     */
    public void show(Packets.TagsEdited answer) {
        waiting = 0;
        result = answer;
        host.rebuild();
    }

    /**
     * Get the answer of the server
     * @return the answer, null if there is none yet
     */
    public Packets.TagsEdited result() {
        return result;
    }

    /**
     * Go back to the gallery. Without any changes the same pictures are still selected
     */
    @Override
    public void close() {
        open(result == null ? parent : new GalleryMenu(painting));
    }

    /**
     * Helper to get the number of names that fit on the screen
     */
    private int visibleRows() {
        return Math.max(1, (height - 34 - TOP) / ROW);
    }

    /**
     * Scroll through the names of the pictures that were not changed
     */
    @Override
    public void scroll(int direction) {
        if (result != null) {
            first = Math.max(0, Math.min(result.full().size() - visibleRows(), first + direction));
        }
    }

    /**
     * Draw the labels, or what happened
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        int left = (width - total()) / 2;
        if (result == null) {
            canvas.centeredText(Text.of("edit_tags_count", entries.size()), width / 2, 22, Text.GRAY);
            canvas.text(Text.of("tags_added", GalleryEntry.MAX_TAGS), left, 40, Text.GRAY);
            canvas.text(Text.of("tags_removed"), left, 80, Text.GRAY);
            return;
        }

        canvas.centeredText(Text.of("edit_tags_result", result.changed()), width / 2, 28, Text.GREEN);
        List<String> full = result.full();
        if (full.isEmpty()) return;

        // Tell exactly which pictures stayed as they were
        canvas.centeredText(Text.of("edit_tags_full", full.size(), GalleryEntry.MAX_TAGS), width / 2, 44, Text.YELLOW);
        int visible = visibleRows();
        for (int i = first; i < Math.min(full.size(), first + visible); i++) {
            canvas.shortText(Text.literal(full.get(i)), left, TOP + (i - first) * ROW, total() - 8, Text.WHITE);
        }
        ScrollBar.draw(canvas, left + total() - 3, TOP, visible * ROW - 2, first, visible, full.size());
    }
}
