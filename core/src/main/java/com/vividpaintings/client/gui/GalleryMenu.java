// `GalleryMenu.java`: The main menu of a painting, lists all uploaded pictures
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Slideshow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class GalleryMenu extends Menu {
    private static final int COLUMNS = 6;
    private static final int ROWS = Packets.GalleryPage.SIZE / COLUMNS;

    // Space between two pictures, and between two buttons
    private static final int GAP = 4;

    // Ticks to wait after the last key press before searching
    private static final int SEARCH_DELAY = 6;

    // The side length of the star that marks favorites, including some space around it
    private static final int STAR = 11;

    // The size of the number on pictures that are already a part of the slideshow
    private static final int NUMBER_WIDTH = 15;
    private static final int NUMBER_HEIGHT = 11;

    // The color of the star on a favorite
    private static final int STAR_COLOR = 0xFFFFD040;

    // Width of the area in the upper right corner that shows how much the player has uploaded
    private static final int QUOTA_WIDTH = 160;

    // When to warn the player that there is not much space left
    private static final double QUOTA_WARNING = 0.9;

    // Kept until the player leaves the world, so the menu opens where it was left
    private static GallerySearch search = GallerySearch.DEFAULT;
    private static int page;

    private Packets.GalleryPage content;
    private final Set<UUID> favorites = new HashSet<>(); // Only the ones on this page
    private final Set<UUID> selected = new LinkedHashSet<>(); // The pictures that are going to get other tags, also those on other pages
    private boolean selecting; // Whether a click selects a picture instead of using it
    private int searchTimer;
    private int cellWidth;
    private int cellHeight;
    private int gridX;
    private int gridY;

    public GalleryMenu(ClientPainting painting) {
        super(Text.of("gallery"), painting);
    }

    /**
     * Forget what the player looked for, every world has other pictures and tags
     */
    public static void reset() {
        search = GallerySearch.DEFAULT;
        page = 0;
    }

    /**
     * Show only pictures with a tag when the menu is opened the next time
     * @param tag The tag, empty for all pictures
     */
    static void chooseTag(String tag) {
        search = search.withTag(tag);
        page = 0;
    }

    @Override
    protected void build() {
        // 1. Calculate the size of the grid
        int gridWidth = Math.min(width - 40, 480);
        gridX = (width - gridWidth) / 2;
        gridY = 68;
        cellWidth = (gridWidth - (COLUMNS - 1) * GAP) / COLUMNS;
        cellHeight = Math.max(20, Math.min(cellWidth, (height - gridY - 54 - (ROWS - 1) * GAP) / ROWS));

        // 2. Where to search
        boolean loaded = content != null;
        int quarter = (gridWidth - 3 * GAP) / 4;
        for (GallerySearch.Tab tab : GallerySearch.Tab.values()) {
            host.button(gridX + tab.ordinal() * (quarter + GAP), 20, quarter, Text.of("tab." + tab.name().toLowerCase(Locale.ROOT)),
                    () -> change(search.withTab(tab))).setEnabled(tab != search.tab());
        }

        // 3. What to search for, and the order of the results
        int boxWidth = gridWidth - 2 * (quarter + GAP);
        host.textBox(gridX + 1, 45, boxWidth - 2, 18, Text.of("search"), GallerySearch.MAX_QUERY, search.query(), value -> {
            search = search.withQuery(value);
            page = 0;
            searchTimer = SEARCH_DELAY;
        });
        GallerySearch.Sort[] orders = GallerySearch.Sort.values();
        host.button(gridX + boxWidth + GAP, 44, quarter, Text.of("sort." + search.sort().name().toLowerCase(Locale.ROOT)),
                () -> change(search.withSort(orders[(search.sort().ordinal() + 1) % orders.length]))).setHint(Text.of("sort_hint"));
        host.button(gridX + boxWidth + quarter + 2 * GAP, 44, quarter,
                search.tag().isEmpty() ? Text.of("all_tags") : Text.of("tag", search.tag()),
                () -> open(new TagMenu(painting, content.tags(), search.tag()))).setHint(Text.of("tag_hint")).setEnabled(loaded);

        // 4. The bottom rows
        int y = height - 26;
        if (loaded && content.moderator()) {
            host.button(gridX, y - 24, quarter, Text.of("review_count", content.openCases()), () -> open(new ReviewMenu(painting)))
                    .setHint(Text.of("review_hint"));
        }
        host.button(width / 2 - 60, y - 24, 20, Text.literal("<"), () -> turn(-1)).setEnabled(loaded && content.page() > 0);
        host.button(width / 2 + 40, y - 24, 20, Text.literal(">"), () -> turn(1)).setEnabled(loaded && content.page() < content.pages() - 1);
        if (selecting) {
            buildSelection(y, quarter);
            return;
        }
        // While choosing pictures for a slideshow a click already has another meaning
        host.button(gridX + 3 * (quarter + GAP), y - 24, quarter, Text.of("select"), () -> {
            selecting = true;
            host.rebuild();
        }).setHint(Text.of("select_hint")).setEnabled(loaded && slides == null);
        host.button(gridX, y, quarter, Text.of("upload"), () -> open(new UploadMenu(painting, content.limits())))
                .setEnabled(loaded && content.canUpload());
        if (slides != null) {
            host.button(gridX + quarter + GAP, y, quarter, Text.of("back"), this::openSlides);
        } else {
            host.button(gridX + quarter + GAP, y, quarter, Text.of("style"), () -> open(new StyleMenu(new StyleEditor(painting))));
        }
        host.button(gridX + 2 * (quarter + GAP), y, quarter, Text.of("mute"), () -> open(new MuteMenu(painting, true))).setHint(Text.of("mute_hint"));
        host.button(gridX + 3 * (quarter + GAP), y, quarter, Text.of("done"), this::close);

        if (!loaded) {
            request();
        }
    }

    /**
     * A helper function to add the buttons for the selected pictures
     */
    private void buildSelection(int y, int quarter) {
        host.button(gridX, y, quarter, Text.of("edit_tags_selected", selected.size()),
                () -> open(new TagEditMenu(this, painting, new ArrayList<>(selected)))).setEnabled(!selected.isEmpty());
        host.button(gridX + quarter + GAP, y, quarter, Text.of("select_page"), () -> {
            content.entries().stream().filter(this::canChange).map(GalleryEntry::id).forEach(this::select);
            host.rebuild();
        }).setHint(Text.of("select_page_hint")).setEnabled(content != null);
        host.button(gridX + 3 * (quarter + GAP), y, quarter, Text.of("cancel"), () -> {
            selecting = false;
            selected.clear();
            host.rebuild();
        });
    }

    /**
     * Check whether the player can change the tags of a picture
     */
    private boolean canChange(GalleryEntry entry) {
        return content.moderator() || entry.owner().equals(PaintingClient.platform().playerId());
    }

    /**
     * Helper to select a picture, unless there are already too many for a single packet
     */
    private void select(UUID entry) {
        if (selected.size() < Packets.EditTags.MAX_ENTRIES) {
            selected.add(entry);
        }
    }

    /**
     * A helper function to search for something else
     */
    private void change(GallerySearch value) {
        search = value;
        page = 0;
        request();
        // Show what was chosen right away, the answer of the server needs a moment
        host.rebuild();
    }

    private void turn(int direction) {
        if (content == null || content.page() + direction < 0 || content.page() + direction >= content.pages()) return;

        page = content.page() + direction;
        request();
    }

    private void request() {
        PaintingClient.send(new Packets.GalleryRequest(search, page));
    }

    /**
     * Show a page that arrived from the server
     */
    public void show(Packets.GalleryPage newContent) {
        content = newContent;
        page = newContent.page();
        favorites.clear();
        favorites.addAll(newContent.favorites());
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

    /**
     * Turn the page with the mouse wheel
     */
    @Override
    public void scroll(int direction) {
        turn(direction);
    }

    /**
     * Use a picture. While there is space for more pictures in a slideshow, this menu just stays open
     */
    @Override
    protected void use(GalleryEntry entry, boolean sizeChosen) {
        if (slides == null || slides.slides().size() + 1 >= Slideshow.MAX_SLIDES) {
            super.use(entry, sizeChosen);
        } else {
            slides.addSlide(entry);
        }
    }

    @Override
    public void close() {
        open(null);
    }

    /**
     * Helper to get the left side of a picture
     */
    private int cellX(int index) {
        return gridX + index % COLUMNS * (cellWidth + GAP);
    }

    /**
     * Helper to get the top of a picture
     */
    private int cellY(int index) {
        return gridY + index / COLUMNS * (cellHeight + GAP);
    }

    /**
     * Find the picture below the mouse
     * @return its index on this page if found, -1 if not
     */
    private int indexAt(double mouseX, double mouseY) {
        if (content == null || mouseX < gridX || mouseY < gridY) return -1;

        int column = (int) (mouseX - gridX) / (cellWidth + GAP);
        int row = (int) (mouseY - gridY) / (cellHeight + GAP);
        int index = row * COLUMNS + column;
        return column < COLUMNS && row < ROWS && index < content.entries().size() ? index : -1;
    }

    /**
     * Check whether the mouse is over the star of a picture, which is in its upper right corner
     */
    private boolean isStar(int index, double mouseX, double mouseY) {
        double x = mouseX - cellX(index);
        return x >= cellWidth - STAR && x < cellWidth && mouseY < cellY(index) + STAR;
    }

    @Override
    public boolean click(double mouseX, double mouseY, boolean primary) {
        int index = indexAt(mouseX, mouseY);
        if (index < 0) return false;

        GalleryEntry entry = content.entries().get(index);
        if (selecting) {
            if (canChange(entry) && !selected.remove(entry.id())) {
                select(entry.id());
            }
            host.rebuild();
            return true;
        }
        if (primary && isStar(index, mouseX, mouseY)) {
            // The picture stays where it is until the next search, so a wrong click can be undone
            boolean favorite = !favorites.remove(entry.id());
            if (favorite) {
                favorites.add(entry.id());
            }
            PaintingClient.send(new Packets.Favorite(entry.id(), favorite));
        } else if (primary && !MuteList.get().isMuted(entry)) {
            use(entry, false);
        } else {
            open(new EntryMenu(painting, entry, favorites.contains(entry.id()), content.moderator(), content.canDelete()));
        }
        return true;
    }

    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        int gridWidth = Math.min(width - 40, 480);
        Text title = slides != null ? Text.of("choose_slides", slides.slides().size(), Slideshow.MAX_SLIDES) : selecting ? Text.of("select_title") : title();
        canvas.shortText(title, gridX, 7, gridWidth - QUOTA_WIDTH - GAP, Text.WHITE);
        if (content == null) {
            canvas.centeredText(Text.of("loading"), width / 2, height / 2, Text.GRAY);
            return;
        }

        // 1. The pictures
        int hovered = indexAt(mouseX, mouseY);
        for (int i = 0; i < content.entries().size(); i++) {
            GalleryEntry entry = content.entries().get(i);
            int x = cellX(i);
            int y = cellY(i);
            canvas.fill(x, y, x + cellWidth, y + cellHeight, selected.contains(entry.id()) ? Text.GREEN : i == hovered ? 0x80FFFFFF : 0x60000000);
            ImageView.drawEntry(canvas, entry, x + 2, y + 2, cellWidth - 4, cellHeight - 4);
            if (selecting && !canChange(entry)) {
                canvas.fill(x, y, x + cellWidth, y + cellHeight, 0xA0101010);
            }
            if (entry.pending()) {
                canvas.fill(x, y + cellHeight - 11, x + cellWidth, y + cellHeight, 0xC0000000);
                canvas.shortText(Text.of("pending"), x + 3, y + cellHeight - 9, cellWidth - 6, Text.YELLOW);
            }

            // The same picture can be used several times, only show the first place
            int place = slides == null ? -1 : slides.slides().stream().map(slide -> slide.artwork().hash()).toList().indexOf(entry.artwork().hash());
            if (place >= 0) {
                canvas.fill(x, y, x + NUMBER_WIDTH, y + NUMBER_HEIGHT, 0xA0000000);
                canvas.centeredText(Text.literal("" + (place + 1)), x + NUMBER_WIDTH / 2 + 1, y + 2, Text.GREEN);
            }

            // All favorites have a star, others only while the mouse is over them
            boolean favorite = favorites.contains(entry.id());
            if (favorite || i == hovered && !selecting) {
                canvas.fill(x + cellWidth - STAR, y, x + cellWidth, y + STAR, 0xA0000000);
                boolean bright = favorite || isStar(i, mouseX, mouseY);
                canvas.centeredText(Text.literal(favorite ? "\u2605" : "\u2606"), x + cellWidth - STAR / 2, y + 2, bright ? STAR_COLOR : Text.GRAY);
            }
        }
        if (content.entries().isEmpty()) {
            boolean filtered = !search.findsEverything();
            String tab = search.tab().name().toLowerCase(Locale.ROOT);
            canvas.centeredText(Text.of(filtered ? "nothing_found" : "empty." + tab), width / 2, height / 2, Text.GRAY);
        }

        // 2. The page number, and how much space is left
        canvas.centeredText(Text.literal((content.page() + 1) + " / " + content.pages()), width / 2, height - 44, Text.WHITE);

        int quotaX = gridX + gridWidth - QUOTA_WIDTH;
        Quota quota = content.quota();
        canvas.rightText(Text.of("quota", quota.images(), quota.maxImages(), quota.megabytes(), quota.maxMegabytes()), gridX + gridWidth, 7,
                quotaColor(quota));
        if (mouseX >= quotaX && mouseX < gridX + gridWidth && mouseY >= 4 && mouseY < 18) {
            canvas.tooltip(List.of(Text.of("quota_hint").colored(Text.GRAY)), mouseX, mouseY + 12);
        }

        // 3. Details of the picture below the mouse
        if (hovered >= 0) {
            canvas.tooltip(describe(content.entries().get(hovered), !selecting && isStar(hovered, mouseX, mouseY)), mouseX, mouseY);
        }
    }

    /**
     * Helper to choose a color that warns the player if there is only little space left
     */
    private static int quotaColor(Quota quota) {
        double images = quota.maxImages() == 0 ? 1 : (double) quota.images() / quota.maxImages();
        double used = Math.max(images, quota.maxMegabytes() == 0 ? 1 : quota.megabytes() / quota.maxMegabytes());
        return used >= 1 ? Text.RED : used >= QUOTA_WARNING ? Text.YELLOW : Text.GRAY;
    }

    /**
     * A helper function to create the tooltip of a picture
     * @param star Whether the mouse is over its star
     */
    private List<Text> describe(GalleryEntry entry, boolean star) {
        if (star) return List.of(Text.of(favorites.contains(entry.id()) ? "remove_favorite" : "add_favorite"));

        List<Text> lines = new ArrayList<>();
        lines.add(Text.literal(entry.name()));
        lines.add(Text.of("owner", Text.uploaderOf(entry)).colored(Text.GRAY));
        lines.add(Text.of("pixels", entry.artwork().width(), entry.artwork().height()).colored(Text.GRAY));
        if (entry.pending()) {
            lines.add(Text.of("pending_hint").colored(Text.YELLOW));
        }
        if (!entry.tags().isEmpty()) {
            lines.add(Text.of("tags", String.join(", ", entry.tags())).colored(Text.GRAY));
        }
        if (selecting) {
            lines.add(Text.of(canChange(entry) ? "click_hint_select" : "click_hint_not_yours").colored(Text.GRAY));
            return lines;
        }
        String hint = MuteList.get().isMuted(entry) ? "click_hint_muted" : slides != null ? "click_hint_slides" : "click_hint";
        lines.add(Text.of(hint).colored(Text.GRAY));
        return lines;
    }
}
