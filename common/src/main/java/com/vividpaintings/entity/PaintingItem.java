// `PaintingItem.java`: The item that places a painting
package com.vividpaintings.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;

public class PaintingItem extends Item {
    public PaintingItem(Properties properties) {
        super(properties);
    }

    /**
     * Places a blank painting on the clicked side of a block
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        Direction facing = context.getClickedFace();
        BlockPos pos = context.getClickedPos().relative(facing);
        if (player != null && !player.mayUseItemAt(pos, facing, context.getItemInHand())) return InteractionResult.FAIL;

        // On the floor the top points away from the player, on the ceiling it points towards the player,
        // both looks upright from where the player stands
        Direction top = facing == Direction.DOWN ? context.getHorizontalDirection().getOpposite() : context.getHorizontalDirection();
        PaintingEntity painting = new PaintingEntity(level, pos, facing, top);
        if (!painting.survives()) return InteractionResult.CONSUME;

        if (!level.isClientSide) {
            painting.playSound(SoundEvents.PAINTING_PLACE, 1, 1);
            level.gameEvent(player, GameEvent.ENTITY_PLACE, painting.position());
            level.addFreshEntity(painting);
        }
        context.getItemInHand().shrink(1);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
