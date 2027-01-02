// `PaintingGhost.java`: Shows where a painting will hang before the player places it
package com.vividpaintings.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.entity.PaintingAccess;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.SpaceFinder;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Only the player who holds the painting sees it, and nothing is sent to the server.
 * It follows the same rules as the server, but only the server knows which land is protected
 */
public final class PaintingGhost {
    // How visible the painting is, from 0 to 255
    private static final int OPACITY = 140;

    // Ticks until the place is checked again, as the blocks and the paintings around it can change
    private static final int CHECK_INTERVAL = 4;

    // The result of the last check
    private static Aim lastAim; // null if there was none
    private static long checkedAt;
    private static PaintingEntity ghost; // null if the painting does not fit there

    /**
     * Everything that decides about the place
     * @param clicked    The block the player looks at
     * @param side       The side of the block
     * @param horizontal The direction the player looks to, which decides about the top of paintings on the floor
     */
    private record Aim(Level level, PaintingData data, BlockPos clicked, Direction side, Direction horizontal) {
    }

    private PaintingGhost() {
    }

    /**
     * Draw the painting if the player is about to place one, has to be called in each frame after the entities were drawn
     */
    public static void draw(Camera camera) {
        PaintingEntity painting = visible();
        if (painting == null) return;

        // It is always bright, so it can also be seen in the dark
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        PaintingRenderer.draw(painting, camera, new PoseStack(), buffers, LightTexture.FULL_BRIGHT, OPACITY);
        buffers.endLastBatch();
    }

    /**
     * Get the painting that is not there yet
     * @return the painting, null if there is nothing to show
     */
    public static PaintingEntity visible() {
        Aim aim = findAim();
        if (aim == null) {
            // Do not keep the world in memory
            lastAim = null;
            ghost = null;
            return null;
        }

        long time = aim.level.getGameTime();
        if (!aim.equals(lastAim) || Math.abs(time - checkedAt) >= CHECK_INTERVAL) {
            lastAim = aim;
            checkedAt = time;
            ghost = findPlace(aim);
        }
        return ghost;
    }

    /**
     * A helper function to find out what the player is about to do
     * @return null if they are not about to place a painting with an image
     */
    private static Aim findAim() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        // It also disappears together with the crosshair
        if (player == null || player.isSpectator() || minecraft.options.hideGui) return null;
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;

        // Another item in the main hand could have its own use
        ItemStack stack = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
        if (!(stack.getItem() instanceof PaintingItem)) return null;
        PaintingData data = PaintingItem.dataOf(stack);
        if (data.artwork().isBlank()) return null;

        // Players in adventure mode can not place anything
        if (!player.mayUseItemAt(hit.getBlockPos().relative(hit.getDirection()), hit.getDirection(), stack)) return null;
        return new Aim(player.level(), data, hit.getBlockPos(), hit.getDirection(), player.getDirection());
    }

    /**
     * Helper to find the place where the server would put the painting
     * @return the painting, null if there is not enough space
     */
    private static PaintingEntity findPlace(Aim aim) {
        PaintingEntity painting = PaintingItem.create(aim.level, aim.clicked, aim.side, aim.horizontal, aim.data);
        SpaceFinder.Place place = SpaceFinder.find(new PaintingAccess(painting), painting.state(), 0, 0,
                PaintingClient.maxAvoidBlocks() * PaintingStyle.STEPS, false).place();
        if (place == null) return null;

        painting.place(place.block(), place.state());
        return painting;
    }
}
