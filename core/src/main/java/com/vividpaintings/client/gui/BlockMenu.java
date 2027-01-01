// `BlockMenu.java`: Chooses the block of the frame or the background, the painting stays visible next to the menu
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPlatform;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingStyle;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class BlockMenu extends Menu {
    // Distance between two blocks, there is a gap of one pixel
    private static final int CELL = 19;
    private static final int COLUMNS = (StyleMenu.INNER + 1) / CELL;

    // Where the first row of blocks is
    private static final int TOP = 44;

    // Space for the buttons below the blocks
    private static final int BOTTOM = 52;

    // Ticks to wait after the last key press before searching
    private static final int SEARCH_DELAY = 3;

    private final StyleEditor editor;
    private final boolean background;
    private final List<Option> options = new ArrayList<>();
    private List<Option> found;
    private String query = "";
    private int searchTimer;
    private int page;
    private int pages;

    /**
     * Something that can be chosen
     * @param value      The ID of a block, or one of the special values of `PaintingStyle`
     * @param searchText The text that is compared with the input of the player, always lowercase
     */
    private record Option(String value, Text name, String searchText) {
    }

    /**
     * Constructor
     * <br>Collects all blocks of the game
     * @param background Whether to choose the background instead of the frame
     */
    BlockMenu(StyleEditor editor, boolean background) {
        super(Text.of(background ? "background" : "frame"), editor.painting());
        this.editor = editor;
        this.background = background;

        // 1. Everything that is not a block
        for (String special : background ? List.of(PaintingStyle.TRANSPARENT, PaintingStyle.WHITE, PaintingStyle.BLACK) : List.of("")) {
            Text name = Text.of(special.isEmpty() ? "no_frame" : special);
            options.add(new Option(special, name, PaintingClient.platform().translate(name).toLowerCase(Locale.ROOT)));
        }

        // 2. All blocks, but the most useful ones go first
        ClientPlatform platform = PaintingClient.platform();
        List<String> blocks = platform.blocks();
        Set<String> sorted = new LinkedHashSet<>();
        if (background) {
            sorted.add(PaintingStyle.CANVAS);
        }
        sorted.addAll(PaintingStyle.FRAMES);
        // Some of them do not exist in every Minecraft version
        sorted.retainAll(new LinkedHashSet<>(blocks));
        sorted.addAll(blocks);
        for (String block : sorted) {
            Text name = platform.blockName(block);
            options.add(new Option(block, name, platform.translate(name).toLowerCase(Locale.ROOT) + "\n" + block));
        }
        found = options;
    }

    @Override
    protected void build() {
        // 1. The search box
        host.textBox(StyleMenu.MARGIN + 1, 21, StyleMenu.INNER - 2, 18, Text.of("search_block"), GallerySearch.MAX_QUERY, query, value -> {
            query = value;
            searchTimer = SEARCH_DELAY;
        });

        // 2. The blocks
        int rows = Math.max(1, (height - TOP - BOTTOM) / CELL);
        int size = rows * COLUMNS;
        pages = Math.max(1, (found.size() + size - 1) / size);
        page = Math.max(0, Math.min(pages - 1, page));
        for (int i = 0; i < size && page * size + i < found.size(); i++) {
            addBlock(StyleMenu.MARGIN + i % COLUMNS * CELL, TOP + i / COLUMNS * CELL, found.get(page * size + i));
        }

        // 3. The buttons
        host.button(StyleMenu.MARGIN, height - 48, 20, Text.literal("<"), () -> turn(-1)).setEnabled(page > 0);
        host.button(StyleMenu.MARGIN + StyleMenu.INNER - 20, height - 48, 20, Text.literal(">"), () -> turn(1)).setEnabled(page < pages - 1);
        host.button(StyleMenu.MARGIN, height - 24, StyleMenu.INNER, Text.of("back"), this::close);
    }

    /**
     * A helper function to add a button that shows a block
     */
    private void addBlock(int x, int y, Option option) {
        int size = CELL - 1;
        host.customButton(x, y, size, size, option.name, (canvas, hovered) -> {
            boolean selected = option.value.equals(background ? editor.style().background() : editor.style().frame());
            canvas.fill(x, y, x + size, y + size, selected ? 0xFFFFFFFF : hovered ? 0xFFAAAAAA : 0xFF303030);
            drawOption(canvas, option.value, x + 1, y + 1, true);
        }, () -> editor.apply(background ? editor.style().withBackground(option.value) : editor.style().withFrame(option.value))).setHint(option.name);
    }

    /**
     * Draw a block or one of the special values with a size of 16x16
     * @param enabled Whether it can be changed, otherwise it looks darker
     */
    static void drawOption(Canvas canvas, String value, int x, int y, boolean enabled) {
        switch (value) {
            case "" -> {
                canvas.fill(x, y, x + 16, y + 16, 0xFF101010);
                canvas.centeredText(Text.literal("x"), x + 8, y + 4, Text.GRAY);
            }
            case PaintingStyle.TRANSPARENT -> {
                // The usual pattern of image editors
                canvas.fill(x, y, x + 16, y + 16, 0xFFFFFFFF);
                for (int i = 0; i < 16; i++) {
                    int tileX = x + i % 4 * 4;
                    int tileY = y + i / 4 * 4;
                    if ((i % 4 + i / 4) % 2 == 1) {
                        canvas.fill(tileX, tileY, tileX + 4, tileY + 4, 0xFFB0B0B0);
                    }
                }
            }
            case PaintingStyle.WHITE -> canvas.fill(x, y, x + 16, y + 16, 0xFFFFFFFF);
            case PaintingStyle.BLACK -> canvas.fill(x, y, x + 16, y + 16, 0xFF000000);
            default -> {
                // Some blocks are transparent
                canvas.fill(x, y, x + 16, y + 16, 0xFF101010);
                canvas.block(value, x, y);
            }
        }
        if (!enabled) {
            canvas.fill(x, y, x + 16, y + 16, 0xA0101010);
        }
    }

    private void turn(int direction) {
        int next = page + direction;
        if (next < 0 || next >= pages) return;

        page = next;
        host.rebuild();
    }

    @Override
    public void scroll(int direction) {
        turn(direction);
    }

    /**
     * A helper function to find all blocks that match the search text
     */
    private void search() {
        String text = query.trim().toLowerCase(Locale.ROOT);
        found = text.isEmpty() ? options : options.stream().filter(option -> option.searchText.contains(text)).toList();
        page = 0;
        host.rebuild();
    }

    @Override
    public void tick() {
        super.tick();
        editor.tick();
        if (searchTimer > 0 && --searchTimer == 0) {
            search();
        }
    }

    @Override
    public void edited(Packets.PaintingEdited result) {
        // The selected block is drawn in each frame, so nothing has to be updated
        editor.receive(result);
    }

    @Override
    public void close() {
        open(new StyleMenu(editor));
    }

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
        canvas.centeredText(Text.literal((page + 1) + " / " + pages), StyleMenu.PANEL / 2, height - 42, Text.WHITE);
        if (found.isEmpty()) {
            canvas.centeredText(Text.of("nothing_found"), StyleMenu.PANEL / 2, TOP + 10, Text.GRAY);
        }
    }
}
