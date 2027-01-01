// `GalleryMenu.java`: The main menu of a painting, lists all uploaded pictures
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;

import java.util.List;

public class GalleryMenu extends Menu {
    private static final int COLUMNS = 6;
    private static final int ROWS = Packets.GalleryPage.SIZE / COLUMNS;

    // Space between two pictures
    private static final int GAP = 4;

    // Ticks to wait after the last key press before searching
    private static final int SEARCH_DELAY = 6;

    // Kept while the game is running, so the menu opens where it was left
    private static boolean mine;
    private static String query = "";
    private static int page;

    private Packets.GalleryPage content;
    private int searchTimer;
    private int cellWidth;
    private int cellHeight;
    private int gridX;
    private int gridY;

    public GalleryMenu(ClientPainting painting) {
        super(Text.of("gallery"), painting);
    }

    @Override
    protected void build() {
        // 1. Calculate the size of the grid
        int gridWidth = Math.min(width - 40, 480);
        gridX = (width - gridWidth) / 2;
        gridY = 48;
        cellWidth = (gridWidth - (COLUMNS - 1) * GAP) / COLUMNS;
        cellHeight = Math.max(20, Math.min(cellWidth, (height - gridY - 58 - (ROWS - 1) * GAP) / ROWS));

        // 2. The top row
        host.button(gridX, 22, 70, Text.of("all"), () -> selectTab(false)).setEnabled(mine);
        host.button(gridX + 74, 22, 70, Text.of("mine"), () -> selectTab(true)).setEnabled(!mine);
        host.textBox(gridX + 150, 23, gridWidth - 151, 18, Text.of("search"), Packets.MAX_QUERY, query, value -> {
            query = value;
            page = 0;
            searchTimer = SEARCH_DELAY;
        });

        // 3. The bottom rows
        int y = height - 26;
        boolean loaded = content != null;
        host.button(width / 2 - 60, y - 24, 20, Text.literal("<"), () -> turn(-1)).setEnabled(loaded && content.page() > 0);
        host.button(width / 2 + 40, y - 24, 20, Text.literal(">"), () -> turn(1)).setEnabled(loaded && content.page() < content.pages() - 1);
        host.button(width / 2 - 154, y, 100, Text.of("upload"), () -> open(new UploadMenu(painting, content.limits())))
                .setEnabled(loaded && content.canUpload());
        host.button(width / 2 - 50, y, 100, Text.of("style"),
                () -> open(new StyleMenu(painting, painting.state().artwork(), painting.state().style())));
        host.button(width / 2 + 54, y, 100, Text.of("done"), this::close);

        if (!loaded) {
            request();
        }
    }

    private void selectTab(boolean value) {
        mine = value;
        page = 0;
        request();
    }

    private void turn(int direction) {
        page = content.page() + direction;
        request();
    }

    private void request() {
        PaintingClient.send(new Packets.GalleryRequest(query, mine, page));
    }

    /**
     * Show a page that arrived from the server
     */
    public void show(Packets.GalleryPage newContent) {
        content = newContent;
        page = newContent.page();
        host.rebuild();
    }

    /**
     * Get the page that is shown
     * @return the page, null if it is still loading
     */
    public Packets.GalleryPage content() {
        return content;
    }

    @Override
    public void tick() {
        super.tick();
        if (searchTimer > 0 && --searchTimer == 0) {
            request();
        }
    }

    @Override
    public void close() {
        open(null);
    }

    /**
     * Find the picture below the mouse
     * @return the picture if found, null if not
     */
    private GalleryEntry entryAt(double mouseX, double mouseY) {
        if (content == null || mouseX < gridX || mouseY < gridY) return null;

        int column = (int) (mouseX - gridX) / (cellWidth + GAP);
        int row = (int) (mouseY - gridY) / (cellHeight + GAP);
        int index = row * COLUMNS + column;
        return column < COLUMNS && row < ROWS && index < content.entries().size() ? content.entries().get(index) : null;
    }

    @Override
    public boolean click(double mouseX, double mouseY, boolean primary) {
        GalleryEntry entry = entryAt(mouseX, mouseY);
        if (entry == null) return false;

        if (primary) {
            use(entry);
        } else {
            open(new EntryMenu(painting, entry, content.moderator()));
        }
        return true;
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        if (content == null) {
            canvas.centeredText(Text.of("loading"), width / 2, height / 2, Text.GRAY);
            return;
        }

        // 1. The pictures
        GalleryEntry hovered = entryAt(mouseX, mouseY);
        for (int i = 0; i < content.entries().size(); i++) {
            GalleryEntry entry = content.entries().get(i);
            int x = gridX + i % COLUMNS * (cellWidth + GAP);
            int y = gridY + i / COLUMNS * (cellHeight + GAP);
            canvas.fill(x, y, x + cellWidth, y + cellHeight, entry == hovered ? 0x80FFFFFF : 0x60000000);
            ImageView.draw(canvas, entry.artwork(), x + 2, y + 2, cellWidth - 4, cellHeight - 4);
        }
        if (content.entries().isEmpty()) {
            canvas.centeredText(Text.of(query.isEmpty() ? "empty" : "nothing_found"), width / 2, height / 2, Text.GRAY);
        }

        // 2. The page number
        canvas.centeredText(Text.literal((content.page() + 1) + " / " + content.pages()), width / 2, height - 44, Text.WHITE);

        // 3. Details of the picture below the mouse
        if (hovered != null) {
            canvas.tooltip(List.of(
                    Text.literal(hovered.name()),
                    Text.of("owner", hovered.ownerName()).colored(Text.GRAY),
                    Text.of("pixels", hovered.artwork().width(), hovered.artwork().height()).colored(Text.GRAY),
                    Text.of("click_hint").colored(Text.GRAY)), mouseX, mouseY);
        }
    }
}
