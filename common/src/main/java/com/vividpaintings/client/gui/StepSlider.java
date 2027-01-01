// `StepSlider.java`: A slider for whole numbers
package com.vividpaintings.client.gui;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public class StepSlider extends AbstractSliderButton {
    private final int min;
    private final int max;
    private final IntFunction<Component> label;
    private final IntConsumer onChange;
    private int current;

    public StepSlider(int x, int y, int width, int min, int max, int current, IntFunction<Component> label, IntConsumer onChange) {
        super(x, y, width, 20, label.apply(current), (double) (current - min) / (max - min));
        this.min = min;
        this.max = max;
        this.current = current;
        this.label = label;
        this.onChange = onChange;
    }

    @Override
    protected void updateMessage() {
        setMessage(label.apply(number()));
    }

    /**
     * Only report real changes, moving the mouse a little does not change the number
     */
    @Override
    protected void applyValue() {
        int number = number();
        if (number != current) {
            current = number;
            onChange.accept(number);
        }
    }

    private int number() {
        return min + (int) Math.round(value * (max - min));
    }
}
