// `PaintingItem.java`: The item that places a painting
package com.vividpaintings.entity;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemUseContext;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public class PaintingItem extends Item {
    public PaintingItem(Properties properties) {
        super(properties);
    }

    /**
     * Places a blank painting on the clicked side of a block
     */
    @Override
    public ActionResultType useOn(ItemUseContext context) {
        World level = context.getLevel();
        PlayerEntity player = context.getPlayer();
        Direction facing = context.getClickedFace();
        BlockPos pos = context.getClickedPos().relative(facing);
        if (player != null && !player.mayUseItemAt(pos, facing, context.getItemInHand())) return ActionResultType.FAIL;

        // On the floor the top points away from the player, on the ceiling it points towards the player,
        // both looks upright from where the player stands
        Direction top = facing == Direction.DOWN ? context.getHorizontalDirection().getOpposite() : context.getHorizontalDirection();
        PaintingEntity painting = new PaintingEntity(level, pos, facing, top);
        if (!painting.survives()) return ActionResultType.CONSUME;

        if (!level.isClientSide) {
            painting.playPlacementSound();
            level.addFreshEntity(painting);
        }
        context.getItemInHand().shrink(1);
        return ActionResultType.sidedSuccess(level.isClientSide);
    }
}
