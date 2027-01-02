// `ConfigScreens.java`: Opens the settings from the list of installed mods
package com.vividpaintings.client;

import com.vividpaintings.client.gui.ConfigMenu;
import com.vividpaintings.client.gui.MenuScreen;
import com.vividpaintings.configured.ConfiguredSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ConfigScreens {
    // The ID of the mod `Configured`, which shows the settings of all mods in the same way
    public static final String CONFIGURED = "configured";

    private ConfigScreens() {
    }

    /**
     * Create the screen with our settings
     * @param parent     The screen to go back to
     * @param configured Whether the mod `Configured` is installed. Players who have it want to see its screen everywhere
     */
    public static Screen create(Screen parent, boolean configured) {
        return configured ? ConfiguredSupport.createScreen(parent) : new MenuScreen(new ConfigMenu(() -> Minecraft.getInstance().setScreen(parent)));
    }
}
