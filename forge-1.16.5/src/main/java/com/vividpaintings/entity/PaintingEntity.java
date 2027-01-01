// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.Content;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import net.minecraft.block.BlockState;
import net.minecraft.block.RedstoneDiodeBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.item.HangingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.network.IPacket;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.SoundEvents;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraftforge.fml.network.NetworkHooks;

public class PaintingEntity extends HangingEntity implements ClientPainting {
    // Everything about the painting in the same form as it is saved
    private static final DataParameter<CompoundNBT> STATE = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.COMPOUND_TAG);

    // The block in front of the wall. Minecraft only sends the center to clients,
    // which lies exactly between two blocks if the size is even
    private static final DataParameter<BlockPos> BLOCK = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.BLOCK_POS);

    // The server ignores attacks if the center is at least 6 blocks away. This is a bit less,
    // as the player can be at a slightly different position there
    private static final double NORMAL_ATTACK_DISTANCE = 5;

    // The content of `STATE`, so it does not have to be read again in each frame
    private PaintingState state = PaintingState.DEFAULT;

    public PaintingEntity(EntityType<? extends PaintingEntity> type, World level) {
        super(type, level);
        this.pos = BlockPos.ZERO;
    }

    /**
     * Constructor
     * <br>Creates a painting that is about to be placed
     * @param pos    The block in front of the wall
     * @param facing The direction the painting looks to
     * @param top    The horizontal direction its top points to, ignored on walls
     */
    public PaintingEntity(World level, BlockPos pos, Direction facing, Direction top) {
        this(Content.PAINTING_ENTITY, level);
        setState(state.withDirection(toSide(facing), toSide(top)));
        moveToBlock(pos);
    }

    private static Side toSide(Direction direction) {
        return Side.of(direction.get3DDataValue());
    }

    private static Direction toDirection(Side side) {
        return Direction.from3DDataValue(side.ordinal());
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(STATE, new CompoundNBT());
        entityData.define(BLOCK, BlockPos.ZERO);
    }

    @Override
    public void onSyncedDataUpdated(DataParameter<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (BLOCK.equals(accessor)) {
            pos = entityData.get(BLOCK);
            recalculateBoundingBox();
        } else if (STATE.equals(accessor)) {
            state = PaintingState.load(NbtConverter.fromNbt(entityData.get(STATE)));
            recalculateBoundingBox();
        }
    }

    /**
     * Minecraft only finds entities that reach up to 2 blocks into other chunks, our paintings can be bigger
     */
    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        level.increaseMaxEntityRadius(PaintingStyle.MAX_SIZE / 2.0 + 1);
    }

    @Override
    public IPacket<?> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public PaintingState state() {
        return state;
    }

    /**
     * Change the painting, this is also sent to all clients
     */
    public void setState(PaintingState newState) {
        // This calls `onSyncedDataUpdated` if something really changed
        entityData.set(STATE, NbtConverter.toNbt(newState.save()));
    }

    /**
     * Get the place the painting takes up
     */
    public PaintingShape shape() {
        return PaintingShape.of(state, pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public int entityId() {
        return getId();
    }

    @Override
    public boolean isGone() {
        return removed;
    }

    /**
     * Get the direction the painting looks to
     */
    public Direction getFacing() {
        return toDirection(state.facing());
    }

    /**
     * Minecraft uses these in pixels, but only for its own paintings
     */
    @Override
    public int getWidth() {
        return state.style().width() * 16;
    }

    @Override
    public int getHeight() {
        return state.style().height() * 16;
    }

    @Override
    protected void recalculateBoundingBox() {
        // This is also called by the constructor of `Entity`, when nothing is set up yet
        if (pos == null || state == null) return;

        PaintingShape shape = shape();
        // Used by Minecraft to decide where the item drops
        direction = getFacing();
        // Also change the old position, so the painting does not slide to its new place
        setPosAndOldPos(shape.center().x, shape.center().y, shape.center().z);
        setBoundingBox(new AxisAlignedBB(shape.minX(), shape.minY(), shape.minZ(), shape.maxX(), shape.maxY(), shape.maxZ()));
    }

    /**
     * Helper to attach the painting to another block
     */
    private void moveToBlock(BlockPos block) {
        pos = block;
        entityData.set(BLOCK, block);
        recalculateBoundingBox();
        hasImpulse = true;
    }

    @Override
    public void setPos(double x, double y, double z) {
        // This is also called by the constructor of `Entity`, when nothing is set up yet
        if (entityData == null) return;

        BlockPos block = new BlockPos(x, y, z);
        if (level != null && level.isClientSide && tickCount > 0) {
            // The server sends the block separately, which is more precise
            return;
        }
        moveToBlock(block);
    }

    /**
     * Positions from the server only contain the center, we get the block separately
     */
    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
    }

    @Override
    public void tick() {
        // Never load a chunk just to check whether the wall still exists
        if (!level.isClientSide && !level.isLoaded(pos.relative(getFacing().getOpposite()))) return;

        super.tick();
    }

    @Override
    public boolean survives() {
        // Only the block it was attached to has to be solid, so big paintings can cover windows and gaps
        BlockPos wall = pos.relative(getFacing().getOpposite());
        BlockState state = level.getBlockState(wall);
        if (!state.getMaterial().isSolid() && !RedstoneDiodeBlock.isDiode(state)) return false;

        // It must not cover another painting on the same side
        return level.getEntitiesOfClass(PaintingEntity.class, getBoundingBox().deflate(1.0E-3),
                other -> other != this && other.getFacing() == getFacing()).isEmpty();
    }

    /**
     * Check whether a player is allowed to change this painting
     */
    public boolean canBeEditedBy(PlayerEntity player) {
        return !player.isSpectator() && player.mayBuild() && level.mayInteract(player, pos);
    }

    @Override
    public ActionResultType interact(PlayerEntity player, Hand hand) {
        if (!canBeEditedBy(player)) return ActionResultType.PASS;

        if (level.isClientSide && hand == Hand.MAIN_HAND) {
            PaintingClient.openMenu(this);
        }
        return ActionResultType.sidedSuccess(level.isClientSide);
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        // Players in adventure mode can not break it
        if (attacker instanceof PlayerEntity player) {
            if (!player.mayBuild()) return true;

            // The server would ignore the attack if the center of a big painting is too far away, so send our own packet
            if (level.isClientSide && player.distanceToSqr(this) > NORMAL_ATTACK_DISTANCE * NORMAL_ATTACK_DISTANCE) {
                PaintingClient.send(new Packets.AttackPainting(getId()));
            }
        }
        return super.skipAttackInteraction(attacker);
    }

    @Override
    public void dropItem(Entity cause) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) return;

        playSound(SoundEvents.PAINTING_BREAK, 1, 1);
        if (cause instanceof PlayerEntity player && player.abilities.instabuild) return;
        spawnAtLocation(Content.paintingItem());
    }

    @Override
    public void playPlacementSound() {
        playSound(SoundEvents.PAINTING_PLACE, 1, 1);
    }

    @Override
    public ItemStack getPickedResult(RayTraceResult target) {
        return new ItemStack(Content.paintingItem());
    }

    @Override
    public float rotate(Rotation rotation) {
        // Has to be called first, as it also changes the direction that we overwrite
        float yaw = super.rotate(rotation);
        // Vertical directions stay as they are
        setState(state.withDirection(toSide(rotation.rotate(getFacing())), toSide(rotation.rotate(toDirection(state.lying())))));
        return yaw;
    }

    @Override
    public float mirror(Mirror mirror) {
        return rotate(mirror.getRotation(getFacing().getAxis().isHorizontal() ? getFacing() : toDirection(state.lying())));
    }

    @Override
    public void addAdditionalSaveData(CompoundNBT tag) {
        super.addAdditionalSaveData(tag);
        tag.put(PaintingState.KEY, NbtConverter.toNbt(state.save()));
    }

    @Override
    public void readAdditionalSaveData(CompoundNBT tag) {
        setState(PaintingState.load(NbtConverter.fromNbt(tag.getCompound(PaintingState.KEY))));
        // The block has to be read last, as changing the shape overwrites the position
        super.readAdditionalSaveData(tag);
        moveToBlock(pos);
    }
}
