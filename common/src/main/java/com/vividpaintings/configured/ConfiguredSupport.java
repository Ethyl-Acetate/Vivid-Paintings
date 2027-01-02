// `ConfiguredSupport.java`: Shows our settings in the mod `Configured`, which finds this class through the description of our mod
package com.vividpaintings.configured;

import com.mrcrayfish.configured.api.ConfigType;
import com.mrcrayfish.configured.api.IModConfig;
import com.mrcrayfish.configured.api.IModConfigProvider;
import com.mrcrayfish.configured.api.ModContext;
import com.mrcrayfish.configured.api.util.ConfigScreenHelper;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.VividPaintings;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Map;
import java.util.Set;

/**
 * Must only be used if `Configured` is installed
 */
public final class ConfiguredSupport implements IModConfigProvider {
    // `Configured` only shows settings of the type `SERVER` to players that it knows as a developer of the server.
    // We have our own permission and our own packets for this, so we choose a type that it does not care about
    private static final Set<IModConfig> CONFIGS = Set.of(new OptionConfig("client", ConfigType.CLIENT, ConfigOption.CLIENT),
            new OptionConfig("server", ConfigType.UNIVERSAL, ConfigOption.SERVER));

    /**
     * Get the settings of a mod, we only know our own ones
     */
    @Override
    public Set<IModConfig> getConfigurationsForMod(ModContext context) {
        return context.modId().equals(VividPaintings.MOD_ID) ? CONFIGS : Set.of();
    }

    /**
     * Create the screen of `Configured` for our settings
     */
    public static Screen createScreen(Screen parent) {
        return ConfigScreenHelper.createSelectionScreen(parent, Component.literal(VividPaintings.MOD_NAME),
                Map.of(ConfigType.CLIENT, filter(ConfigType.CLIENT), ConfigType.UNIVERSAL, filter(ConfigType.UNIVERSAL)));
    }

    private static Set<IModConfig> filter(ConfigType type) {
        return Set.copyOf(CONFIGS.stream().filter(config -> config.getType() == type).toList());
    }
}
