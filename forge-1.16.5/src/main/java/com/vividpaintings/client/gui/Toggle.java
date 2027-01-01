// `Toggle.java`: A checkbox that tells when it was clicked
package com.vividpaintings.client.gui;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.widget.button.CheckboxButton;
import net.minecraft.util.text.ITextComponent;

public class Toggle extends CheckboxButton {
    // The side length of the box
    private static final int BOX = 20;

    // Space between the box and its label
    private static final int GAP = 4;

    private final BooleanConsumer onChange;

    public Toggle(int x, int y, FontRenderer font, ITextComponent label, boolean selected, BooleanConsumer onChange) {
        super(x, y, BOX + GAP + font.width(label), BOX, label, selected);
        this.onChange = onChange;
    }

    @Override
    public void onPress() {
        super.onPress();
        onChange.accept(selected());
    }
}
