// `GameUser.java`: Connects the shared code with a player on the Minecraft server
package com.vividpaintings.server;

import com.mojang.authlib.GameProfile;
import com.vividpaintings.Content;
import com.vividpaintings.Platform;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Network;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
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

    public GameUser(ServerPlayer player) {
        this(player.server, player.getGameProfile());
    }

    /**
     * Helper to get the current player
     * @return the player, null if they already left
     */
    private ServerPlayer player() {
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

    /**
     * Check a permission of the player, the mod loader knows where to ask
     */
    @Override
    public boolean hasPermission(Permission permission) {
        // Nobody who already left needs a permission
        ServerPlayer player = player();
        return player != null && Platform.get().hasPermission(player, permission);
    }

    @Override
    public boolean isLocal() {
        return server.isSingleplayerOwner(profile);
    }

    @Override
    public void send(byte[] packet) {
        ServerPlayer player = player();
        if (player != null) {
            Platform.get().sendToPlayer(player, new Network.ToClient(packet));
        }
    }

    /**
     * Show an error above the hotbar
     */
    @Override
    public void showError(String error, Object... arguments) {
        ServerPlayer player = player();
        if (player != null) {
            player.displayClientMessage(Component.translatable(VividPaintings.MOD_ID + ".error." + error, arguments), true);
        }
    }

    /**
     * Show a message above the hotbar
     */
    @Override
    public void showMessage(String message, Object... arguments) {
        ServerPlayer player = player();
        if (player != null) {
            player.displayClientMessage(Component.translatable(VividPaintings.MOD_ID + ".message." + message, arguments), true);
        }
    }

    @Override
    public boolean sees(String file) {
        ServerPlayer player = player();
        return player != null && !player.level().getEntitiesOfClass(PaintingEntity.class, player.getBoundingBox().inflate(VISIBLE_DISTANCE),
                painting -> painting.state().artwork().uses(file)).isEmpty();
    }

    @Override
    public WorldPainting findPainting(int entity) {
        ServerPlayer player = player();
        return player != null && player.level().getEntity(entity) instanceof PaintingEntity painting ? new Target(player, painting) : null;
    }

    /**
     * Describe a painting that is not a part of the world yet
     */
    public static WorldPainting target(ServerPlayer player, PaintingEntity painting) {
        return new Target(player, painting);
    }

    /**
     * A painting that the player wants to change
     */
    private record Target(ServerPlayer player, PaintingEntity painting) implements WorldPainting {
        @Override
        public PaintingState state() {
            return painting.state();
        }

        @Override
        public GridPos block() {
            return painting.block();
        }

        @Override
        public void place(GridPos block, PaintingState state) {
            painting.place(block, state);
        }

        @Override
        public boolean isWall(GridPos block) {
            BlockPos pos = PaintingEntity.toBlockPos(block);
            return painting.level().isLoaded(pos) && painting.isWall(pos);
        }

        @Override
        public List<PaintingShape> neighbors(PaintingShape area) {
            return painting.neighbors(area).stream().map(PaintingEntity::shape).toList();
        }

        @Override
        public boolean isEditable() {
            return painting.canBeEditedBy(player) && player.canInteractWithEntity(painting.getBoundingBox(), EXTRA_REACH);
        }

        @Override
        public boolean isAllowedByOtherMods() {
            return Platform.get().allowsInteraction(player, painting);
        }

        @Override
        public boolean isReachable(PaintingShape shape) {
            return player.canInteractWithEntity(PaintingEntity.boxOf(shape), EXTRA_REACH);
        }

        /**
         * Asks about a painting that is not a part of the world, because other mods only look at the position of the entity
         */
        @Override
        public boolean isAllowedAt(GridPos block, PaintingState state) {
            PaintingEntity copy = new PaintingEntity(Content.PAINTING_ENTITY, painting.level());
            copy.place(block, state);
            return copy.canBeEditedBy(player) && Platform.get().allowsInteraction(player, copy);
        }
    }
}
