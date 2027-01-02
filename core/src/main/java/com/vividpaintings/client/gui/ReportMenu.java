// `ReportMenu.java`: Tells the moderators that there is something wrong with an image
package com.vividpaintings.client.gui;

import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.ImageReport;
import com.vividpaintings.painting.Slide;

import java.util.Optional;

public class ReportMenu extends Menu {
    private final Menu parent;
    private final GalleryEntry entry; // Null to report an image on the painting
    private final Slide slide; // The image on the painting, null to report a picture of the gallery
    private MenuHost.Control send;
    private String reason = "";
    private boolean waiting; // Whether the server did not answer yet
    private Text result; // The answer of the server, null if there is none yet
    private boolean accepted;

    private ReportMenu(Menu parent, ClientPainting painting, GalleryEntry entry, Slide slide) {
        super(Text.of("report"), painting);
        this.parent = parent;
        this.entry = entry;
        this.slide = slide;
    }

    /**
     * Constructor
     * <br>Reports a picture of the gallery
     * @param parent   The menu to go back to
     * @param painting The painting whose menu is open
     */
    public ReportMenu(Menu parent, ClientPainting painting, GalleryEntry entry) {
        this(parent, painting, entry, null);
    }

    /**
     * Constructor
     * <br>Reports an image on the painting, see above
     */
    public ReportMenu(Menu parent, ClientPainting painting, Slide slide) {
        this(parent, painting, null, slide);
    }

    /**
     * Add the text box and the buttons, after a successful report there is nothing left to do
     */
    @Override
    protected void build() {
        int total = Math.min(width - 20, 300);
        int left = (width - total) / 2;
        int half = (total - 4) / 2;
        int y = height - 26;
        if (accepted) {
            host.button(width / 2 - 50, y, 100, Text.of("back"), this::close);
            return;
        }

        host.textBox(left + 1, 39, total - 2, 18, Text.of("report_example"), ImageReport.MAX_REASON, reason, value -> {
            reason = value;
            send.setEnabled(canSend());
        });
        send = host.button(left, y, half, Text.of("report_send"), this::send).setEnabled(canSend());
        host.button(left + half + 4, y, half, Text.of("cancel"), this::close);
    }

    private boolean canSend() {
        return !waiting && !reason.trim().isEmpty();
    }

    /**
     * Send the report to the server, which always answers
     */
    private void send() {
        waiting = true;
        int entity = painting == null ? 0 : painting.entityId();
        String image = slide == null ? "" : slide.artwork().hash();
        PaintingClient.send(new Packets.Report(Optional.ofNullable(entry).map(GalleryEntry::id), entity, image, reason));
        host.rebuild();
    }

    /**
     * Show the answer of the server
     */
    public void show(Packets.ReportResult answer) {
        waiting = false;
        accepted = answer.error().isEmpty();
        result = accepted ? Text.of("report_sent") : Text.error(answer.error());
        host.rebuild();
    }

    /**
     * Go back, the report is not sent if it is not finished
     */
    @Override
    public void close() {
        open(parent);
    }

    /**
     * Draw the image that is meant, so nobody reports the wrong one
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        if (!accepted) {
            canvas.text(Text.of("report_reason"), (width - Math.min(width - 20, 300)) / 2, 28, Text.GRAY);
        }
        if (result != null) {
            canvas.centeredText(result, width / 2, 62, accepted ? Text.GREEN : Text.RED);
        }
        if (entry != null) {
            ImageView.drawEntry(canvas, entry, 20, 76, width - 40, height - 108);
        } else {
            ImageView.draw(canvas, slide.artwork(), 20, 76, width - 40, height - 108);
        }
    }
}
