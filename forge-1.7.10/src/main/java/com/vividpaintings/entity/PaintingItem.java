// `PaintingItem.java`: The item that places a painting
package com.vividpaintings.entity;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.painting.Side;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

public class PaintingItem extends Item {
    // The directions a player can look to, in the order of their angle
    private static final Side[] HORIZONTAL = {Side.SOUTH, Side.WEST, Side.NORTH, Side.EAST};

    /**
     * Constructor
     * <br>Names and textures are set here in this version
     */
    public PaintingItem() {
        setUnlocalizedName(VividPaintings.MOD_ID + ".painting");
        setTextureName(VividPaintings.MOD_ID + ":painting");
        setCreativeTab(CreativeTabs.tabDecorations);
    }

    /**
     * Places a blank painting on the clicked side of a block
     */
    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        Side facing = Side.of(side);
        ChunkCoordinates pos = new ChunkCoordinates(x + facing.x, y + facing.y, z + facing.z);
        if (!player.canPlayerEdit(pos.posX, pos.posY, pos.posZ, side, stack)) return false;

        // On the floor the top points away from the player, on the ceiling it points towards the player,
        // both looks upright from where the player stands
        Side looking = HORIZONTAL[MathHelper.floor_double(player.rotationYaw / 90 + 0.5) & 3];
        PaintingEntity painting = new PaintingEntity(world, pos, facing, facing == Side.DOWN ? looking.opposite() : looking);
        if (!painting.survives()) return false;

        if (!world.isRemote) {
            world.spawnEntityInWorld(painting);
        }
        stack.stackSize--;
        return true;
    }
}
