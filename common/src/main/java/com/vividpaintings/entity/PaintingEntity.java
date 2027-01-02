// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.Config;
import com.vividpaintings.Content;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.render.SlidePlayer;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.Side;
import com.vividpaintings.painting.SlidePosition;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import com.vividpaintings.server.SlideSwitch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class PaintingEntity extends BlockAttachedEntity implements ClientPainting {
    // Everything about the painting in the same form as it is saved
    private static final EntityDataAccessor<CompoundTag> STATE = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.COMPOUND_TAG);

    // The same as `pos`, sent together with `STATE`. Otherwise the painting could jump for a moment when it gets another block
    private static final EntityDataAccessor<BlockPos> BLOCK = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.BLOCK_POS);

    // The step of a slideshow, see `SlidePosition`. It is not a part of `STATE`, so switching only sends two numbers
    private static final EntityDataAccessor<Integer> SLIDE = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);

    // Since when a timer runs, clients calculate everything that follows on their own
    private static final EntityDataAccessor<Long> SLIDE_TIME = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.LONG);

    // The shortest time between two images that the server allows, as clients switch on their own if there is a timer
    private static final EntityDataAccessor<Integer> FASTEST_SLIDES = SynchedEntityData.defineId(PaintingEntity.class, EntityDataSerializers.INT);

    // The content of `STATE`, so it does not have to be read again in each frame
    private PaintingState state = PaintingState.DEFAULT;

    private final SlideSwitch slideSwitch = new SlideSwitch(); // Only used by the server
    private final PageSignal pageSignal = new PageSignal(); // Only used by the server
    private SlidePlayer slides; // Only used by the client, null if it was not needed yet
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
        builder.define(BLOCK, BlockPos.ZERO);
        builder.define(SLIDE, SlidePosition.START.step());
        builder.define(SLIDE_TIME, SlidePosition.START.since());
        builder.define(FASTEST_SLIDES, new Config.Server().minSlideTicks);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (STATE.equals(accessor)) {
            state = PaintingState.load(NbtConverter.fromNbt(entityData.get(STATE)));
            recalculateBoundingBox();
        } else if (BLOCK.equals(accessor) && level().isClientSide) {
            pos = entityData.get(BLOCK);
            recalculateBoundingBox();
        }
    }

    /**
     * Ignores positions that are sent for all entities, as we send our own one
     */
    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
    }

    @Override
    public GridPos block() {
        return new GridPos(pos.getX(), pos.getY(), pos.getZ());
    }

    public static BlockPos toBlockPos(GridPos block) {
        return new BlockPos(block.x(), block.y(), block.z());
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
     * Change the painting and the block it hangs on
     * @param block The block in front of the wall
     */
    public void place(GridPos block, PaintingState newState) {
        pos = toBlockPos(block);
        setState(newState);
        // Only needed if the state is still the same
        recalculateBoundingBox();
    }

    @Override
    public int entityId() {
        return getId();
    }

    @Override
    public boolean isGone() {
        return isRemoved();
    }

    @Override
    public SlidePlayer slides() {
        if (slides == null) {
            slides = new SlidePlayer();
        }
        return slides;
    }

    @Override
    public SlidePosition slidePosition() {
        return new SlidePosition(entityData.get(SLIDE), entityData.get(SLIDE_TIME));
    }

    /**
     * Tell all clients about the visible image of a slideshow, this sends nothing if they already know it
     */
    private void sendSlidePosition() {
        entityData.set(SLIDE, slideSwitch.position().step());
        entityData.set(SLIDE_TIME, slideSwitch.position().since());
    }

    @Override
    public int fastestSlides() {
        return entityData.get(FASTEST_SLIDES);
    }

    @Override
    public long worldTime() {
        return level().getGameTime();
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

        if (!level().isClientSide) {
            entityData.set(BLOCK, pos);
        }
        PaintingShape shape = shape();
        setPosRaw(shape.center().x, shape.center().y, shape.center().z);
        setBoundingBox(boxOf(shape));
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

        // Comparators keep their signal while the chunk is not loaded, the same as for item frames
        boolean destroyed = getRemovalReason() != null && getRemovalReason().shouldDestroy();
        if (!level().isClientSide && destroyed) {
            pageSignal.clear(level());
        }
    }

    /**
     * Get the place the painting takes up
     */
    public PaintingShape shape() {
        return PaintingShape.of(state, block());
    }

    public static AABB boxOf(PaintingShape shape) {
        return new AABB(shape.minX(), shape.minY(), shape.minZ(), shape.maxX(), shape.maxY(), shape.maxZ());
    }

    /**
     * Get all other paintings that look to the same side and are at least partly within an area
     */
    public List<PaintingEntity> neighbors(PaintingShape area) {
        // Paintings that only touch each other do not count
        return level().getEntitiesOfClass(PaintingEntity.class, boxOf(area).deflate(1.0E-3),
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
        if (!level().isClientSide && !isRemoved() && state.data().has(PaintingData.Upgrade.SLIDESHOW)) {
            updateSlide();
        }
    }

    /**
     * A helper function to handle a slideshow on the server
     * <br>With a timer there is nothing to send, as the clients only need to know the time
     */
    private void updateSlide() {
        // 1. This only sends something if the setting was changed
        int fastest = Config.server().minSlideTicks;
        entityData.set(FASTEST_SLIDES, fastest);

        // 2. Look at the redstone signal
        PaintingData data = state.data();
        Slideshow slideshow = data.slideshow();
        if (slideshow.count() == 1 || !slideshow.mode().usesRedstone()) {
            slideSwitch.pause();
        } else if ((level().getGameTime() + getId()) % SlideSwitch.CHECK_INTERVAL == 0) {
            // Not all paintings do this at the same time
            int signal = findSignal(SlideSwitch.enough(slideshow.mode()));
            if (signal < 0) {
                slideSwitch.pause();
            } else {
                slideSwitch.update(data, signal, level().getGameTime(), fastest);
            }
        }

        // 3. Tell everyone what is visible now. Someone could also have changed the slideshow, which `page` takes care of
        pageSignal.update(this);
        sendSlidePosition();
    }

    /**
     * Get the number of the visible image, starting at 0
     */
    public int page() {
        PaintingData data = state.data();
        return level().isClientSide ? data.slideAt(slidePosition(), worldTime(), fastestSlides()) :
                slideSwitch.index(data, worldTime(), Config.server().minSlideTicks);
    }

    /**
     * Show the next image of a slideshow because a player clicked on it
     */
    private void turnPage() {
        // Nothing happens if someone else did the same a moment ago, as they already see another image
        if (slideSwitch.turnPage(state.data(), worldTime(), Config.server().minSlideTicks)) {
            sendSlidePosition();
        }
    }

    /**
     * Show a certain image of a slideshow because of a command
     * @param index The number of the image, starting at 0
     * @return      the name of the error, null if it worked
     */
    public String showPage(int index) {
        String error = slideSwitch.showPage(state.data(), index, worldTime(), Config.server().minSlideTicks);
        sendSlidePosition();
        return error;
    }

    /**
     * Find the signal that a comparator gets from the slideshows in front of a block, used by our change of the comparator
     * @param front  The block in front of the wall
     * @param facing The direction the comparator looks to
     * @return       the number of the visible image, -1 if there is no slideshow
     */
    public static int signalAt(Level level, BlockPos front, Direction facing) {
        return PageSignal.read(level, front, facing);
    }

    /**
     * Get the blocks behind the painting, without the ones it only touches
     */
    public BoundingBox wall() {
        AABB wall = boxOf(shape()).deflate(PaintingShape.THICKNESS / 4).move(Vec3.atLowerCornerOf(getFacing().getOpposite().getNormal()));
        return BoundingBox.fromCorners(BlockPos.containing(wall.minX, wall.minY, wall.minZ), BlockPos.containing(wall.maxX, wall.maxY, wall.maxZ));
    }

    /**
     * Find the strongest redstone signal in the wall behind the painting
     * <br>All blocks that it covers are important, as nobody can see which one the painting is attached to
     * @param enough Stop the search as soon as there is a signal with this strength
     * @return       its strength from 0 to 15, -1 if a part of the wall is not loaded
     */
    public int findSignal(int enough) {
        // 1. Get the blocks behind the painting
        Direction toWall = getFacing().getOpposite();
        BoundingBox wall = wall();
        BlockPos from = new BlockPos(wall.minX(), wall.minY(), wall.minZ());
        BlockPos to = new BlockPos(wall.maxX(), wall.maxY(), wall.maxZ());
        // A signal can come from two blocks away, through another solid block
        if (!level().hasChunksAt(from.offset(-2, -2, -2), to.offset(2, 2, 2))) return -1;

        // 2. Ask each of them, they can receive a signal or send one by themselves like a block of redstone
        int strongest = 0;
        for (BlockPos block : BlockPos.betweenClosed(from, to)) {
            strongest = Math.max(strongest, Math.max(level().getBestNeighborSignal(block), level().getSignal(block, toWall)));
            if (strongest >= enough) break;
        }
        return strongest;
    }

    @Override
    public boolean survives() {
        // Only the block it was attached to has to be solid, so big paintings can cover windows and gaps
        if (!isWall(pos.relative(getFacing().getOpposite()))) return false;

        // It must not cover another painting on the same side
        return neighbors(shape()).isEmpty();
    }

    /**
     * Check whether a painting can hang on a block
     */
    public boolean isWall(BlockPos block) {
        BlockState blockState = level().getBlockState(block);
        return blockState.isSolid() || DiodeBlock.isDiode(blockState);
    }

    @Override
    public Obstruction obstruction() {
        return Obstruction.of(shape(), (x, y, z) -> {
            BlockPos block = new BlockPos(x, y, z);
            BlockState blockState = level().getBlockState(block);
            if (blockState.isSolidRender(level(), block)) return Obstruction.FULL;
            // Air, water and light blocks do not hide anything
            return blockState.getRenderShape() == RenderShape.INVISIBLE ? Obstruction.NONE : Obstruction.PARTIAL;
        });
    }

    /**
     * Check whether a player may build here by the rules of Minecraft, the owner of the painting is not important for this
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

        // Everyone can turn the page, also players who may not build here. Mods that protect land were already asked
        boolean turnsPage = hand == InteractionHand.MAIN_HAND && player.getItemInHand(hand).isEmpty() && !player.isSpectator() &&
                            state.data().slideshow().turnsOnClick();
        if (turnsPage) {
            if (!level().isClientSide) {
                turnPage();
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (!canBeEditedBy(player)) return InteractionResult.PASS;

        if (hand == InteractionHand.MAIN_HAND) {
            if (player.getItemInHand(hand).getItem() instanceof WandItem) return WandItem.usePainting(player, hand, this);
            // Only the server knows who can change the painting, so the client has to wait for its answer
            if (player instanceof ServerPlayer serverPlayer && PaintingServer.get() != null) {
                PaintingServer.get().openMenu(new GameUser(serverPlayer), getId());
            }
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        // Players in adventure mode can not break it
        if (attacker instanceof Player player && !player.mayBuild()) return true;
        return super.skipAttackInteraction(attacker);
    }

    /**
     * Sturdy paintings ignore projectiles and explosions. They still fall down when the wall behind them is destroyed
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Some projectiles of other mods do not have the right tag
        boolean resistible = source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION) ||
                             source.getDirectEntity() instanceof Projectile;
        if (resistible && state.data().has(PaintingData.Upgrade.STURDY)) return false;
        return super.hurt(source, amount);
    }

    /**
     * Drops the painting, a sneaking player also gets its image and its style
     */
    @Override
    public void dropItem(Entity cause) {
        if (!level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) return;

        playSound(SoundEvents.PAINTING_BREAK, 1, 1);
        if (cause instanceof Player player && player.hasInfiniteMaterials()) return;
        spawnAtLocation(PaintingItem.stackOf(state.data().asItem(cause instanceof Player player && player.isShiftKeyDown())));
    }

    /**
     * Called for players in creative mode, they always get the image and the style
     */
    @Override
    public ItemStack getPickResult() {
        return PaintingItem.stackOf(state.data().asItem(true));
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
        // Nobody could find out again how many pulses there were and how often players turned the page
        if (state.data().slideCount() > 1) {
            tag.putInt(SlideSwitch.KEY, slideSwitch.saved().step());
            tag.putLong(SlideSwitch.TIME_KEY, slideSwitch.saved().since());
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        setState(PaintingState.load(NbtConverter.fromNbt(tag.getCompound(PaintingState.KEY))));
        slideSwitch.load(new SlidePosition(tag.getInt(SlideSwitch.KEY), tag.getLong(SlideSwitch.TIME_KEY)));
        sendSlidePosition();
        super.readAdditionalSaveData(tag);
        recalculateBoundingBox();
    }
}
