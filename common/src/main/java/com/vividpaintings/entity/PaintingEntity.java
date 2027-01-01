// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.Artwork;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientNetwork;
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
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class PaintingEntity extends BlockAttachedEntity {
    // Thickness of the canvas in blocks
    public static final double THICKNESS = 1 / 16.0;

    // The image, split up as there is no fitting type for the whole record
    private static final EntityDataAccessor<String> HASH = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> IMAGE_WIDTH = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> IMAGE_HEIGHT = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);

    // The style
    private static final EntityDataAccessor<Integer> WIDTH = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HEIGHT = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> FRAME = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Byte> FLAGS = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.BYTE);

    // The side of the block it hangs on, and where its top points to if it lies on the floor or the ceiling
    private static final EntityDataAccessor<Direction> FACING = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.DIRECTION);
    private static final EntityDataAccessor<Direction> TOP = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.DIRECTION);

    // Bits of `FLAGS`
    private static final int FLAG_ALPHA = 1;
    private static final int FLAG_GLOWING = 2;
    private static final int FLAG_FLAT = 4;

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
        this(VividPaintings.PAINTING_ENTITY, level);
        this.pos = pos;
        entityData.set(FACING, facing);
        entityData.set(TOP, top);
        recalculateBoundingBox();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(HASH, "");
        builder.define(IMAGE_WIDTH, 1);
        builder.define(IMAGE_HEIGHT, 1);
        builder.define(WIDTH, PaintingStyle.DEFAULT.width());
        builder.define(HEIGHT, PaintingStyle.DEFAULT.height());
        builder.define(FRAME, PaintingStyle.DEFAULT.frame());
        builder.define(FLAGS, (byte) 0);
        builder.define(FACING, Direction.NORTH);
        builder.define(TOP, Direction.NORTH);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        // Everything that changes the shape
        if (WIDTH.equals(accessor) || HEIGHT.equals(accessor) || FACING.equals(accessor) || TOP.equals(accessor)) {
            recalculateBoundingBox();
        }
    }

    public Artwork getArtwork() {
        String hash = entityData.get(HASH);
        if (hash.isEmpty()) return Artwork.BLANK;
        return new Artwork(hash, entityData.get(IMAGE_WIDTH), entityData.get(IMAGE_HEIGHT), hasFlag(FLAG_ALPHA));
    }

    public void setArtwork(Artwork artwork) {
        entityData.set(HASH, artwork.hash());
        entityData.set(IMAGE_WIDTH, artwork.width());
        entityData.set(IMAGE_HEIGHT, artwork.height());
        setFlag(FLAG_ALPHA, artwork.alpha());
    }

    public PaintingStyle getStyle() {
        return new PaintingStyle(entityData.get(WIDTH), entityData.get(HEIGHT), entityData.get(FRAME), hasFlag(FLAG_GLOWING), hasFlag(FLAG_FLAT));
    }

    public void setStyle(PaintingStyle style) {
        entityData.set(WIDTH, style.width());
        entityData.set(HEIGHT, style.height());
        entityData.set(FRAME, style.frame());
        setFlag(FLAG_GLOWING, style.glowing());
        setFlag(FLAG_FLAT, style.flat());
    }

    private boolean hasFlag(int flag) {
        return (entityData.get(FLAGS) & flag) != 0;
    }

    private void setFlag(int flag, boolean value) {
        int flags = entityData.get(FLAGS);
        entityData.set(FLAGS, (byte) (value ? flags | flag : flags & ~flag));
    }

    /**
     * Get the direction the painting looks to
     */
    public Direction getFacing() {
        return entityData.get(FACING);
    }

    /**
     * Get the direction from the center of the painting to its top
     */
    public Direction getTop() {
        return getFacing().getAxis().isVertical() ? entityData.get(TOP) : Direction.UP;
    }

    /**
     * Get the direction from the center to the right side, as seen by someone looking at the painting
     */
    public Direction getRight() {
        // The cross product of the viewing direction and the top
        Vec3 right = Vec3.atLowerCornerOf(getFacing().getOpposite().getNormal()).cross(Vec3.atLowerCornerOf(getTop().getNormal()));
        return Direction.getNearest(right);
    }

    @Override
    protected void recalculateBoundingBox() {
        // This is also called by the constructor of `Entity`, when nothing is set up yet
        if (pos == null || entityData == null) return;

        int width = entityData.get(WIDTH);
        int height = entityData.get(HEIGHT);
        Vec3 normal = Vec3.atLowerCornerOf(getFacing().getNormal());
        Vec3 top = Vec3.atLowerCornerOf(getTop().getNormal());
        Vec3 right = Vec3.atLowerCornerOf(getRight().getNormal());

        // Paintings with an even size are moved by half a block, so they always line up with the blocks
        Vec3 center = Vec3.atCenterOf(pos)
                .add(normal.scale(-0.5 + THICKNESS / 2))
                .add(right.scale(width % 2 == 0 ? 0.5 : 0))
                .add(top.scale(height % 2 == 0 ? 0.5 : 0));
        Vec3 size = right.scale(width).add(top.scale(height)).add(normal.scale(THICKNESS));

        setPosRaw(center.x, center.y, center.z);
        setBoundingBox(AABB.ofSize(center, Math.abs(size.x), Math.abs(size.y), Math.abs(size.z)));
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
        return level().getEntitiesOfClass(PaintingEntity.class, getBoundingBox().deflate(1.0E-3),
                other -> other != this && other.getFacing() == getFacing()).isEmpty();
    }

    /**
     * Check whether a player is allowed to change this painting
     */
    public boolean canBeEditedBy(Player player) {
        return !player.isSpectator() && player.mayBuild() && level().mayInteract(player, pos);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!canBeEditedBy(player)) return InteractionResult.PASS;

        if (level().isClientSide && hand == InteractionHand.MAIN_HAND) {
            ClientNetwork.openGallery(this);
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
        spawnAtLocation(VividPaintings.paintingItem());
    }

    @Override
    public ItemStack getPickResult() {
        return new ItemStack(VividPaintings.paintingItem());
    }

    @Override
    public float rotate(Rotation rotation) {
        if (getFacing().getAxis().isHorizontal()) {
            entityData.set(FACING, rotation.rotate(getFacing()));
        }
        entityData.set(TOP, rotation.rotate(entityData.get(TOP)));
        return super.rotate(rotation);
    }

    @Override
    public float mirror(Mirror mirror) {
        return rotate(mirror.getRotation(getFacing().getAxis().isHorizontal() ? getFacing() : entityData.get(TOP)));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        PaintingStyle style = getStyle();
        tag.put("Artwork", getArtwork().save());
        tag.putInt("Width", style.width());
        tag.putInt("Height", style.height());
        tag.putString("Frame", style.frame());
        tag.putBoolean("Glows", style.glowing());
        tag.putBoolean("Flat", style.flat());
        tag.putInt("Facing", getFacing().get3DDataValue());
        tag.putInt("Top", entityData.get(TOP).get2DDataValue());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(FACING, Direction.from3DDataValue(tag.getInt("Facing")));
        entityData.set(TOP, Direction.from2DDataValue(tag.getInt("Top")));
        setArtwork(Artwork.load(tag.getCompound("Artwork")));
        setStyle(new PaintingStyle(tag.getInt("Width"), tag.getInt("Height"), tag.getString("Frame"),
                tag.getBoolean("Glows"), tag.getBoolean("Flat")).sanitized());

        // The block has to be read last, as changing the shape needs it to be valid
        super.readAdditionalSaveData(tag);
        recalculateBoundingBox();
    }
}
