// `ReviewMenu.java`: Lets moderators check new pictures, handle reports and manage banned images
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.ImageReport;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Shows the original file of a picture. The preview is made by the client of the uploader, so it could show something harmless instead.
 * Both are visible next to each other, as others will see the preview from far away
 */
public class ReviewMenu extends Menu {
    // Space between two buttons
    private static final int GAP = 4;

    // Height of a report in the list
    private static final int LINE = 11;

    // Height of a banned image in the list
    private static final int ROW = 24;

    // Width of the button behind each banned image
    private static final int UNBAN = 70;

    // The top of the content, below the tabs
    private static final int TOP = 46;

    // The number of characters of a hash that is enough to recognize an image
    private static final int SHORT_HASH = 12;

    // How dates are written
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.systemDefault());

    private Packets.ReviewPage.Tab tab = Packets.ReviewPage.Tab.PENDING;
    private int page;
    private Packets.ReviewPage content; // Null while it is loading
    private Packets.GalleryEdit.Action confirm; // The action that needs a second click, null if there is none
    private MenuHost.Control approve; // Null if the button is not visible
    private int firstReport; // The first visible report

    /**
     * Constructor
     * @param painting The painting whose gallery is open, null if the menu was opened in another way
     */
    public ReviewMenu(ClientPainting painting) {
        super(Text.of("review"), painting);
    }

    /**
     * Helper to get the width of the whole menu
     */
    private int total() {
        return Math.min(width - 20, 480);
    }

    /**
     * Add the tabs, the actions for the picture and the buttons to turn the pages
     */
    @Override
    protected void build() {
        int left = (width - total()) / 2;
        int third = (total() - 2 * GAP) / 3;
        approve = null;

        // 1. What to do
        for (Packets.ReviewPage.Tab value : Packets.ReviewPage.Tab.values()) {
            String key = "review." + value.name().toLowerCase(Locale.ROOT);
            Text label = switch (value) {
                case PENDING -> Text.of(key, content == null ? "..." : content.pending());
                case REPORTED -> Text.of(key, content == null ? "..." : content.reported());
                case BANNED -> Text.of(key);
            };
            host.button(left + value.ordinal() * (third + GAP), 20, third, label, () -> change(value)).setEnabled(value != tab);
        }

        // 2. The content
        if (content != null) {
            content.entry().ifPresent(entry -> addActions(entry, left));
            for (int i = 0; i < content.banned().size(); i++) {
                BannedImage image = content.banned().get(i);
                host.button(left + total() - UNBAN, TOP + i * ROW, UNBAN, Text.of("unban"), () -> {
                    PaintingClient.send(new Packets.Unban(image.hash()));
                    request();
                }).setEnabled(content.canDelete());
            }
        }

        // 3. The bottom row
        int y = height - 26;
        int quarter = (total() - 3 * GAP) / 4;
        host.button(width / 2 - 60, y, 20, Text.literal("<"), () -> turn(-1)).setEnabled(content != null && content.page() > 0);
        host.button(width / 2 + 40, y, 20, Text.literal(">"), () -> turn(1)).setEnabled(content != null && content.page() < content.pages() - 1);
        host.button(left + 3 * (quarter + GAP), y, quarter, Text.of(painting == null ? "done" : "back"), this::close);

        if (content == null) {
            request();
        }
    }

    /**
     * A helper function to add everything that can be done with a picture
     */
    private void addActions(GalleryEntry entry, int left) {
        boolean pending = tab == Packets.ReviewPage.Tab.PENDING;
        Packets.GalleryEdit.Action keep = pending ? Packets.GalleryEdit.Action.APPROVE : Packets.GalleryEdit.Action.DISMISS;
        Packets.GalleryEdit.Action[] actions = {keep, Packets.GalleryEdit.Action.DELETE, Packets.GalleryEdit.Action.PURGE, Packets.GalleryEdit.Action.BAN};
        int quarter = (total() - (actions.length - 1) * GAP) / actions.length;
        for (int i = 0; i < actions.length; i++) {
            Packets.GalleryEdit.Action action = actions[i];
            String key = "action." + action.name().toLowerCase(Locale.ROOT);
            boolean confirmed = action == confirm;
            MenuHost.Control control = host.button(left + i * (quarter + GAP), height - 50, quarter,
                    confirmed ? Text.of(key + ".confirm").colored(Text.RED) : Text.of(key), () -> {
                // Everything that can not be undone takes two clicks
                if (action != keep && !confirmed) {
                    confirm = action;
                    host.rebuild();
                    return;
                }
                PaintingClient.send(new Packets.GalleryEdit(entry.id(), action));
                request();
            });
            control.setHint(Text.of(key + ".hint")).setEnabled(action == keep || content.canDelete());
            if (pending && action == keep) {
                // Only until the original is visible, see `draw`
                approve = control.setEnabled(false);
            }
        }
    }

    /**
     * A helper function to show another tab
     */
    private void change(Packets.ReviewPage.Tab value) {
        tab = value;
        page = 0;
        content = null;
        host.rebuild();
    }

    /**
     * Show another page if it exists
     */
    private void turn(int direction) {
        if (content == null || content.page() + direction < 0 || content.page() + direction >= content.pages()) return;

        page = content.page() + direction;
        request();
    }

    private void request() {
        confirm = null;
        PaintingClient.send(new Packets.ReviewRequest(tab, page));
    }

    /**
     * Show a page that arrived from the server
     */
    public void show(Packets.ReviewPage newContent) {
        // The player could have changed the tab in the meantime
        if (newContent.tab() != tab) return;

        content = newContent;
        page = newContent.page();
        firstReport = 0;
        host.rebuild();
    }

    /**
     * Get the page that is shown
     * @return the page, null if it is still loading
     */
    public Packets.ReviewPage content() {
        return content;
    }

    /**
     * Scroll through the reports if there are many, or turn the page
     */
    @Override
    public void scroll(int direction) {
        int hidden = content == null ? 0 : content.reports().size() - reportLines();
        if (hidden > 0) {
            firstReport = Math.clamp(firstReport + direction, 0, hidden);
        } else {
            turn(direction);
        }
    }

    /**
     * Go back to the gallery, or to the game if there was none
     */
    @Override
    public void close() {
        open(painting == null ? null : new GalleryMenu(painting));
    }

    /**
     * Helper to get the number of reports that are visible at once
     */
    private int reportLines() {
        return Math.min(content.reports().size(), height < 300 ? 3 : 6);
    }

    /**
     * Draw the picture or the list, depending on the tab
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 7, Text.WHITE);
        if (content == null) {
            canvas.centeredText(Text.of("loading"), width / 2, height / 2, Text.GRAY);
            return;
        }

        canvas.centeredText(Text.literal(content.page() + 1 + " / " + content.pages()), width / 2, height - 20, Text.WHITE);
        int left = (width - total()) / 2;
        if (content.entry().isPresent()) {
            drawEntry(canvas, content.entry().get(), left, mouseX, mouseY);
        } else if (content.banned().isEmpty()) {
            canvas.centeredText(Text.of("review.empty." + tab.name().toLowerCase(Locale.ROOT)), width / 2, height / 2, Text.GRAY);
        }
        for (int i = 0; i < content.banned().size(); i++) {
            BannedImage image = content.banned().get(i);
            int y = TOP + i * ROW;
            Text name = image.name().isEmpty() ? Text.literal(image.hash()) : Text.of("banned_image", image.name(), image.uploaderName());
            canvas.shortText(name, left, y + 1, total() - UNBAN - 8, Text.WHITE);
            canvas.shortText(Text.of("banned_by", image.bannedBy(), date(image.created()), image.hash().substring(0, SHORT_HASH)),
                    left, y + 12, total() - UNBAN - 8, Text.GRAY);
        }
    }

    /**
     * Helper to get the local date and time
     */
    private static String date(long created) {
        return DATE.format(Instant.ofEpochMilli(created));
    }

    /**
     * A helper function to draw a picture with everything a moderator has to know
     */
    private void drawEntry(Canvas canvas, GalleryEntry entry, int left, int mouseX, int mouseY) {
        // 1. Who uploaded it
        Artwork artwork = entry.artwork();
        canvas.centeredText(Text.literal(entry.name()), width / 2, TOP, Text.WHITE);
        canvas.centeredText(Text.of("details", Text.uploaderOf(entry), artwork.width(), artwork.height()), width / 2, TOP + 11, Text.GRAY);

        // Tell which banned image it could be, so a moderator knows what to look for
        content.similar().ifPresent(similar -> canvas.centeredText(Text.of("similar_image",
                similar.name().isEmpty() ? similar.hash().substring(0, SHORT_HASH) : similar.name(), similar.uploaderName(), date(similar.created())),
                width / 2, TOP + 22, Text.YELLOW));

        // 2. The original, and next to it what others see from far away
        int lines = reportLines();
        int top = TOP + (content.similar().isPresent() ? 46 : 35);
        int areaHeight = height - 54 - lines * LINE - (lines > 0 ? 4 : 0) - top;
        int mainWidth = artwork.hasPreview() ? total() * 3 / 4 - GAP : total();
        canvas.centeredText(Text.of("original_file"), left + mainWidth / 2, top - 11, Text.GRAY);
        Text status = ImageView.drawOriginal(canvas, artwork, left, top, mainWidth, areaHeight);
        if (status != null) {
            canvas.centeredText(status, left + mainWidth / 2, top + areaHeight / 2 - 4, status.color());
        }
        if (artwork.hasPreview()) {
            int previewLeft = left + mainWidth + GAP;
            int previewWidth = left + total() - previewLeft;
            canvas.centeredText(Text.of("preview_file"), previewLeft + previewWidth / 2, top - 11, Text.GRAY);
            ImageView.drawPreview(canvas, artwork, previewLeft, top, previewWidth, areaHeight);
        }
        // Nobody should approve something that they did not see yet
        if (approve != null) {
            approve.setEnabled(status == null);
        }

        // 3. What is wrong with it
        List<ImageReport> reports = content.reports();
        int y = height - 54 - lines * LINE;
        for (int i = 0; i < lines; i++) {
            ImageReport report = reports.get(firstReport + i);
            int lineY = y + i * LINE;
            boolean hovered = mouseX >= left && mouseX < left + total() && mouseY >= lineY && mouseY < lineY + LINE;
            canvas.shortText(Text.of("report_line", report.reporterName(), report.reason()), left, lineY, total() - 8, hovered ? Text.WHITE : Text.GRAY);
        }
        ScrollBar.draw(canvas, left + total() - 3, y, lines * LINE, firstReport, lines, reports.size());
        int hovered = Math.floorDiv(mouseY - y, LINE);
        if (mouseX >= left && mouseX < left + total() && hovered >= 0 && hovered < lines) {
            ImageReport report = reports.get(firstReport + hovered);
            canvas.tooltip(List.of(Text.literal(report.reason()),
                    Text.of("report_from", report.reporterName(), date(report.created())).colored(Text.GRAY)), mouseX, mouseY);
        }
    }
}
