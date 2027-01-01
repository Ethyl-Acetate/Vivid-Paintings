// `EmptyScreen.java`: An invisible menu, so the game does not grab the mouse during the test
package com.vividpaintings.selftest;

import net.minecraft.client.gui.GuiScreen;

final class EmptyScreen extends GuiScreen {
    /**
     * Draws nothing, not even a dark background
     */
    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
