// `GalleryScreen.java`: The main menu of a painting, lists all uploaded pictures
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.vividpaintings.GalleryEntry;
import com.vividpaintings.Platform;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.StringTextComponent;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class GalleryScreen extends PaintingScreen {
    private static final int COLUMNS = 6;
    private static final int ROWS = Payloads.GalleryPage.SIZE / COLUMNS;

    // Space between two pictures
    private static final int GAP = 4;

    // Ticks to wait after the last key press before searching
    private static final int SEARCH_DELAY = 6;

    // Kept while the game is running, so the menu opens where it was left
    private static boolean mine;
    private static String query = "";
    private static int page;

    private Payloads.GalleryPage content;
    private HintBox search;
    private int searchTimer;
    private int cellWidth;
    private int cellHeight;
    private int gridX;
    private int gridY;

    public GalleryScreen(PaintingEntity painting) {
        super(text("gallery"), painting);
    }

    @Override
    protected void init() {
        super.init();

        // 1. Calculate the size of the grid
        int gridWidth = Math.min(width - 40, 480);
        gridX = (width - gridWidth) / 2;
        gridY = 48;
        cellWidth = (gridWidth - (COLUMNS - 1) * GAP) / COLUMNS;
        cellHeight = Math.max(20, Math.min(cellWidth, (height - gridY - 58 - (ROWS - 1) * GAP) / ROWS));

        // 2. The top row
        Button all = addButton(new Button(gridX, 22, 70, 20, text("all"), button -> selectTab(false)));
        Button own = addButton(new Button(gridX + 74, 22, 70, 20, text("mine"), button -> selectTab(true)));
        all.active = mine;
        own.active = !mine;

        search = addButton(new HintBox(font, gridX + 150, 23, gridWidth - 151, 18, text("search")));
        search.setMaxLength(Payloads.MAX_QUERY);
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            page = 0;
            searchTimer = SEARCH_DELAY;
        });

        // 3. The bottom rows
        int y = height - 26;
        boolean loaded = content != null;
        Button previous = addButton(new Button(width / 2 - 60, y - 24, 20, 20, new StringTextComponent("<"), button -> turn(-1)));
        Button next = addButton(new Button(width / 2 + 40, y - 24, 20, 20, new StringTextComponent(">"), button -> turn(1)));
        previous.active = loaded && content.page() > 0;
        next.active = loaded && content.page() < content.pages() - 1;

        Button upload = addButton(new Button(width / 2 - 154, y, 100, 20, text("upload"), button -> minecraft.setScreen(new UploadScreen(painting, content))));
        upload.active = loaded && content.canUpload();
        addButton(new Button(width / 2 - 50, y, 100, 20, text("style"), button -> minecraft.setScreen(new StyleScreen(painting, painting.getArtwork(), painting.getStyle()))));
        addButton(new Button(width / 2 + 54, y, 100, 20, text("done"), button -> onClose()));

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
        Platform.get().sendToServer(new Payloads.GalleryRequest(query, mine, page));
    }

    /**
     * Show a page that arrived from the server
     */
    public void show(Payloads.GalleryPage newContent) {
        content = newContent;
        page = newContent.page();

        // Rebuilding the buttons would interrupt typing, so restore the search box afterwards
        boolean typing = search != null && search.isFocused();
        rebuildWidgets();
        if (typing) {
            setFocused(search);
            search.setFocus(true);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (searchTimer > 0 && --searchTimer == 0) {
            request();
        }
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
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;

        GalleryEntry entry = entryAt(mouseX, mouseY);
        if (entry == null) return false;

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            use(entry);
        } else {
            minecraft.setScreen(new EntryScreen(painting, entry, content.moderator()));
        }
        return true;
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        super.render(poses, mouseX, mouseY, partialTick);
        drawCenteredString(poses, font, title, width / 2, 8, WHITE);

        if (content == null) {
            drawCenteredString(poses, font, text("loading"), width / 2, height / 2, GRAY);
            return;
        }

        // 1. The pictures
        GalleryEntry hovered = entryAt(mouseX, mouseY);
        for (int i = 0; i < content.entries().size(); i++) {
            GalleryEntry entry = content.entries().get(i);
            int x = gridX + i % COLUMNS * (cellWidth + GAP);
            int y = gridY + i / COLUMNS * (cellHeight + GAP);
            fill(poses, x, y, x + cellWidth, y + cellHeight, entry == hovered ? 0x80FFFFFF : 0x60000000);
            GuiImage.draw(poses, entry.artwork(), x + 2, y + 2, cellWidth - 4, cellHeight - 4);
        }
        if (content.entries().isEmpty()) {
            drawCenteredString(poses, font, text(query.isEmpty() ? "empty" : "nothing_found"), width / 2, height / 2, GRAY);
        }

        // 2. The page number
        drawCenteredString(poses, font, (content.page() + 1) + " / " + content.pages(), width / 2, height - 44, WHITE);

        // 3. Details of the picture below the mouse
        if (hovered != null) {
            renderComponentTooltip(poses, List.of(
                    new StringTextComponent(hovered.name()),
                    colored(text("owner", hovered.ownerName()), GRAY),
                    colored(text("pixels", hovered.artwork().width(), hovered.artwork().height()), GRAY),
                    colored(text("click_hint"), GRAY)), mouseX, mouseY);
        }
    }
}
