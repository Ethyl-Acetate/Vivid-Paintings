// `ComparatorBlockMixin.java`: Lets comparators read slideshows, Minecraft only does this for item frames
package com.vividpaintings.mixin;

import com.vividpaintings.entity.PaintingEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ComparatorBlock.class)
public abstract class ComparatorBlockMixin {
    /**
     * Get the item frame on the other side of the wall
     * @return the item frame, null if there is none or more than one
     */
    @Shadow
    protected abstract ItemFrame getItemFrame(Level level, Direction facing, BlockPos pos);

    /**
     * Follows the same rules as Minecraft does for item frames
     */
    @Inject(method = "getInputSignal", at = @At("RETURN"), cancellable = true)
    private void vividpaintings$readSlideshow(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Integer> info) {
        // 1. A block that has its own signal is more important, and glass can not pass one on
        Direction direction = state.getValue(ComparatorBlock.FACING);
        BlockPos wall = pos.relative(direction);
        BlockState wallState = level.getBlockState(wall);
        if (wallState.hasAnalogOutputSignal() || !wallState.isRedstoneConductor(level, wall)) return;

        // 2. Look at the other side of the wall
        BlockPos front = wall.relative(direction);
        int signal = PaintingEntity.signalAt(level, front, direction);
        if (signal < 0) return;

        // 3. There can be something else at the same place. But the redstone signal in the wall itself is not important,
        // as it can be the one that controls the slideshow
        ItemFrame itemFrame = getItemFrame(level, direction, front);
        if (itemFrame != null) {
            signal = Math.max(signal, itemFrame.getAnalogOutput());
        }
        BlockState frontState = level.getBlockState(front);
        if (frontState.hasAnalogOutputSignal()) {
            signal = Math.max(signal, frontState.getAnalogOutputSignal(level, front));
        }
        info.setReturnValue(signal);
    }
}
