// `MenuScreen.java`: Shows a menu of the shared code with the widgets of this Minecraft version
package com.vividpaintings.client.gui;

import cpw.mods.fml.client.config.GuiSlider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

public class MenuScreen extends GuiScreen implements MenuHost {
    // Background of menus that only cover the left side of the screen
    private static final int PANEL_COLOR = 0xC0101010;

    private static final int PLACEHOLDER_COLOR = 0xFF808080;

    // Longer hints are split into several lines
    private static final int HINT_WIDTH = 200;

    // The number of the key that closes a menu
    private static final int ESCAPE = 1;

    private final Menu menu;
    private final List<TextBox> textBoxes = new ArrayList<>();
    private final Map<GuiButton, String> hints = new IdentityHashMap<>();
    private boolean clicking;
    private boolean rebuildLater;

    public MenuScreen(Menu menu) {
        this.menu = menu;
    }

    public Menu menu() {
        return menu;
    }

    @Override
    public void initGui() {
        // Keep holding down a key working in text boxes
        Keyboard.enableRepeatEvents(true);
        textBoxes.clear();
        hints.clear();
        menu.build(this, width, height);
    }

    @Override
    public void updateScreen() {
        // Let the cursors blink
        textBoxes.forEach(GuiTextField::updateCursorCounter);
        menu.tick();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        menu.closed();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // 1. The background
        if (menu.panelWidth() > 0) {
            drawRect(0, 0, menu.panelWidth(), height, PANEL_COLOR);
        } else {
            drawDefaultBackground();
        }

        // 2. The widgets and everything else
        super.drawScreen(mouseX, mouseY, partialTicks);
        for (TextBox box : textBoxes) {
            box.drawTextBox();
            if (box.getText().isEmpty() && !box.isFocused()) {
                fontRendererObj.drawStringWithShadow(box.placeholder, box.xPosition + 4, box.yPosition + (box.height - 8) / 2, PLACEHOLDER_COLOR);
            }
        }
        menu.draw(new GameCanvas(this), mouseX, mouseY);

        // 3. The hint of the widget below the mouse, has to be last so nothing covers it
        hints.forEach((button, hint) -> {
            if (isInside(button, mouseX, mouseY)) {
                List<String> lines = new ArrayList<>();
                for (String line : hint.split("\n")) {
                    for (Object part : fontRendererObj.listFormattedStringToWidth(line, HINT_WIDTH)) {
                        lines.add((String) part);
                    }
                }
                drawHint(lines, mouseX, mouseY);
            }
        });
    }

    /**
     * Show a box next to the mouse
     */
    void drawHint(List<String> lines, int x, int y) {
        drawHoveringText(lines, x, y, fontRendererObj);
    }

    private static boolean isInside(GuiButton button, int x, int y) {
        return x >= button.xPosition && y >= button.yPosition && x < button.xPosition + button.width && y < button.yPosition + button.height;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        // 1. Is there a widget?
        boolean onWidget = buttonList.stream().anyMatch(button -> isInside((GuiButton) button, mouseX, mouseY));
        for (TextBox box : textBoxes) {
            box.mouseClicked(mouseX, mouseY, mouseButton);
            onWidget |= mouseX >= box.xPosition && mouseY >= box.yPosition && mouseX < box.xPosition + box.width && mouseY < box.yPosition + box.height;
        }

        if (onWidget) {
            // 2. Yes, Minecraft goes through all buttons, so they must not be replaced before it is finished
            clicking = true;
            super.mouseClicked(mouseX, mouseY, mouseButton);
            clicking = false;
            if (rebuildLater) {
                rebuild();
            }
        } else if (mouseButton <= 1) {
            // 3. No, then it is up to the menu
            menu.click(mouseX, mouseY, mouseButton == 0);
        }
    }

