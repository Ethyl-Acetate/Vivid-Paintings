// `VividPaintingsForge.java`: Entry point for Forge 1.7.10, used by clients and servers
package com.vividpaintings.forge;

import com.vividpaintings.GameLog;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.network.Network;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.PaintingServer;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.registry.EntityRegistry;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

@Mod(modid = VividPaintings.MOD_ID, name = VividPaintings.MOD_NAME, acceptedMinecraftVersions = "[1.7.10]")
public final class VividPaintingsForge {
    // How far away the painting is sent to clients, in blocks
    private static final int TRACKING_RANGE = 160;

    @SidedProxy(clientSide = "com.vividpaintings.forge.ClientProxy", serverSide = "com.vividpaintings.forge.Proxy")
    public static Proxy proxy;

    private static Item paintingItem;
    private GameServer server;

    public static Item paintingItem() {
        return paintingItem;
    }

    /**
     * Register everything, called once by Forge
     */
    @Mod.EventHandler
    public void start(FMLPreInitializationEvent event) {
        VividPaintings.start(new GameLog(), event.getModConfigurationDirectory().toPath());

        paintingItem = new PaintingItem();
        GameRegistry.registerItem(paintingItem, "painting");
        // The painting never moves on its own, so it needs no regular position updates
        EntityRegistry.registerModEntity(PaintingEntity.class, "painting", 0, this, TRACKING_RANGE, Integer.MAX_VALUE, false);
        Network.register();
        FMLCommonHandler.instance().bus().register(this);
        proxy.registerClient();
    }

    @Mod.EventHandler
    public void addRecipe(FMLInitializationEvent event) {
        GameRegistry.addShapelessRecipe(new ItemStack(paintingItem), Items.painting, Items.paper);
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        server = new GameServer();
        PaintingServer.start(server);
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        PaintingServer.stop();
        server = null;
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && server != null) {
            server.runTasks();
            PaintingServer.get().tick();
        }
    }

    @SubscribeEvent
    public void playerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        if (PaintingServer.get() != null) {
            PaintingServer.get().playerLeft(event.player.getUniqueID());
        }
    }
}
