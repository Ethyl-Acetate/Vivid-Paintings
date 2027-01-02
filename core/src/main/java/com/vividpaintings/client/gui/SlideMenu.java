// `SlideMenu.java`: Chooses the images of a slideshow, their order and when to switch between them
package com.vividpaintings.client.gui;

import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

public class SlideMenu extends Menu {
    // The intervals the player can choose from, in ticks. Most of them are easy to read in seconds or minutes
    private static final int[] INTERVALS = {1, 2, 5, 10, 15, 20, 30, 40, 60, 100, 200, 300, 400, 600, 1200, 2400, 6000, 12000, 36000, 72000};

    private static final int TICKS_PER_SECOND = 20;
    private static final int TICKS_PER_MINUTE = 60 * TICKS_PER_SECOND;

    // All images are visible at once
    private static final int COLUMNS = 4;
    private static final int ROWS = Slideshow.MAX_SLIDES / COLUMNS;

    // Space between two images
    private static final int GAP = 2;

    private static final int CELL_WIDTH = (StyleMenu.INNER - (COLUMNS - 1) * GAP) / COLUMNS;

    // Where the images start, and the height of the buttons below them including some space
    private static final int TOP = 66;
    private static final int BOTTOM = 50;

    // The size of the number on each image
    private static final int NUMBER_WIDTH = 15;
    private static final int NUMBER_HEIGHT = 11;

    private final StyleEditor editor;
    private int selected; // The number of the image that the buttons change

    public SlideMenu(StyleEditor editor) {
        super(Text.of("slides"), editor.painting());
        this.editor = editor;
    }

    @Override
    protected void build() {
        List<Slide> slides = editor.slides();
        Slideshow slideshow = editor.slideshow();
        selected = Math.max(0, Math.min(slides.size() - 1, selected));

        // 1. When to switch to the next image
        Slideshow.Mode[] modes = Slideshow.Mode.values();
        host.button(StyleMenu.MARGIN, 20, StyleMenu.INNER, Text.of("slide_mode." + slideshow.mode().name().toLowerCase(Locale.ROOT)), () -> {
            editor.setSlides(slides, modes[(slideshow.mode().ordinal() + 1) % modes.length], slideshow.interval());
            host.rebuild();
        }).setHint(Text.of("slide_mode_hint"));
        int[] intervals = intervals(painting.fastestSlides());
        host.slider(StyleMenu.MARGIN, 42, StyleMenu.INNER, 0, intervals.length - 1, closest(intervals, slideshow.interval()),
                        v -> describe(intervals[v]), v -> editor.setSlides(editor.slides(), editor.slideshow().mode(), intervals[v]))
                .setHint(Text.of("slide_interval_hint")).setEnabled(slideshow.mode() == Slideshow.Mode.TIMER);

        // 2. The images
        int cellHeight = Math.min(CELL_WIDTH, (height - TOP - BOTTOM - (ROWS - 1) * GAP) / ROWS);
        for (int i = 0; i < slides.size(); i++) {
            addSlide(i, slides.get(i), StyleMenu.MARGIN + i % COLUMNS * (CELL_WIDTH + GAP), TOP + i / COLUMNS * (cellHeight + GAP), cellHeight);
        }

        // 3. What to do with the selected one. A painting without any image is not a slideshow, so the last one has to stay
        int y = height - 48;
        host.button(StyleMenu.MARGIN, y, 20, Text.literal("\u2190"), () -> move(-1)).setHint(Text.of("slide_earlier")).setEnabled(selected > 0);
        host.button(StyleMenu.MARGIN + 22, y, 20, Text.literal("\u2192"), () -> move(1)).setHint(Text.of("slide_later"))
                .setEnabled(selected < slides.size() - 1);
        int buttonWidth = (StyleMenu.INNER - 48) / 2;
        host.button(StyleMenu.MARGIN + 46, y, buttonWidth, Text.of("remove"), this::remove).setEnabled(slides.size() > 1);
        host.button(StyleMenu.MARGIN + StyleMenu.INNER - buttonWidth, y, buttonWidth, Text.of("add_slides"), this::add)
                .setHint(Text.of("add_slides_hint", Slideshow.MAX_SLIDES)).setEnabled(!editor.isFull());

        // 4. Other menus
        host.button(StyleMenu.MARGIN, height - 24, StyleMenu.HALF, Text.of("back"), this::close);
        host.button(StyleMenu.SECOND, height - 24, StyleMenu.HALF, Text.of("done"), () -> open(null));
    }

