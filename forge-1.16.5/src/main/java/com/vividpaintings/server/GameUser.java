// `GameUser.java`: Connects the shared code with a player on the Minecraft server
package com.vividpaintings.server;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Network;
import com.vividpaintings.painting.PaintingState;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Hand;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.ForgeMod;

import java.util.UUID;

/**
 * An upload can take longer than the life of a player, and Minecraft creates a new object after each death.
 * That's why we only remember the profile and search for the player each time
 */
public record GameUser(MinecraftServer server, GameProfile profile) implements User {
    // How far away a painting can be to count as visible, a bit more than the distance it is sent to clients
    private static final double VISIBLE_DISTANCE = 192;

    // Additional reach when changing a painting, as the player can move a bit while the menu is open
    private static final double EXTRA_REACH = 4;

    // How far away something can be attacked, the same distance that Minecraft uses for the center of an entity
    private static final double ATTACK_DISTANCE = 6;

    public GameUser(ServerPlayerEntity player) {
        this(player.server, player.getGameProfile());
    }

    /**
     * Helper to get the current player
     * @return the player, null if they already left
     */
    private ServerPlayerEntity player() {
        return server.getPlayerList().getPlayer(profile.getId());
    }

    @Override
    public UUID id() {
        return profile.getId();
    }

    @Override
    public String name() {
        return profile.getName();
    }

    @Override
    public boolean hasPermissionLevel(int level) {
        return server.getProfilePermissions(profile) >= level;
    }

    @Override
    public boolean isLocal() {
        return server.isSingleplayerOwner(profile);
    }

    @Override
    public void send(byte[] packet) {
        ServerPlayerEntity player = player();
        if (player != null) {
            Network.sendToPlayer(player, packet);
        }
    }

    @Override
    public void showError(String error) {
        ServerPlayerEntity player = player();
        if (player != null) {
            player.displayClientMessage(new TranslationTextComponent(VividPaintings.MOD_ID + ".error." + error), true);
        }
    }

    @Override
    public boolean sees(String file) {
        ServerPlayerEntity player = player();
        return player != null && !player.level.getEntitiesOfClass(PaintingEntity.class, player.getBoundingBox().inflate(VISIBLE_DISTANCE),
                painting -> painting.state().artwork().uses(file)).isEmpty();
    }

    @Override
    public WorldPainting findPainting(int entity) {
        ServerPlayerEntity player = player();
        return player != null && player.level.getEntity(entity) instanceof PaintingEntity painting ? new Target(player, painting) : null;
    }

    /**
     * A painting that the player wants to change
     */
    private record Target(ServerPlayerEntity player, PaintingEntity painting) implements WorldPainting {
        @Override
        public PaintingState state() {
            return painting.state();
        }

        @Override
        public void setState(PaintingState state) {
            painting.setState(state);
        }

        @Override
        public boolean hasSpace() {
            return painting.survives();
        }

        @Override
        public boolean isEditable() {
            return painting.canBeEditedBy(player) && isInReach(player.getAttributeValue(ForgeMod.REACH_DISTANCE.get()) + EXTRA_REACH);
        }

        @Override
        public boolean isAllowedByOtherMods() {
            // A real click fires both events, a result means that a mod stopped the interaction
            return ForgeHooks.onInteractEntityAt(player, painting, Vector3d.ZERO, Hand.MAIN_HAND) == null &&
                   ForgeHooks.onInteractEntity(player, painting, Hand.MAIN_HAND) == null;
        }

        /**
         * Break a painting whose center is too far away for Minecraft, all permissions are checked by the painting itself
         */
        @Override
        public void attack() {
            if (!player.isSpectator() && isInReach(ATTACK_DISTANCE)) {
                player.attack(painting);
            }
        }

        private boolean isInReach(double reach) {
            return painting.shape().isInReach(player.getX(), player.getEyeY(), player.getZ(), reach);
        }
    }
}
