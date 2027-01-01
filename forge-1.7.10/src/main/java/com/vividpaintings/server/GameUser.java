// `GameUser.java`: Connects the shared code with a player on the Minecraft server
package com.vividpaintings.server;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Network;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.EntityInteractEvent;

import java.util.List;
import java.util.UUID;

/**
 * An upload can take longer than the life of a player, and Minecraft creates a new object after each death.
 * That's why we only remember the profile and search for the player each time
 */
public record GameUser(GameProfile profile) implements User {
    // How far away a painting can be to count as visible, a bit more than the distance it is sent to clients
    private static final double VISIBLE_DISTANCE = 192;

    // Additional reach when changing a painting, as the player can move a bit while the menu is open
    private static final double EXTRA_REACH = 4;

    // How far away something can be attacked, the same distance that Minecraft uses for the center of an entity
    private static final double ATTACK_DISTANCE = 6;

    public GameUser(EntityPlayerMP player) {
        this(player.getGameProfile());
    }

    /**
     * Helper to get the current player
     * @return the player, null if they already left
     */
    private EntityPlayerMP player() {
        for (Object player : MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            if (((EntityPlayerMP) player).getUniqueID().equals(id())) return (EntityPlayerMP) player;
        }
        return null;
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
        if (level <= 0) return true;
        EntityPlayerMP player = player();
        return player != null && player.canCommandSenderUseCommand(level, VividPaintings.MOD_ID);
    }

    @Override
    public boolean isLocal() {
        MinecraftServer server = MinecraftServer.getServer();
        return server.isSinglePlayer() && name().equalsIgnoreCase(server.getServerOwner());
    }

    @Override
    public void send(byte[] packet) {
        EntityPlayerMP player = player();
        if (player != null) {
            Network.sendToPlayer(player, packet);
        }
    }

    @Override
    public void showError(String error) {
        EntityPlayerMP player = player();
        if (player != null) {
            player.addChatComponentMessage(new ChatComponentTranslation(VividPaintings.MOD_ID + ".error." + error));
        }
    }

    @Override
    public boolean sees(String file) {
        EntityPlayerMP player = player();
        if (player == null) return false;

        for (Object painting : player.worldObj.getEntitiesWithinAABB(PaintingEntity.class,
                player.boundingBox.expand(VISIBLE_DISTANCE, VISIBLE_DISTANCE, VISIBLE_DISTANCE))) {
            if (((PaintingEntity) painting).state().artwork().uses(file)) return true;
        }
        return false;
    }

    @Override
    public WorldPainting findPainting(int entity) {
        EntityPlayerMP player = player();
        return player != null && player.worldObj.getEntityByID(entity) instanceof PaintingEntity painting ? new Target(player, painting) : null;
    }

    /**
     * A painting that the player wants to change
     */
    private record Target(EntityPlayerMP player, PaintingEntity painting) implements WorldPainting {
        @Override
        public PaintingState state() {
            return painting.state();
        }

        @Override
        public void setState(PaintingState state) {
            painting.setState(state);
        }

        @Override
        public PaintingShape shapeOf(PaintingState state) {
            return painting.shapeOf(state);
        }

        @Override
        public List<PaintingShape> neighbors(PaintingShape area) {
            return painting.neighbors(area);
        }

        @Override
        public boolean isEditable() {
            return painting.canBeEditedBy(player) && isInReach(player.theItemInWorldManager.getBlockReachDistance() + EXTRA_REACH);
        }

        @Override
        public boolean isAllowedByOtherMods() {
            return !MinecraftForge.EVENT_BUS.post(new EntityInteractEvent(player, painting));
        }

        /**
         * Break a painting whose center is too far away for Minecraft, all permissions are checked by the painting itself
         */
        @Override
        public void attack() {
            if (isInReach(ATTACK_DISTANCE)) {
                player.attackTargetEntityWithCurrentItem(painting);
            }
        }

        private boolean isInReach(double reach) {
            return painting.shapeOf(state()).isInReach(player.posX, player.posY + player.getEyeHeight(), player.posZ, reach);
        }
    }
}
