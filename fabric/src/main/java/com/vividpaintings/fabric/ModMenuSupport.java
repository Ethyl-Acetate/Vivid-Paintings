// `ModMenuSupport.java`: Adds our settings to the mod `Mod Menu`, which finds this class through `fabric.mod.json`
package com.vividpaintings.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.vividpaintings.client.ConfigScreens;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Must only be used if `Mod Menu` is installed
 */
public final class ModMenuSupport implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> ConfigScreens.create(parent, FabricLoader.getInstance().isModLoaded(ConfigScreens.CONFIGURED));
    }
}
