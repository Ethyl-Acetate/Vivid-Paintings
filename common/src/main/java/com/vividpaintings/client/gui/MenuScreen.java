// `MenuScreen.java`: Shows a menu of the shared code with the widgets of this Minecraft version
package com.vividpaintings.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public class MenuScreen extends Screen implements MenuHost {
    // Background of menus that only cover the left side of the screen
    private static final int PANEL_COLOR = 0xC0101010;

    // The box itself has a height of 17
    private static final int CHECKBOX_HEIGHT = 18;

    private final Menu menu;
    private final List<EditBox> textBoxes = new ArrayList<>();
    private boolean rebuildLater;
    private boolean dragsMenu; // Whether the left mouse button is pressed on something that is not a widget

    public MenuScreen(Menu menu) {
        super(GameCanvas.translate(menu.title()));
        this.menu = menu;
    }

    public Menu menu() {
        return menu;
    }

    @Override
    protected void init() {
        textBoxes.clear();
        menu.build(this, width, height);
    }

    @Override
    public void tick() {
        menu.tick();
    }

    @Override
    public void onClose() {
        menu.close();
    }

    @Override
    public void removed() {
        menu.closed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (menu.panelWidth() > 0) {
            graphics.fill(0, 0, menu.panelWidth(), height, PANEL_COLOR);
        } else {
            super.renderBackground(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        menu.draw(new GameCanvas(graphics), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        // Only the left and the right mouse button
        boolean used = button <= 1 && menu.click(mouseX, mouseY, button == 0);
        dragsMenu = used && button == 0;
        return used;
    }

    /**
     * Only the menu gets the mouse if the player pressed the button there, not on a widget
     */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double distanceX, double distanceY) {
        if (!dragsMenu || button != 0) return super.mouseDragged(mouseX, mouseY, button, distanceX, distanceY);

        menu.drag(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean result = super.mouseReleased(mouseX, mouseY, button);
        if (button == 0) {
            dragsMenu = false;
        }
        if (rebuildLater && !isDragging()) {
            rebuild();
        }
        return result;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        if (scrollY != 0) {
            menu.scroll(scrollY < 0 ? 1 : -1);
        }
        return true;
    }

    /**
     * Let the menu handle images from the clipboard, text boxes still get copied text
     */
    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (isPaste(key)) {
            String text = minecraft.keyboardHandler.getClipboard();
            // Text boxes only understand text, everything else is for the menu
            boolean typing = getFocused() instanceof EditBox box && box.canConsumeInput();
            if (text.isEmpty() || !typing) {
                menu.paste(text);
                return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    /**
     * Let the menu handle all files that were dropped on the window
     */
    @Override
    public void onFilesDrop(List<Path> paths) {
        menu.dropFiles(paths.stream().map(Path::toString).toList());
    }

    /**
     * A widget of Minecraft
     */
    private record WidgetControl(AbstractWidget widget) implements Control {
        @Override
        public Control setEnabled(boolean enabled) {
            widget.active = enabled;
            return this;
        }

        @Override
        public Control setLabel(Text label) {
            widget.setMessage(GameCanvas.translate(label));
            return this;
        }

        @Override
        public Control setHint(Text hint) {
            widget.setTooltip(Tooltip.create(GameCanvas.translate(hint)));
            return this;
        }
    }

    private Control add(AbstractWidget widget) {
        return new WidgetControl(addRenderableWidget(widget));
    }

    @Override
    public int checkboxHeight() {
        return CHECKBOX_HEIGHT;
    }

    @Override
    public Control button(int x, int y, int width, Text label, Runnable onClick) {
        return add(Button.builder(GameCanvas.translate(label), button -> onClick.run()).bounds(x, y, width, 20).build());
    }

    @Override
    public Control textBox(int x, int y, int width, int height, Text placeholder, int maxLength, String value, Consumer<String> onChange) {
        Component hint = GameCanvas.translate(placeholder);
        EditBox box = new EditBox(font, x, y, width, height, hint);
        box.setMaxLength(maxLength);
        box.setHint(hint);
        box.setValue(value);
        box.setResponder(onChange);
        textBoxes.add(box);
        return add(box);
    }

    @Override
    public Control slider(int x, int y, int width, int min, int max, int value, IntFunction<Text> label, IntConsumer onChange) {
        return add(new StepSlider(x, y, width, min, max, value, number -> GameCanvas.translate(label.apply(number)), onChange));
    }

    @Override
    public Control checkbox(int x, int y, Text label, boolean value, Consumer<Boolean> onChange) {
        return add(Checkbox.builder(GameCanvas.translate(label), font).pos(x, y).selected(value)
                .onValueChange((box, selected) -> onChange.accept(selected)).build());
    }

    @Override
    public Control customButton(int x, int y, int width, int height, Text label, ButtonPainter painter, Runnable onClick) {
        return add(new CustomButton(x, y, width, height, GameCanvas.translate(label), painter, onClick));
    }

    /**
     * A button with our own look
     */
    private static final class CustomButton extends Button {
        private final ButtonPainter painter;

        private CustomButton(int x, int y, int width, int height, Component label, ButtonPainter painter, Runnable onClick) {
            super(x, y, width, height, label, button -> onClick.run(), DEFAULT_NARRATION);
            this.painter = painter;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            painter.draw(new GameCanvas(graphics), isHovered());
        }
    }

    @Override
    public void rebuild() {
        // The player would lose the slider they are moving
        rebuildLater = isDragging();
        if (rebuildLater) return;

        // Remember where the player is typing
        EditBox previous = getFocused() instanceof EditBox box ? box : null;
        int index = textBoxes.indexOf(previous);
        rebuildWidgets();

        if (previous != null && index >= 0 && index < textBoxes.size()) {
            EditBox box = textBoxes.get(index);
            setFocused(box);
            box.moveCursorTo(previous.getCursorPosition(), false);
        }
    }

    /**
     * Show the dialog of the operating system, in the background as it blocks until it is closed
     */
    @Override
    public void chooseFiles(Text title, String[] patterns, Path folder, Consumer<List<String>> onChosen) {
        String translated = GameCanvas.translate(title).getString();
        // Without the separator at the end the library would take it for the name of a file
        String start = folder == null ? null : folder.toAbsolutePath().normalize() + File.separator;
        // The dialog blocks until it is closed, so it needs its own thread to not freeze the game
        Thread.ofPlatform().daemon().name("Vivid Paintings file dialog").start(() -> {
            String files;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer pointers = stack.mallocPointer(patterns.length);
                for (String pattern : patterns) {
                    pointers.put(stack.UTF8(pattern));
                }
                files = TinyFileDialogs.tinyfd_openFileDialog(translated, start, pointers.flip(), null, true);
            }
            if (files != null) {
                // This is how the library separates several files
                List<String> paths = List.of(files.split("\\|"));
                minecraft.execute(() -> onChosen.accept(paths));
            }
        });
    }
}
