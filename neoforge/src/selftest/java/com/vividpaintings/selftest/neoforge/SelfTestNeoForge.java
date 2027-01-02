// `SelfTestNeoForge.java`: Starts the automatic in-game check on NeoForge
package com.vividpaintings.selftest.neoforge;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.selftest.SelfTest;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@Mod(value = "vividpaintings_selftest", dist = Dist.CLIENT)
public final class SelfTestNeoForge {
    /**
     * Constructor
     * <br>Waits until the game itself is ready, as mods are created very early on NeoForge
     */
    public SelfTestNeoForge(IEventBus modBus) {
        modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(() -> {
            SelfTest test = new SelfTest();
            ModContainer container = ModList.get().getModContainerById(VividPaintings.MOD_ID).orElseThrow();
            SelfTest.configScreen = parent -> IConfigScreenFactory.getForMod(container.getModInfo()).orElseThrow().createScreen(container, parent);
            NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, stage -> {
                if (stage.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                    test.onFrame();
                }
            });
            NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.EntityInteract.class, interact -> interact.setCanceled(SelfTest.claimed.test(interact.getTarget())));
            test.start();
        }));
    }
}