    /**
     * A helper function to add a button that shows one of the images
     */
    private void addSlide(int index, Slide slide, int x, int y, int cellHeight) {
        Text number = Text.literal(number(index));
        // Very old paintings do not know who uploaded their image
        Text hint = slide.uploaderName().isEmpty() ? Text.of("pixels", slide.artwork().width(), slide.artwork().height()) :
                Text.of("details", slide.uploaderName(), slide.artwork().width(), slide.artwork().height());
        host.customButton(x, y, CELL_WIDTH, cellHeight, number, (canvas, hovered) -> {
            canvas.fill(x, y, x + CELL_WIDTH, y + cellHeight, index == selected ? 0xFFFFFFFF : hovered ? 0xFFAAAAAA : 0xFF303030);
            canvas.fill(x + 1, y + 1, x + CELL_WIDTH - 1, y + cellHeight - 1, 0xFF101010);
            ImageView.drawSlide(canvas, slide, x + 1, y + 1, CELL_WIDTH - 2, cellHeight - 2);
            canvas.fill(x + 1, y + 1, x + 1 + NUMBER_WIDTH, y + 1 + NUMBER_HEIGHT, 0xA0000000);
            canvas.centeredText(number, x + 2 + NUMBER_WIDTH / 2, y + 3, Text.WHITE);
        }, () -> {
            selected = index;
            host.rebuild();
        }).setHint(hint);
    }

    /**
     * Helper to get the number on an image, which is the strength of its signal if that decides which image is visible
     */
    private String number(int index) {
        return String.valueOf(editor.slideshow().mode() == Slideshow.Mode.SIGNAL ? index : index + 1);
    }

    /**
     * A helper function to find all intervals that the server allows
     * @param fastest The shortest one in ticks
     */
    private static int[] intervals(int fastest) {
        IntStream allowed = IntStream.of(INTERVALS).filter(interval -> interval > fastest);
        return IntStream.concat(IntStream.of(fastest), allowed).toArray();
    }

    /**
     * Helper to find the last interval that is not longer than the current one
     * @return its index
     */
    private static int closest(int[] intervals, int current) {
        int index = 0;
        while (index + 1 < intervals.length && intervals[index + 1] <= current) {
            index++;
        }
        return index;
    }

    /**
     * Helper to describe an interval
     */
    private static Text describe(int ticks) {
        if (ticks >= TICKS_PER_MINUTE && ticks % TICKS_PER_MINUTE == 0) return Text.of("slide_minutes", ticks / TICKS_PER_MINUTE);

        // Whole numbers need no decimal places
        double seconds = (double) ticks / TICKS_PER_SECOND;
        return Text.of("slide_seconds", ticks % TICKS_PER_SECOND == 0 ? String.valueOf(ticks / TICKS_PER_SECOND) : String.valueOf(seconds));
    }

    /**
     * A helper function to change the images without changing anything else
     */
    private void change(List<Slide> slides) {
        // Only the first image decides about the shape of the painting, so it needs a fitting size if it is a new one
        Slide first = slides.get(0);
        boolean sameFirst = first.artwork().equals(editor.artwork());
        editor.setSlides(slides, editor.slideshow().mode(), editor.slideshow().interval());
        PaintingStyle style = editor.style();
        if (!sameFirst && style.alignment() == PaintingStyle.Alignment.FIT) {
            editor.apply(style.fittedTo(first.artwork(), Math.max(style.width(), style.height())));
        }
        host.rebuild();
    }

    /**
     * A helper function to move the selected image, it stays selected
     */
    private void move(int direction) {
        List<Slide> slides = editor.slides();
        Collections.swap(slides, selected, selected + direction);
        selected += direction;
        change(slides);
    }

    private void remove() {
        List<Slide> slides = editor.slides();
        slides.remove(selected);
        change(slides);
    }

    /**
     * A helper function to let the player choose more pictures in the gallery
     */
    private void add() {
        this.slides = editor;
        open(new GalleryMenu(painting));
    }

    /**
     * Handle the answer of the server
     */
    @Override
    public void edited(Packets.PaintingEdited result) {
        if (editor.receive(result)) {
            // Show which images the painting really has
            host.rebuild();
        }
    }

    @Override
    public void tick() {
        super.tick();
        editor.tick();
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

    /**
     * Draw the title and the number of images
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.text(title(), StyleMenu.MARGIN, 7, Text.WHITE);
        canvas.centeredText(Text.literal(editor.slides().size() + " / " + Slideshow.MAX_SLIDES), StyleMenu.PANEL - 30, 7, Text.GRAY);
    }
}
