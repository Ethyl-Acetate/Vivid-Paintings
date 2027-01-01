// `LevelMixin.java`: Adds big paintings to the results when something searches for entities, on clients and servers
package com.vividpaintings.mixin;

import com.vividpaintings.entity.BigPaintings;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

/**
 * The search of Minecraft stays as it is, we only look at its result.
 * <br>The priority is higher than normal, because optimization mods like Moonrise replace these methods completely.
 * All other methods that search for entities in an area use one of these two
 */
@Mixin(value = Level.class, priority = 1500)
public abstract class LevelMixin implements BigPaintings.Holder {
    @Unique
    private final BigPaintings vividpaintings$bigPaintings = new BigPaintings();

    /**
     * Get all entities of this world
     */
    @Shadow
    protected abstract LevelEntityGetter<Entity> getEntities();

    @Override
    public BigPaintings vividpaintings$bigPaintings() {
        return vividpaintings$bigPaintings;
    }

    /**
     * Extends the search for all entities except one
     */
    @Inject(method = "getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;",
            at = @At("RETURN"))
    private void vividpaintings$searchAll(Entity except, AABB area, Predicate<? super Entity> filter, CallbackInfoReturnable<List<Entity>> info) {
        // This is the normal case
        if (vividpaintings$bigPaintings.isEmpty()) return;

        vividpaintings$bigPaintings.addMissing(area, getEntities(),
                painting -> painting != except && filter.test(painting) ? painting : null, info.getReturnValue(), Integer.MAX_VALUE);
    }

    /**
     * Extends the search for entities of a certain type
     */
    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;Ljava/util/List;I)V",
            at = @At("RETURN"))
    private <T extends Entity> void vividpaintings$searchType(EntityTypeTest<Entity, T> type, AABB area, Predicate<? super T> filter,
                                                              List<? super T> found, int max, CallbackInfo info) {
        // This is the normal case
        if (vividpaintings$bigPaintings.isEmpty()) return;

        vividpaintings$bigPaintings.addMissing(area, getEntities(), painting -> {
            T result = type.tryCast(painting);
            return result != null && filter.test(result) ? result : null;
        }, found, max);
    }
}
