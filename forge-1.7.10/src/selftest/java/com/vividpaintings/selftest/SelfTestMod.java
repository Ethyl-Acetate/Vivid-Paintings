// `SelfTestMod.java`: Starts the automatic in-game check as soon as the main menu is open
package com.vividpaintings.selftest;

import com.vividpaintings.entity.PaintingEntity;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.EntityInteractEvent;

@Mod(modid = "vividpaintings_selftest", name = "Vivid Paintings Self Test", version = "1", dependencies = "required-after:vividpaintings")
public final class SelfTestMod {
    private final SelfTest test = new SelfTest();
    private boolean started;

    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        FMLCommonHandler.instance().bus().register(this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Start the test once
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!started && Minecraft.getMinecraft().currentScreen instanceof GuiMainMenu) {
            started = true;
            new Thread(test, "SelfTest").start();
        }
    }

    /**
     * Run the actions of the test on the server thread
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            test.runServerActions();
        }
    }

    /**
     * Behave like a mod that protects land
     */
    @SubscribeEvent
    public void onInteract(EntityInteractEvent event) {
        if (SelfTest.claimed && event.target instanceof PaintingEntity) {
            event.setCanceled(true);
        }
    }
}
