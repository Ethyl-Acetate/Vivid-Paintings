// `SelfTestForge.java`: Starts the automatic in-game check on Forge
package com.vividpaintings.selftest.forge;

import com.vividpaintings.selftest.SelfTest;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod("vividpaintings_selftest")
public final class SelfTestForge {
    /**
     * Constructor
     * <br>Waits until the game itself is ready, as mods are created very early on Forge
     */
    public SelfTestForge() {
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setUp);
    }

    /**
     * Start the test on the main thread of the client
     */
    private void setUp(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            SelfTest test = new SelfTest();
            MinecraftForge.EVENT_BUS.addListener((RenderWorldLastEvent last) -> test.onFrame());
            MinecraftForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteract interact) -> interact.setCanceled(SelfTest.claimed));
            test.start();
        });
    }
}
