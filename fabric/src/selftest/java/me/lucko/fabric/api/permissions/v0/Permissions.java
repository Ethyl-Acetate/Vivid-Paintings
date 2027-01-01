// `Permissions.java`: Pretends to be fabric-permissions-api, so the check works without installing LuckPerms
package me.lucko.fabric.api.permissions.v0;

import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The name, the package and the method are the same as in the real one
 */
public interface Permissions {
    // What was decided about each permission, all others are `DEFAULT`
    Map<String, TriState> DECIDED = new ConcurrentHashMap<>();

    /**
     * Has the same signature as the real method
     */
    static TriState getPermissionValue(Entity entity, String permission) {
        return DECIDED.getOrDefault(permission, TriState.DEFAULT);
    }
}
