// `BigPaintings.java`: The list of all paintings of a world that Minecraft could overlook when it searches for entities
package com.vividpaintings.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * Minecraft stores entities in sections of 16x16x16 blocks, depending on their center.
 * A search only looks at sections within 2 blocks around the searched area,
 * so it does not find the outer parts of a painting that reaches farther than that into another section
 */
public final class BigPaintings {
    // Minecraft finds everything up to this distance from the center of an entity, in blocks
    private static final double VANILLA_DISTANCE = 2;

    private static final PaintingEntity[] NONE = new PaintingEntity[0];

    // Replaced by a new array with every change, so it can change during a search
    private volatile PaintingEntity[] paintings = NONE;

    /**
     * Implemented by every `Level`, see `LevelMixin`
     */
    public interface Holder {
        BigPaintings vividpaintings$bigPaintings();
    }

    /**
     * Make sure that the mixin works, otherwise big paintings would silently be broken
     */
    public static void check() {
        // This also loads the class, so the mixin is applied right now and not later in the game
        if (!Holder.class.isAssignableFrom(Level.class)) {
            throw new IllegalStateException("The mixin of Vivid Paintings for the class Level was not applied.");
        }
    }

    public static BigPaintings of(Level level) {
        return ((Holder) level).vividpaintings$bigPaintings();
    }

    public boolean isEmpty() {
        return paintings.length == 0;
    }

    /**
     * Add a painting or remove it, has to be called when it is loaded, unloaded, or when its size changes
     * @param loaded Whether the painting is a part of the world
     */
    synchronized void update(PaintingEntity painting, boolean loaded) {
        boolean needed = loaded && isBig(painting);
        int index = Arrays.asList(paintings).indexOf(painting);
        // Nothing changed
        if (needed == index >= 0) return;

        PaintingEntity[] changed;
        if (needed) {
            changed = Arrays.copyOf(paintings, paintings.length + 1);
            changed[paintings.length] = painting;
        } else {
            changed = Arrays.stream(paintings).filter(other -> other != painting).toArray(PaintingEntity[]::new);
        }
        paintings = changed;
    }

    private static boolean isBig(PaintingEntity painting) {
        AABB box = painting.getBoundingBox();
        return Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize())) / 2 > VANILLA_DISTANCE;
    }

    /**
     * Add paintings to the result of a search that were overlooked
     * @param area       The area of the search
     * @param entities   All entities of the world
     * @param conditions Checks the other conditions of the search, returns null if the painting does not match them
     * @param found      What was found so far
     * @param max        The largest number of results
     */
    public <T> void addMissing(AABB area, LevelEntityGetter<Entity> entities, Function<PaintingEntity, T> conditions, List<? super T> found, int max) {
        for (PaintingEntity painting : paintings) {
            if (found.size() >= max) return;
            if (painting.isRemoved() || !painting.getBoundingBox().intersects(area)) continue;
            // Entities in chunks that are not completely loaded are hidden from everyone
            if (entities.get(painting.getId()) != painting || contains(found, painting)) continue;

            T result = conditions.apply(painting);
            if (result != null) {
                found.add(result);
            }
        }
    }

    /**
     * Helper to check whether the normal search already found a painting
     */
    private static boolean contains(List<?> found, PaintingEntity painting) {
        for (Object entity : found) {
            if (entity == painting) return true;
        }
        return false;
    }
}
