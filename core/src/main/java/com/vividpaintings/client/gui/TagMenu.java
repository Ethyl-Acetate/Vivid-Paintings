// `TagMenu.java`: Chooses a tag, the gallery then only shows pictures with it
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;

import java.util.List;

public class TagMenu extends Menu {
    // The number of tags in a row
    private static final int COLUMNS = 4;

    // The space between two buttons
    private static final int GAP = 4;

    // Height of a button and the space below it
    private static final int ROW = 24;

    // Where the first row of tags is
    private static final int TOP = 48;

    private final List<String> tags; // The most common ones first
    private final String selected;
    private int page;
    private int pages;

    /**
     * Constructor
     * @param selected The current tag, empty if there is none
     */
    TagMenu(ClientPainting painting, List<String> tags, String selected) {
        super(Text.of("choose_tag"), painting);
        this.tags = tags;
        this.selected = selected;
    }

    /**
     * Add a button for each tag of this page
     */
    @Override
    protected void build() {
        int total = Math.min(width - 40, 480);
        int left = (width - total) / 2;
        int buttonWidth = (total - (COLUMNS - 1) * GAP) / COLUMNS;
        host.button(left, 22, total, Text.of("no_tag_filter"), () -> choose("")).setEnabled(!selected.isEmpty());

        // 1. The tags
        int size = Math.max(1, (height - TOP - 54) / ROW) * COLUMNS;
        pages = Math.max(1, (tags.size() + size - 1) / size);
        page = Math.max(0, Math.min(pages - 1, page));
        for (int i = 0; i < size && page * size + i < tags.size(); i++) {
            String tag = tags.get(page * size + i);
            host.button(left + i % COLUMNS * (buttonWidth + GAP), TOP + i / COLUMNS * ROW, buttonWidth, Text.literal(tag), () -> choose(tag))
                    .setEnabled(!tag.equals(selected));
        }

        // 2. The bottom rows
        int y = height - 26;
        host.button(width / 2 - 60, y - 24, 20, Text.literal("<"), () -> turn(-1)).setEnabled(page > 0);
        host.button(width / 2 + 40, y - 24, 20, Text.literal(">"), () -> turn(1)).setEnabled(page < pages - 1);
        host.button(width / 2 - 50, y, 100, Text.of("back"), this::close);
    }

    /**
     * A helper function to go back to the gallery and only show pictures with a tag
     */
    private void choose(String tag) {
        GalleryMenu.chooseTag(tag);
        close();
    }

    /**
     * A helper function to turn the page
     */
    private void turn(int direction) {
        if (page + direction < 0 || page + direction >= pages) return;

        page += direction;
        host.rebuild();
    }

    /**
     * Turn the page with the mouse wheel
     */
    @Override
    public void scroll(int direction) {
        turn(direction);
    }

    /**
     * Draw the page number, and a hint if there are no tags
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        canvas.centeredText(Text.literal((page + 1) + " / " + pages), width / 2, height - 44, Text.WHITE);
        if (tags.isEmpty()) {
            canvas.centeredText(Text.of("no_tags"), width / 2, height / 2, Text.GRAY);
        }
    }
}
