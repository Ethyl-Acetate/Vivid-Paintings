// `GameClient.java`: Connects the shared code with the Minecraft client
package com.vividpaintings.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.vividpaintings.Platform;
import com.vividpaintings.client.gui.GameCanvas;
import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.MenuScreen;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.entity.PaintingBlocks;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.WandItem;
import com.vividpaintings.network.Network;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Wand;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

public final class GameClient implements ClientPlatform {
    // Opens the list of muted images. Unlike a right click, this also works for paintings of others, in protected areas and from far away
    public static final KeyMapping MUTE_KEY = new KeyMapping("key.vividpaintings.mute", GLFW.GLFW_KEY_I, "key.categories.vividpaintings");

    // How far away a painting can be to mute it, in blocks
    private static final double MUTE_DISTANCE = 128;

    // Where the wand was in the hotbar when the player chose its mode
    private static int wandSlot;

    private final Minecraft minecraft = Minecraft.getInstance();

    /**
     * Constructor
     * @param blockLayers Finds out whether a block is transparent, every mod loader does this in its own way
     */
    public GameClient(Function<BlockState, RenderType> blockLayers) {
        BlockLook.start(blockLayers);
    }

    @Override
    public Path gameDirectory() {
        return minecraft.gameDirectory.toPath();
    }

    @Override
    public String serverAddress() {
        if (minecraft.getSingleplayerServer() != null) {
            return "world " + minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        }
        ServerData server = minecraft.getCurrentServer();
        if (server != null) return "server " + server.ip.toLowerCase(Locale.ROOT);
        // Some ways to join a server do not remember its address
        return "connection " + minecraft.getConnection().getConnection().getRemoteAddress();
    }

    @Override
    public UUID playerId() {
        return minecraft.player.getUUID();
    }

    @Override
    public void execute(Runnable task) {
        minecraft.execute(task);
    }

    /**
     * Minecraft runs recorded render calls when a frame is finished, this way we need no event of the mod loader
     */
    @Override
    public void afterFrame(Runnable task) {
        RenderSystem.recordRenderCall(task::run);
    }

    @Override
    public void send(byte[] packet) {
        // Menus are also closed when the connection is already gone
        if (minecraft.getConnection() != null) {
            Platform.get().sendToServer(new Network.ToServer(packet));
        }
    }

    @Override
    public Connection connection() {
        if (minecraft.getConnection() == null) return Connection.NONE;
        return Platform.get().canSendToServer() ? Connection.CONNECTED : Connection.UNSUPPORTED;
    }

    @Override
    public AtlasTexture createTexture(int index, int size) {
        return new PageTexture(index, size);
    }

    /**
     * Search for a painting in the world of the player
     * @return the painting if found, null if not
     */
    @Override
    public ClientPainting findPainting(int entity) {
        return minecraft.level != null && minecraft.level.getEntity(entity) instanceof PaintingEntity painting ? painting : null;
    }

    @Override
    public void open(Menu menu) {
        minecraft.setScreen(menu == null ? null : new MenuScreen(menu));
    }

    @Override
    public Menu menu() {
        return minecraft.screen instanceof MenuScreen screen ? screen.menu() : null;
    }

    /**
     * Get all blocks that a painting can be made of and that really have a texture
     */
    @Override
    public List<String> blocks() {
        return PaintingBlocks.ids().stream().filter(id -> BlockLook.of(id).isVisible()).toList();
    }

    @Override
    public Text blockName(String id) {
        return Text.vanilla(BlockLook.block(id).getDescriptionId());
    }

    @Override
    public String translate(Text text) {
        return GameCanvas.translate(text).getString();
    }

