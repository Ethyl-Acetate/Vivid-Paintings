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
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Network;
import com.vividpaintings.painting.PaintingStyle;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayList;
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
     * Get all blocks that players can get as an item and that are visible
     */
    @Override
    public List<String> blocks() {
        List<String> blocks = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.asItem() == Items.AIR || block.defaultBlockState().getRenderShape() == RenderShape.INVISIBLE) continue;

            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            if (PaintingStyle.isBlock(id) && BlockLook.of(id).isVisible()) {
                blocks.add(id);
            }
        }
        return blocks;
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
     * Has to be called 20 times per second, checks our key
     */
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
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
     * Start to move a painting with the wand
     */
    public static void startDrag(PaintingEntity painting) {
        LocalPlayer player = Minecraft.getInstance().player;
        PaintingClient.startDrag(painting, toVector(player.getEyePosition()), toVector(player.getLookAngle()));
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
