// `PaintingEntity.java`: The painting on a wall, floor or ceiling
package com.vividpaintings.entity;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientPainting;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.data.Json;
import com.vividpaintings.forge.VividPaintingsForge;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRedstoneDiode;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

import java.io.IOException;

/**
 * The class of Minecraft for things on a wall only supports walls and small sizes in this version, so we do everything ourselves
 */
public class PaintingEntity extends Entity implements ClientPainting {
    // Numbers of the values that are sent to clients, Minecraft uses the lower ones
    private static final int STATE = 10;
    private static final int BLOCK_X = 11;
    private static final int BLOCK_Y = 12;
    private static final int BLOCK_Z = 13;

    // Ticks between two checks whether the wall still exists, the same as for vanilla paintings
    private static final int CHECK_INTERVAL = 100;

    // The server ignores attacks if the center is at least 6 blocks away. This is a bit less,
    // as the player can be at a slightly different position there
    private static final double NORMAL_ATTACK_DISTANCE = 5;

    // The values that `state` was created from, to notice when something changed
    private String knownState;
    private ChunkCoordinates knownBlock;
    private PaintingState state = PaintingState.DEFAULT;
    private int checkTimer;

    public PaintingEntity(World world) {
        super(world);
        // Minecraft only finds entities that reach up to 2 blocks into other chunks, our paintings can be bigger
        World.MAX_ENTITY_RADIUS = Math.max(World.MAX_ENTITY_RADIUS, PaintingStyle.MAX_SIZE / 2.0 + 1);
    }

    /**
     * Constructor
     * <br>Creates a painting that is about to be placed
     * @param pos    The block in front of the wall
     * @param facing The direction the painting looks to
     * @param top    The horizontal direction its top points to, ignored on walls
     */
    public PaintingEntity(World world, ChunkCoordinates pos, Side facing, Side top) {
        this(world);
        setBlock(pos);
        setState(state.withDirection(facing, top));
    }

    @Override
    protected void entityInit() {
        // There is no type for NBT data, so the state is sent as JSON
        dataWatcher.addObject(STATE, "");
        dataWatcher.addObject(BLOCK_X, 0);
        dataWatcher.addObject(BLOCK_Y, 0);
        dataWatcher.addObject(BLOCK_Z, 0);
    }

    /**
     * A helper function to set the block in front of the wall
     */
    private void setBlock(ChunkCoordinates block) {
        dataWatcher.updateObject(BLOCK_X, block.posX);
        dataWatcher.updateObject(BLOCK_Y, block.posY);
        dataWatcher.updateObject(BLOCK_Z, block.posZ);
    }

    /**
     * A helper function to read the values again if they were changed, as Minecraft does not tell us about it
     */
    private void refresh() {
        String newState = dataWatcher.getWatchableObjectString(STATE);
        ChunkCoordinates newBlock = new ChunkCoordinates(dataWatcher.getWatchableObjectInt(BLOCK_X), dataWatcher.getWatchableObjectInt(BLOCK_Y),
                dataWatcher.getWatchableObjectInt(BLOCK_Z));
        if (newState.equals(knownState) && newBlock.equals(knownBlock)) return;

        knownState = newState;
        knownBlock = newBlock;
        try {
            state = newState.isEmpty() ? PaintingState.DEFAULT : PaintingState.load(Json.read(newState));
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Ignoring invalid data of a painting: {}", e.getMessage());
            state = PaintingState.DEFAULT;
        }

        PaintingShape shape = shape();
        // Also change the old position, so the painting does not slide to its new place
        prevPosX = lastTickPosX = posX = shape.center().x;
        prevPosY = lastTickPosY = posY = shape.center().y;
        prevPosZ = lastTickPosZ = posZ = shape.center().z;
        boundingBox.setBounds(shape.minX(), shape.minY(), shape.minZ(), shape.maxX(), shape.maxY(), shape.maxZ());
    }

    @Override
    public PaintingState state() {
        refresh();
        return state;
    }

    /**
     * Change the painting, this is also sent to all clients
     */
    public void setState(PaintingState newState) {
        dataWatcher.updateObject(STATE, Json.write(newState.save()));
        refresh();
    }

    /**
     * Get the place the painting takes up
     */
    public PaintingShape shape() {
        return PaintingShape.of(state, knownBlock.posX, knownBlock.posY, knownBlock.posZ);
    }

    @Override
    public int entityId() {
        return getEntityId();
    }

    @Override
    public boolean isGone() {
        return isDead;
    }

    /**
     * The position only depends on the block, which is also more precise than what the server sends
     */
    @Override
    public void setPosition(double x, double y, double z) {
    }

    @Override
    public void setPositionAndRotation2(double x, double y, double z, float yaw, float pitch, int rotationIncrements) {
    }