    /**
     * Called when the mouse moves, and also when one of its buttons is released
     * @param button The button, -1 if the mouse only moved
     */
    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int button) {
        super.mouseMovedOrUp(mouseX, mouseY, button);
        if (rebuildLater && button >= 0) {
            rebuild();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            menu.scroll(wheel < 0 ? 1 : -1);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button instanceof ActionButton action) {
            action.onClick.run();
        }
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == ESCAPE) {
            menu.close();
            return;
        }
        for (TextBox box : textBoxes) {
            String previous = box.getText();
            if (box.textboxKeyTyped(character, key) && !box.getText().equals(previous)) {
                box.onChange.accept(box.getText());
            }
        }
    }

    /**
     * A text box that tells when its content changes
     */
    private final class TextBox extends GuiTextField {
        private final String placeholder;
        private final Consumer<String> onChange;

        private TextBox(int x, int y, int width, int height, String placeholder, Consumer<String> onChange) {
            super(MenuScreen.this.fontRendererObj, x, y, width, height);
            this.placeholder = placeholder;
            this.onChange = onChange;
        }
    }

    /**
     * A button that knows what to do
     */
    private static class ActionButton extends GuiButton {
        protected Runnable onClick;

        private ActionButton(int x, int y, int width, int height, String label, Runnable onClick) {
            super(0, x, y, width, height, label);
            this.onClick = onClick;
        }
    }

    /**
     * A button with our own look
     */
    private final class CustomButton extends ActionButton {
        private final ButtonPainter painter;

        private CustomButton(int x, int y, int width, int height, String label, ButtonPainter painter, Runnable onClick) {
            super(x, y, width, height, label, onClick);
            this.painter = painter;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            painter.draw(new GameCanvas(MenuScreen.this), isInside(this, mouseX, mouseY));
        }
    }

    /**
     * There are no checkboxes in this version, so this is a button that shows its state
     */
    private static final class Toggle extends ActionButton {
        private boolean selected;

        private Toggle(int x, int y, int width, String label, boolean selected, Consumer<Boolean> onChange) {
            super(x, y, width, 20, label(label, selected), null);
            this.selected = selected;
            this.onClick = () -> {
                this.selected = !this.selected;
                displayString = label(label, this.selected);
                onChange.accept(this.selected);
            };
        }

        private static String label(String label, boolean selected) {
            return label + ": " + GameCanvas.translate(Text.vanilla(selected ? "options.on" : "options.off"));
        }
    }

    /**
     * The slider of Forge, limited to whole numbers
     */
    private static final class StepSlider extends GuiSlider {
        private final IntFunction<Text> label;
        private final IntConsumer onChange;
        private int current;

        private StepSlider(int x, int y, int width, int min, int max, int value, IntFunction<Text> label, IntConsumer onChange) {
            super(0, x, y, width, 20, "", "", min, max, value, false, true);
            this.label = label;
            this.onChange = onChange;
            this.current = value;
            this.displayString = GameCanvas.translate(label.apply(value));
        }

        @Override
        public void updateSlider() {
            sliderValue = Math.max(0, Math.min(1, sliderValue));
            int number = getValueInt();
            displayString = GameCanvas.translate(label.apply(number));
            // Moving the mouse a little does not change the number
            if (number != current) {
                current = number;
                onChange.accept(number);
            }
        }
    }

    /**
     * A widget of Minecraft
     */
    private final class ButtonControl implements Control {
        private final GuiButton button;

        private ButtonControl(GuiButton button) {
            this.button = button;
        }

        @Override
        public Control setEnabled(boolean enabled) {
            button.enabled = enabled;
            return this;
        }

        @Override
        public Control setLabel(Text label) {
            button.displayString = GameCanvas.translate(label);
            return this;
        }

        @Override
        public Control setHint(Text hint) {
            hints.put(button, GameCanvas.translate(hint));
            return this;
        }
    }

    @SuppressWarnings("unchecked")
    private Control add(GuiButton button) {
        buttonList.add(button);
        return new ButtonControl(button);
    }

    @Override
    public int checkboxHeight() {
        return 20;
    }

    @Override
    public Control button(int x, int y, int width, Text label, Runnable onClick) {
        return add(new ActionButton(x, y, width, 20, GameCanvas.translate(label), onClick));
    }

    @Override
    public Control textBox(int x, int y, int width, int height, Text placeholder, int maxLength, String value, Consumer<String> onChange) {
        TextBox box = new TextBox(x, y, width, height, GameCanvas.translate(placeholder), onChange);
        box.setMaxStringLength(maxLength);
        box.setText(value);
        textBoxes.add(box);
        // Text boxes are not buttons in this version, and our menus never change them
        return new ButtonControl(new GuiButton(0, x, y, width, height, ""));
    }

    @Override
    public Control slider(int x, int y, int width, int min, int max, int value, IntFunction<Text> label, IntConsumer onChange) {
        return add(new StepSlider(x, y, width, min, max, value, label, onChange));
    }

    @Override
    public Control checkbox(int x, int y, Text label, boolean value, Consumer<Boolean> onChange) {
        String translated = GameCanvas.translate(label);
        int widest = Math.max(fontRendererObj.getStringWidth(Toggle.label(translated, true)), fontRendererObj.getStringWidth(Toggle.label(translated, false)));
        return add(new Toggle(x, y, widest + 12, translated, value, onChange));
    }

    @Override
    public Control customButton(int x, int y, int width, int height, Text label, ButtonPainter painter, Runnable onClick) {
        return add(new CustomButton(x, y, width, height, GameCanvas.translate(label), painter, onClick));
    }

    @Override
    public void rebuild() {
        // The player would also lose the slider they are moving
        rebuildLater = clicking || buttonList.stream().anyMatch(button -> button instanceof StepSlider slider && slider.dragging);
        if (rebuildLater) return;

        // Remember where the player is typing
        int focused = -1;
        int cursor = 0;
        for (int i = 0; i < textBoxes.size(); i++) {
            if (textBoxes.get(i).isFocused()) {
                focused = i;
                cursor = textBoxes.get(i).getCursorPosition();
            }
        }
        setWorldAndResolution(mc, width, height);
        if (focused >= 0 && focused < textBoxes.size()) {
            textBoxes.get(focused).setFocused(true);
            textBoxes.get(focused).setCursorPosition(cursor);
        }
    }

    /**
     * This Minecraft version has no library for the dialog of the operating system, so this is the one of Java
     */
    @Override
    public void chooseFile(Text title, String[] patterns, Consumer<String> onChosen) {
        String translated = GameCanvas.translate(title);
        String[] extensions = new String[patterns.length];
        for (int i = 0; i < patterns.length; i++) {
            extensions[i] = patterns[i].replace("*.", "");
        }
        // Runs in the thread for windows of Java, so it does not freeze the game
        SwingUtilities.invokeLater(() -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(translated);
            chooser.setFileFilter(new FileNameExtensionFilter(String.join(" ", patterns), extensions));
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                File file = chooser.getSelectedFile();
                mc.func_152344_a(() -> onChosen.accept(file.getPath()));
            }
        });
    }
}
