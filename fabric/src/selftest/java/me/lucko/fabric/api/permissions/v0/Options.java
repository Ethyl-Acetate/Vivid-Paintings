// `Options.java`: Pretends to be the part of fabric-permissions-api that reads the metadata of LuckPerms
package me.lucko.fabric.api.permissions.v0;

import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The name, the package and the method are the same as in the real one
 */
public interface Options {
    // All values that were set
    Map<String, String> VALUES = new ConcurrentHashMap<>();

    /**
     * Has the same signature as the real method
     */
    static Optional<String> get(Entity entity, String key) {
        return Optional.ofNullable(VALUES.get(key));
    }
}
