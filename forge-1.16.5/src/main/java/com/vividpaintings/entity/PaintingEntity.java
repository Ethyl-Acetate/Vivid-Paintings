// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.Artwork;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.Platform;
import com.vividpaintings.client.ClientNetwork;
import com.vividpaintings.network.Payloads;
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
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraftforge.fml.network.NetworkHooks;

public class PaintingEntity extends HangingEntity {
    // Thickness of the canvas in blocks
    public static final double THICKNESS = 1 / 16.0;

    // The image, split up as there is no fitting type for the whole record
    private static final DataParameter<String> HASH = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.STRING);
    private static final DataParameter<Integer> IMAGE_WIDTH = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.INT);
    private static final DataParameter<Integer> IMAGE_HEIGHT = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.INT);

    // The style
    private static final DataParameter<Integer> WIDTH = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.INT);
    private static final DataParameter<Integer> HEIGHT = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.INT);
    private static final DataParameter<String> FRAME = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.STRING);
    private static final DataParameter<Byte> FLAGS = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.BYTE);

    // The side of the block it hangs on, and where its top points to if it lies on the floor or the ceiling
    private static final DataParameter<Direction> FACING = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.DIRECTION);
    private static final DataParameter<Direction> TOP = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.DIRECTION);

    // The block in front of the wall. Minecraft only sends the center to clients,
    // which lies exactly between two blocks if the size is even
    private static final DataParameter<BlockPos> BLOCK = EntityDataManager.defineId(PaintingEntity.class, DataSerializers.BLOCK_POS);

    // Bits of `FLAGS`
    private static final int FLAG_ALPHA = 1;
    private static final int FLAG_GLOWING = 2;
    private static final int FLAG_FLAT = 4;

    // The server ignores attacks if the center is at least 6 blocks away. This is a bit less,
    // as the player can be at a slightly different position there
    private static final double NORMAL_ATTACK_DISTANCE = 5;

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
        this(VividPaintings.PAINTING_ENTITY, level);
        entityData.set(FACING, facing);
        entityData.set(TOP, top);
        moveToBlock(pos);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(HASH, "");
        entityData.define(IMAGE_WIDTH, 1);
        entityData.define(IMAGE_HEIGHT, 1);
        entityData.define(WIDTH, PaintingStyle.DEFAULT.width());
        entityData.define(HEIGHT, PaintingStyle.DEFAULT.height());
        entityData.define(FRAME, PaintingStyle.DEFAULT.frame());
        entityData.define(FLAGS, (byte) 0);
        entityData.define(FACING, Direction.NORTH);
        entityData.define(TOP, Direction.NORTH);
        entityData.define(BLOCK, BlockPos.ZERO);
    }

    @Override
    public void onSyncedDataUpdated(DataParameter<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (BLOCK.equals(accessor)) {
            pos = entityData.get(BLOCK);
        }
        // Everything that changes the shape
        if (WIDTH.equals(accessor) || HEIGHT.equals(accessor) || FACING.equals(accessor) || TOP.equals(accessor) || BLOCK.equals(accessor)) {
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
        Vector3d right = Vector3d.atLowerCornerOf(getFacing().getOpposite().getNormal()).cross(Vector3d.atLowerCornerOf(getTop().getNormal()));
        return Direction.getNearest(right.x, right.y, right.z);
    }

    /**
     * Minecraft uses these in pixels, but only for its own paintings
     */
    @Override
    public int getWidth() {
        return entityData.get(WIDTH) * 16;
    }

    @Override
    public int getHeight() {
        return entityData.get(HEIGHT) * 16;
    }

    @Override
    protected void recalculateBoundingBox() {
        // This is also called by the constructor of `Entity`, when nothing is set up yet
        if (pos == null || entityData == null) return;

        int width = entityData.get(WIDTH);
        int height = entityData.get(HEIGHT);
        Vector3d normal = Vector3d.atLowerCornerOf(getFacing().getNormal());
        Vector3d top = Vector3d.atLowerCornerOf(getTop().getNormal());
        Vector3d right = Vector3d.atLowerCornerOf(getRight().getNormal());

        // Paintings with an even size are moved by half a block, so they always line up with the blocks
        Vector3d center = Vector3d.atCenterOf(pos)
                .add(normal.scale(-0.5 + THICKNESS / 2))
                .add(right.scale(width % 2 == 0 ? 0.5 : 0))
                .add(top.scale(height % 2 == 0 ? 0.5 : 0));
        Vector3d half = right.scale(width).add(top.scale(height)).add(normal.scale(THICKNESS)).scale(0.5);

        // Used by Minecraft to decide where the item drops
        direction = getFacing();
        // Also change the old position, so the painting does not slide to its new place
        setPosAndOldPos(center.x, center.y, center.z);
        // The constructor sorts the corners
        setBoundingBox(new AxisAlignedBB(center.subtract(half), center.add(half)));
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
            ClientNetwork.openGallery(this);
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
                Platform.get().sendToServer(new Payloads.AttackPainting(getId()));
            }
        }
        return super.skipAttackInteraction(attacker);
    }

    @Override
    public void dropItem(Entity cause) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) return;

        playSound(SoundEvents.PAINTING_BREAK, 1, 1);
        if (cause instanceof PlayerEntity player && player.abilities.instabuild) return;
        spawnAtLocation(VividPaintings.paintingItem());
    }

    @Override
    public void playPlacementSound() {
        playSound(SoundEvents.PAINTING_PLACE, 1, 1);
    }

    @Override
    public ItemStack getPickedResult(RayTraceResult target) {
        return new ItemStack(VividPaintings.paintingItem());
    }

    @Override
    public float rotate(Rotation rotation) {
        // Has to be called first, as it also changes the direction that we overwrite
        float yaw = super.rotate(rotation);
        Direction top = rotation.rotate(entityData.get(TOP));
        if (getFacing().getAxis().isHorizontal()) {
            entityData.set(FACING, rotation.rotate(getFacing()));
        }
        entityData.set(TOP, top);
        return yaw;
    }

    @Override
    public float mirror(Mirror mirror) {
        return rotate(mirror.getRotation(getFacing().getAxis().isHorizontal() ? getFacing() : entityData.get(TOP)));
    }

    @Override
    public void addAdditionalSaveData(CompoundNBT tag) {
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
    public void readAdditionalSaveData(CompoundNBT tag) {
        entityData.set(FACING, Direction.from3DDataValue(tag.getInt("Facing")));
        entityData.set(TOP, Direction.from2DDataValue(tag.getInt("Top")));
        setArtwork(Artwork.load(tag.getCompound("Artwork")));
        setStyle(new PaintingStyle(tag.getInt("Width"), tag.getInt("Height"), tag.getString("Frame"),
                tag.getBoolean("Glows"), tag.getBoolean("Flat")).sanitized());

        // The block has to be read last, as changing the shape overwrites the position
        super.readAdditionalSaveData(tag);
        moveToBlock(pos);
    }
}
