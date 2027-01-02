// `InventoryMixin.java`: Lets the mouse wheel switch the mode of the painting wand, only used on clients
package com.vividpaintings.mixin;

import com.vividpaintings.client.GameClient;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Shadow
    @Final
    public Player player;

    /**
     * Called when the player turns the mouse wheel, normally this selects another slot of the hotbar
     */
    @Inject(method = "swapPaint", at = @At("HEAD"), cancellable = true)
    private void vividpaintings$switchMode(double direction, CallbackInfo info) {
        if (GameClient.scrollWand(player, direction)) {
            info.cancel();
        }
    }
}