    /**
     * Has to be called 20 times per second before Minecraft handles the clicks of the player
     */
    public static void tick() {
        // 1. A click must already have the new mode
        Minecraft minecraft = Minecraft.getInstance();
        sendWandMode(minecraft);
        keepWandMode(minecraft);

        // 2. Check our key
        while (MUTE_KEY.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null) {
                PaintingClient.openMuteMenu(lookedAt(minecraft));
            }
        }
    }

    /**
     * A helper function to find the painting the player looks at, from any distance that makes sense
     * @return the painting if found, null if not
     */
    private static PaintingEntity lookedAt(Minecraft minecraft) {
        Vec3 eye = minecraft.player.getEyePosition();
        Vec3 end = eye.add(minecraft.player.getLookAngle().scale(MUTE_DISTANCE));
        // Paintings behind a wall are not visible
        double nearest = minecraft.player.pick(MUTE_DISTANCE, 1, false).getLocation().distanceToSqr(eye);
        PaintingEntity found = null;
        // Big paintings can start far away from the crosshair, so just check all of them
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof PaintingEntity painting)) continue;

            Optional<Vec3> hit = painting.getBoundingBox().clip(eye, end);
            if (hit.isPresent() && hit.get().distanceToSqr(eye) < nearest) {
                nearest = hit.get().distanceToSqr(eye);
                found = painting;
            }
        }
        return found;
    }

    /**
     * Start to move or to scale a painting with the wand
     * @param scales Whether to change its size
     */
    public static void startDrag(PaintingEntity painting, boolean scales) {
        LocalPlayer player = Minecraft.getInstance().player;
        PaintingClient.startDrag(painting, toVector(player.getEyePosition()), toVector(player.getLookAngle()), scales);
    }

    /**
     * Move the painting to the crosshair
     * @param user The one who uses the wand, clients also know when other players do that
     */
    public static void drag(LivingEntity user) {
        if (user == Minecraft.getInstance().player) {
            PaintingClient.drag(toVector(user.getEyePosition()), toVector(user.getLookAngle()));
        }
    }

    /**
     * Open the menu where the player chooses what the wand in the main hand does
     */
    public static void openWandMenu() {
        Wand.Mode current = WandItem.dataOf(Minecraft.getInstance().player.getMainHandItem()).mode();
        PaintingClient.openWandMenu(current, mode -> setWandMode(mode, WandItem.modeText(mode)));
    }

    /**
     * Switch the mode of the wand instead of the slot of the hotbar, if the player sneaks with a wand in the main hand
     * @param direction Above 0 if the mouse wheel was turned up
     * @return          true if the hotbar has to stay as it is
     */
    public static boolean scrollWand(Player player, double direction) {
        // In singleplayer the server could also have a reason to select another slot
        if (player != Minecraft.getInstance().player || !player.isShiftKeyDown()) return false;
        if (!(player.getMainHandItem().getItem() instanceof WandItem)) return false;
        // Do not change the mode while the player drags a painting
        if (direction == 0 || player.isUsingItem()) return true;

        keepWandMode(Minecraft.getInstance());
        Wand.Mode mode = WandItem.dataOf(player.getMainHandItem()).mode().next(direction > 0 ? -1 : 1);
        setWandMode(mode, WandItem.switchedText(mode));
        return true;
    }

    /**
     * A helper function to change the mode of the wand in the main hand
     * @param message Shown above the hotbar
     */
    private static void setWandMode(Wand.Mode mode, Component message) {
        Minecraft minecraft = Minecraft.getInstance();
        ItemStack stack = minecraft.player.getMainHandItem();
        // It could have disappeared while the menu was open
        if (!(stack.getItem() instanceof WandItem)) return;

        // Do not wait for the answer of the server, as the next turn of the wheel starts from here
        WandItem.setData(stack, WandItem.dataOf(stack).withMode(mode));
        minecraft.gui.setOverlayMessage(message, false);
        PaintingClient.wandSwitch().choose(mode);
        wandSlot = minecraft.player.getInventory().selected;
    }

    /**
     * A helper function to keep the newest mode of the wand, as the server can still send an older one, see `WandSwitch`
     */
    private static void keepWandMode(Minecraft minecraft) {
        // 1. The player could also have another wand now, for example from the inventory
        boolean same = minecraft.screen == null && minecraft.player != null && minecraft.player.getInventory().selected == wandSlot &&
                       minecraft.player.getMainHandItem().getItem() instanceof WandItem;
        if (!same) {
            PaintingClient.wandSwitch().forget();
            return;
        }

        // 2. Everything else on the item is newer on the server, so only change the mode
        ItemStack stack = minecraft.player.getMainHandItem();
        Wand wand = WandItem.dataOf(stack);
        Wand.Mode mode = PaintingClient.wandSwitch().correct(wand.mode());
        if (wand.mode() != mode) {
            WandItem.setData(stack, wand.withMode(mode));
        }
    }

    /**
     * A helper function to tell the server about the new mode, if there is one
     */
    private static void sendWandMode(Minecraft minecraft) {
        if (minecraft.player == null) return;
        Packets.WandMode packet = PaintingClient.wandSwitch().next(System.nanoTime());
        if (packet == null) return;

        // Minecraft sends the selected slot too late if the player just switched to the wand
        minecraft.player.connection.send(new ServerboundSetCarriedItemPacket(minecraft.player.getInventory().selected));
        PaintingClient.send(packet);
    }

    /**
     * Let go of the painting, see `drag`
     */
    public static void stopDrag(LivingEntity user) {
        if (user == Minecraft.getInstance().player) {
            PaintingClient.stopDrag();
        }
    }

    /**
     * Helper to convert a vector of Minecraft
     */
    private static Vector3d toVector(Vec3 vector) {
        return new Vector3d(vector.x, vector.y, vector.z);
    }

    /**
     * Right click the block the player looks at, as if there was no entity in front of it
     */
    public static InteractionResult useBlockBehind(InteractionHand hand) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        // Nothing is close enough
        if (!(player.pick(player.blockInteractionRange(), 1, false) instanceof BlockHitResult hit) || hit.getType() == HitResult.Type.MISS) {
            return InteractionResult.PASS;
        }

        InteractionResult result = minecraft.gameMode.useItemOn(player, hand, hit);
        // After a failure Minecraft does not try to use the item in another way, for entities only this result has the same effect
        return result == InteractionResult.FAIL ? InteractionResult.CONSUME : result;
    }
}
