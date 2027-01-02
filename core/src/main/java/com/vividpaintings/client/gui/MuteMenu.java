// `MuteMenu.java`: Chooses which images this player does not want to see, nobody else notices any of this
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.MuteList;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Slide;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MuteMenu extends Menu {
    // Height of a row of the list
    private static final int ROW = 22;

    // Width of the button behind each row
    private static final int BUTTON = 70;

    private final boolean fromGallery;
    private final Slide slide; // What the painting showed when this menu was opened, as a slideshow goes on in the meantime
    private List<Row> rows;
    private int first; // The first visible row
    private int listTop;
    private int visible;

    /**
     * Something on the list
     */
    private record Row(Text label, Runnable remove) {
    }

    /**
     * Constructor
     * @param painting    The painting the player looks at, null if there is none
     * @param fromGallery Whether to go back to the gallery afterward
     */
    public MuteMenu(ClientPainting painting, boolean fromGallery) {
        super(Text.of("mute"), painting);
        this.fromGallery = fromGallery;
        this.slide = painting == null ? null : painting.slides().visible(painting);
    }

    /**
     * Add the buttons for the painting and for everything on the list
     */
    @Override
    protected void build() {
        MuteList list = MuteList.get();
        int total = Math.min(width - 20, 340);
        int left = (width - total) / 2;

        // 1. What is muted in general
        MuteList.Mode[] modes = MuteList.Mode.values();
        host.button(left, 22, total, Text.of("mute_mode." + list.mode().name().toLowerCase(Locale.ROOT)), () -> {
            list.setMode(modes[(list.mode().ordinal() + 1) % modes.length]);
            host.rebuild();
        }).setHint(Text.of("mute_mode_hint"));
        listTop = 50;

        // 2. The painting the player looks at
        if (slide != null && !slide.artwork().isBlank()) {
            addPainting(list, left, listTop, total);
            listTop += fromGallery ? 28 : 52;
        }

        // 3. The list
        rows = new ArrayList<>();
        for (MuteList.Uploader uploader : list.uploaders()) {
            rows.add(new Row(Text.of("muted_uploader", uploader.name()), () -> list.setUploader(uploader.id(), uploader.name(), false)));
        }
        for (MuteList.Image image : list.images()) {
            rows.add(new Row(Text.of("muted_image", image.name()), () -> list.setImage(image.hash(), image.name(), false)));
        }
        visible = Math.max(1, (height - 32 - listTop) / ROW);
        first = Math.max(0, Math.min(rows.size() - visible, first));
        for (int i = first; i < Math.min(rows.size(), first + visible); i++) {
            Row row = rows.get(i);
            host.button(left + total - BUTTON, listTop + (i - first) * ROW, BUTTON, Text.of("unmute"), () -> {
                row.remove.run();
                host.rebuild();
            });
        }
        host.button(width / 2 - 50, height - 26, 100, Text.of(fromGallery ? "back" : "done"), this::close);
    }

    /**
     * A helper function to add the buttons for the painting the player looks at
     * @param total The width of the whole menu
     */
    private void addPainting(MuteList list, int left, int y, int total) {
        // 1. In the gallery the player is already changing the painting, so there are only three buttons
        int columns = fromGallery ? 3 : 2;
        int buttonWidth = (total - (columns - 1) * 4) / columns;
        int second = left + buttonWidth + 4;

        // 2. Older paintings do not know the name of their image, but this should be enough to recognize it
        String size = (slide.uploaderName() + " " + slide.artwork().width() + "x" + slide.artwork().height()).trim();
        String name = slide.name().isEmpty() ? size : slide.name();
        boolean imageMuted = list.hasImage(slide.artwork());
        host.button(left, y, buttonWidth, Text.of(imageMuted ? "unmute_image" : "mute_image"), () -> {
            list.setImage(slide.artwork().hash(), name, !imageMuted);
            host.rebuild();
        }).setHint(Text.of("mute_image_hint"));

        // 3. It is not possible to mute yourself, and very old paintings do not know who uploaded their image
        boolean uploaderMuted = list.hasUploader(slide.uploader());
        boolean possible = !slide.uploader().equals(Slide.NOBODY) && !slide.uploader().equals(PaintingClient.platform().playerId());
        host.button(second, y, buttonWidth, Text.of(uploaderMuted ? "unmute_uploader" : "mute_uploader"), () -> {
            list.setUploader(slide.uploader(), slide.uploaderName(), !uploaderMuted);
            host.rebuild();
        }).setHint(possible ? Text.of("mute_uploader_hint", slide.uploaderName()) : Text.of("mute_uploader_impossible"))
                .setEnabled(possible || uploaderMuted);

        // 4. Muting only helps this player, so also offer to do something for everyone
        host.button(fromGallery ? second + buttonWidth + 4 : left, fromGallery ? y : y + 24, buttonWidth, Text.of("report"),
                        () -> open(new ReportMenu(this, painting, slide)))
                .setHint(Text.of("report_hint")).setEnabled(!slide.uploader().equals(PaintingClient.platform().playerId()));
        if (fromGallery) return;

        // 5. A click with an empty hand can turn the page of a slideshow, then this is another way to the menu of the painting
        boolean locked = painting.state().data().locked();
        host.button(second, y + 24, buttonWidth, Text.of("edit_painting"), () -> {
            // The server answers with an error above the hotbar if the player is not allowed to do this
            open(null);
            PaintingClient.send(new Packets.MenuRequest(painting.entityId()));
        }).setHint(Text.of(locked ? "edit_locked_hint" : "edit_painting_hint")).setEnabled(!locked);
    }

    /**
     * Scroll through the list
     */
    @Override
    public void scroll(int direction) {
        first += direction;
        host.rebuild();
    }

    /**
     * Go back to the gallery, or to the game if the menu was opened with the key
     */
    @Override
    public void close() {
        open(fromGallery ? new GalleryMenu(painting) : null);
    }

    /**
     * Draw the names on the list
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        int total = Math.min(width - 20, 340);
        int left = (width - total) / 2;
        for (int i = first; i < Math.min(rows.size(), first + visible); i++) {
            canvas.shortText(rows.get(i).label, left, listTop + (i - first) * ROW + 6, total - BUTTON - 8, Text.WHITE);
        }
        if (rows.isEmpty()) {
            canvas.centeredText(Text.of("nothing_muted"), width / 2, listTop + 10, Text.GRAY);
        }
        ScrollBar.draw(canvas, left + total + 4, listTop, visible * ROW - 2, first, visible, rows.size());
    }
}
