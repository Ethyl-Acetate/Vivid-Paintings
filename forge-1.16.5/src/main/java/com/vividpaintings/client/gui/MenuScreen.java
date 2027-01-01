// `MenuScreen.java`: Shows a menu of the shared code with the widgets of this Minecraft version
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.Widget;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.ITextComponent;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public class MenuScreen extends Screen implements MenuHost {
    // Background of menus that only cover the left side of the screen
    private static final int PANEL_COLOR = 0xC0101010;

    // Longer hints are split into several lines
    private static final int HINT_WIDTH = 170;

    private final Menu menu;
    private final List<HintBox> textBoxes = new ArrayList<>();

    // Widgets have no hints in this Minecraft version, so we draw them ourselves
    private final Map<Widget, ITextComponent> hints = new IdentityHashMap<>();

    public MenuScreen(Menu menu) {
        super(GameCanvas.translate(menu.title()));
        this.menu = menu;
    }

    public Menu menu() {
        return menu;
    }

    @Override
    protected void init() {
        // Keep holding down a key working in text boxes, Minecraft turns it off by default
        minecraft.keyboardHandler.setSendRepeatsToGui(true);
        textBoxes.clear();
        hints.clear();
        menu.build(this, width, height);
    }

    @Override
    public void tick() {
        // Let the cursors blink
        textBoxes.forEach(HintBox::tick);
        menu.tick();
    }

    @Override
    public void onClose() {
        menu.close();
    }

    @Override
    public void removed() {
        minecraft.keyboardHandler.setSendRepeatsToGui(false);
        menu.closed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        // 1. The background
        if (menu.panelWidth() > 0) {
            fill(poses, 0, 0, menu.panelWidth(), height, PANEL_COLOR);
        } else {
            renderBackground(poses);
        }

        // 2. The widgets and everything else
        super.render(poses, mouseX, mouseY, partialTick);
        menu.draw(new GameCanvas(this, poses), mouseX, mouseY);

        // 3. The hint of the widget below the mouse, has to be last so nothing covers it
        for (Widget widget : buttons) {
            ITextComponent hint = hints.get(widget);
            boolean hovered = mouseX >= widget.x && mouseY >= widget.y &&
                              mouseX < widget.x + widget.getWidth() && mouseY < widget.y + widget.getHeight();
            if (hint != null && hovered) {
                renderTooltip(poses, font.split(hint, HINT_WIDTH), mouseX, mouseY);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        // Only the left and the right mouse button
        return button <= 1 && menu.click(mouseX, mouseY, button == 0);
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) {
            menu.dropFile(paths.get(0).toString());
        }
    }

    /**
     * A widget of Minecraft
     */
    private final class WidgetControl implements Control {
        private final Widget widget;

        private WidgetControl(Widget widget) {
            this.widget = widget;
        }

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
            hints.put(widget, GameCanvas.translate(hint));
            return this;
        }
    }

    private Control add(Widget widget) {
        return new WidgetControl(addButton(widget));
    }

    @Override
    public int checkboxHeight() {
        return Toggle.BOX;
    }

    @Override
    public Control button(int x, int y, int width, Text label, Runnable onClick) {
        return add(new Button(x, y, width, 20, GameCanvas.translate(label), button -> onClick.run()));
    }

    @Override
    public Control textBox(int x, int y, int width, int height, Text placeholder, int maxLength, String value, Consumer<String> onChange) {
        HintBox box = new HintBox(font, x, y, width, height, GameCanvas.translate(placeholder));
        box.setMaxLength(maxLength);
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
        return add(new Toggle(x, y, font, GameCanvas.translate(label), value, onChange::accept));
    }

    @Override
    public Control customButton(int x, int y, int width, int height, Text label, ButtonPainter painter, Runnable onClick) {
        return add(new CustomButton(x, y, width, height, GameCanvas.translate(label), painter, onClick));
    }

    /**
     * A button with our own look
     */
    private final class CustomButton extends Button {
        private final ButtonPainter painter;

        private CustomButton(int x, int y, int width, int height, ITextComponent label, ButtonPainter painter, Runnable onClick) {
            super(x, y, width, height, label, button -> onClick.run());
            this.painter = painter;
        }

        @Override
        public void renderButton(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
            painter.draw(new GameCanvas(MenuScreen.this, poses), isHovered());
        }
    }

    @Override
    public void rebuild() {
        // Remember where the player is typing
        HintBox previous = getFocused() instanceof HintBox box && box.isFocused() ? box : null;
        int index = textBoxes.indexOf(previous);
        init(minecraft, width, height);

        if (previous != null && index >= 0 && index < textBoxes.size()) {
            HintBox box = textBoxes.get(index);
            setFocused(box);
            box.setFocus(true);
            box.moveCursorTo(previous.getCursorPosition());
        }
    }

    @Override
    public void chooseFile(Text title, String[] patterns, Consumer<String> onChosen) {
        String translated = GameCanvas.translate(title).getString();
        // The dialog blocks until it is closed, so it needs its own thread to not freeze the game
        Thread.ofPlatform().daemon().name("Vivid Paintings file dialog").start(() -> {
            String file;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer pointers = stack.mallocPointer(patterns.length);
                for (String pattern : patterns) {
                    pointers.put(stack.UTF8(pattern));
                }
                file = TinyFileDialogs.tinyfd_openFileDialog(translated, null, pointers.flip(), null, false);
            }
            if (file != null) {
                minecraft.execute(() -> onChosen.accept(file));
            }
        });
    }
}
