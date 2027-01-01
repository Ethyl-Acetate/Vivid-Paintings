// `HintBox.java`: A text box that explains what to enter while it is empty
package com.vividpaintings.client.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.util.text.ITextComponent;

public class HintBox extends TextFieldWidget {
    // The same gray that Minecraft uses for suggestions
    private static final int HINT_COLOR = 0xFF808080;

    private final FontRenderer font;

    public HintBox(FontRenderer font, int x, int y, int width, int height, ITextComponent hint) {
        super(font, x, y, width, height, hint);
        this.font = font;
    }

    @Override
    public void renderButton(MatrixStack poses, int mouseX, int mouseY, float partialTick) {
        super.renderButton(poses, mouseX, mouseY, partialTick);
        if (getValue().isEmpty() && !isFocused()) {
            drawString(poses, font, getMessage(), x + 4, y + (height - 8) / 2, HINT_COLOR);
        }
    }
}