    @Override
    protected boolean shouldSetPosAfterLoading() {
        return false;
    }

    /**
     * Nothing can push a painting
     */
    @Override
    public void moveEntity(double x, double y, double z) {
    }

    @Override
    public void addVelocity(double x, double y, double z) {
    }

    @Override
    public void onUpdate() {
        refresh();
        if (worldObj.isRemote || checkTimer++ < CHECK_INTERVAL) return;

        checkTimer = 0;
        Side wall = state.facing().opposite();
        // Never load a chunk just to check whether the wall still exists
        if (isDead || !worldObj.blockExists(knownBlock.posX + wall.x, knownBlock.posY, knownBlock.posZ + wall.z)) return;

        if (!survives()) {
            setDead();
            drop(null);
        }
    }

    /**
     * Check whether the painting can stay where it is
     */
    public boolean survives() {
        // Only the block it was attached to has to be solid, so big paintings can cover windows and gaps
        Side wall = state().facing().opposite();
        Block block = worldObj.getBlock(knownBlock.posX + wall.x, knownBlock.posY + wall.y, knownBlock.posZ + wall.z);
        if (!block.getMaterial().isSolid() && !BlockRedstoneDiode.isRedstoneRepeaterBlockID(block)) return false;

        // It must not cover another painting on the same side
        for (Object other : worldObj.getEntitiesWithinAABB(PaintingEntity.class, boundingBox.contract(1.0E-3, 1.0E-3, 1.0E-3))) {
            if (other != this && ((PaintingEntity) other).state().facing() == state.facing()) return false;
        }
        return true;
    }

    /**
     * Check whether a player is allowed to change this painting
     */
    public boolean canBeEditedBy(EntityPlayer player) {
        refresh();
        return player.capabilities.allowEdit && worldObj.canMineBlock(player, knownBlock.posX, knownBlock.posY, knownBlock.posZ);
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    /**
     * Opens the menu, called on a right click
     */
    @Override
    public boolean interactFirst(EntityPlayer player) {
        if (!canBeEditedBy(player)) return false;

        if (worldObj.isRemote) {
            PaintingClient.openMenu(this);
        }
        return true;
    }

    /**
     * Called before the damage of an attack is calculated
     * @return true if nothing else should happen
     */
    @Override
    public boolean hitByEntity(Entity attacker) {
        if (!(attacker instanceof EntityPlayer player)) return false;
        // Players in adventure mode can not break it
        if (!player.capabilities.allowEdit) return true;

        // The server would ignore the attack if the center of a big painting is too far away, so send our own packet
        if (worldObj.isRemote && player.getDistanceSqToEntity(this) > NORMAL_ATTACK_DISTANCE * NORMAL_ATTACK_DISTANCE) {
            PaintingClient.send(new Packets.AttackPainting(getEntityId()));
        }
        return attackEntityFrom(DamageSource.causePlayerDamage(player), 0);
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (isEntityInvulnerable()) return false;

        if (!isDead && !worldObj.isRemote) {
            setDead();
            drop(source.getEntity());
        }
        return true;
    }

    /**
     * A helper function to drop the item
     * @param cause Who broke the painting, null if nobody did
     */
    private void drop(Entity cause) {
        if (cause instanceof EntityPlayer player && player.capabilities.isCreativeMode) return;
        entityDropItem(new ItemStack(VividPaintingsForge.paintingItem()), 0);
    }

    @Override
    public ItemStack getPickedResult(MovingObjectPosition target) {
        return new ItemStack(VividPaintingsForge.paintingItem());
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound tag) {
        tag.setTag(PaintingState.KEY, NbtConverter.toNbt(state().save()));
        tag.setInteger("TileX", knownBlock.posX);
        tag.setInteger("TileY", knownBlock.posY);
        tag.setInteger("TileZ", knownBlock.posZ);
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound tag) {
        ChunkCoordinates block = new ChunkCoordinates(tag.getInteger("TileX"), tag.getInteger("TileY"), tag.getInteger("TileZ"));
        // The block can not be far away from the center, so this only happens if someone edited the file
        if (Math.abs(block.posX - posX) > PaintingStyle.MAX_SIZE || Math.abs(block.posY - posY) > PaintingStyle.MAX_SIZE ||
            Math.abs(block.posZ - posZ) > PaintingStyle.MAX_SIZE) {
            block = new ChunkCoordinates(MathHelper.floor_double(posX), MathHelper.floor_double(posY), MathHelper.floor_double(posZ));
        }
        setBlock(block);
        setState(PaintingState.load(NbtConverter.fromNbt(tag.getCompoundTag(PaintingState.KEY))));
    }
}
