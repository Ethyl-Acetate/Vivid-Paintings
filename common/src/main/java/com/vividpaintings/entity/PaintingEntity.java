// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.Content;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.Side;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class PaintingEntity extends BlockAttachedEntity implements ClientPainting {
    // Everything about the painting in the same form as it is saved
    private static final EntityDataAccessor<CompoundTag> STATE = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.COMPOUND_TAG);

    // The content of `STATE`, so it does not have to be read again in each frame
    private PaintingState state = PaintingState.DEFAULT;

    private boolean inLevel; // Whether the painting is a part of the world, and not only about to be placed

    public PaintingEntity(EntityType<? extends PaintingEntity> type, Level level) {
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
    public PaintingEntity(Level level, BlockPos pos, Direction facing, Direction top) {
        this(Content.PAINTING_ENTITY, level);
        this.pos = pos;
        setState(state.withDirection(toSide(facing), toSide(top)));
        recalculateBoundingBox();
    }

    private static Side toSide(Direction direction) {
        return Side.of(direction.get3DDataValue());
    }

    private static Direction toDirection(Side side) {
        return Direction.from3DDataValue(side.ordinal());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STATE, new CompoundTag());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (STATE.equals(accessor)) {
            state = PaintingState.load(NbtConverter.fromNbt(entityData.get(STATE)));
            recalculateBoundingBox();
        }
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

    @Override
    public int entityId() {
        return getId();
    }

    @Override
    public boolean isGone() {
        return isRemoved();
    }

    /**
     * Get the direction the painting looks to
     */
    public Direction getFacing() {
        return toDirection(state.facing());
    }

    @Override
    protected void recalculateBoundingBox() {
        // This is also called by the constructor of `Entity`, when nothing is set up yet
        if (pos == null || state == null) return;

        PaintingShape shape = shapeOf(state);
        setPosRaw(shape.center().x, shape.center().y, shape.center().z);
        setBoundingBox(toBox(shape));
        // The size could have changed
        if (inLevel) {
            BigPaintings.of(level()).update(this, true);
        }
    }

    /**
     * Called when the painting is added to the world or removed from it, for any reason
     */
    @Override
    public void setLevelCallback(EntityInLevelCallback callback) {
        super.setLevelCallback(callback);
        inLevel = callback != EntityInLevelCallback.NULL && !isRemoved();
        BigPaintings.of(level()).update(this, inLevel);
    }

    /**
     * Get the place the painting would take up with another state
     */
    public PaintingShape shapeOf(PaintingState otherState) {
        return PaintingShape.of(otherState, pos.getX(), pos.getY(), pos.getZ());
    }

    private static AABB toBox(PaintingShape shape) {
        return new AABB(shape.minX(), shape.minY(), shape.minZ(), shape.maxX(), shape.maxY(), shape.maxZ());
    }

    /**
     * Get all other paintings that look to the same side and are at least partly within an area
     */
    public List<PaintingEntity> neighbors(PaintingShape area) {
        // Paintings that only touch each other do not count
        return level().getEntitiesOfClass(PaintingEntity.class, toBox(area).deflate(1.0E-3),
                other -> other != this && other.getFacing() == getFacing());
    }

    /**
     * Positions sent to clients refer to the block instead of the center, so changing the size never moves the painting
     */
    @Override
    public Vec3 trackingPosition() {
        return Vec3.atLowerCornerOf(pos);
    }

    @Override
    public void tick() {
        // Never load a chunk just to check whether the wall still exists
        if (!level().isClientSide && !level().isLoaded(pos.relative(getFacing().getOpposite()))) return;

        super.tick();
    }

    @Override
    public boolean survives() {
        // Only the block it was attached to has to be solid, so big paintings can cover windows and gaps
        BlockPos wall = pos.relative(getFacing().getOpposite());
        BlockState state = level().getBlockState(wall);
        if (!state.isSolid() && !DiodeBlock.isDiode(state)) return false;

        // It must not cover another painting on the same side
        return neighbors(shapeOf(this.state)).isEmpty();
    }

    @Override
    public Obstruction obstruction() {
        return Obstruction.of(shapeOf(state), (x, y, z) -> {
            BlockPos block = new BlockPos(x, y, z);
            BlockState blockState = level().getBlockState(block);
            if (blockState.isSolidRender(level(), block)) return Obstruction.FULL;
            // Air, water and light blocks do not hide anything
            return blockState.getRenderShape() == RenderShape.INVISIBLE ? Obstruction.NONE : Obstruction.PARTIAL;
        });
    }

    /**
     * Check whether a player is allowed to change this painting
     */
    public boolean canBeEditedBy(Player player) {
        return !player.isSpectator() && player.mayBuild() && level().mayInteract(player, pos);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        // While sneaking the painting is ignored, so it can hide a chest. The rest is up to the block behind it
        if (player.isSecondaryUseActive()) {
            return level().isClientSide ? GameClient.useBlockBehind(hand) : InteractionResult.PASS;
        }
        if (!canBeEditedBy(player)) return InteractionResult.PASS;

        if (level().isClientSide && hand == InteractionHand.MAIN_HAND) {
            PaintingClient.openMenu(this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        // Players in adventure mode can not break it
        if (attacker instanceof Player player && !player.mayBuild()) return true;
        return super.skipAttackInteraction(attacker);
    }

    @Override
    public void dropItem(Entity cause) {
        if (!level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) return;

        playSound(SoundEvents.PAINTING_BREAK, 1, 1);
        if (cause instanceof Player player && player.hasInfiniteMaterials()) return;
        spawnAtLocation(Content.paintingItem());
    }

    @Override
    public ItemStack getPickResult() {
        return new ItemStack(Content.paintingItem());
    }

    @Override
    public float rotate(Rotation rotation) {
        // Vertical directions stay as they are
        setState(state.withDirection(toSide(rotation.rotate(getFacing())), toSide(rotation.rotate(toDirection(state.lying())))));
        return super.rotate(rotation);
    }

    @Override
    public float mirror(Mirror mirror) {
        return rotate(mirror.getRotation(getFacing().getAxis().isHorizontal() ? getFacing() : toDirection(state.lying())));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put(PaintingState.KEY, NbtConverter.toNbt(state.save()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        setState(PaintingState.load(NbtConverter.fromNbt(tag.getCompound(PaintingState.KEY))));
        super.readAdditionalSaveData(tag);
        recalculateBoundingBox();
    }
}
