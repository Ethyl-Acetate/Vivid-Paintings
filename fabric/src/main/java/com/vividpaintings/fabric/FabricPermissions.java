// `FabricPermissions.java`: Asks mods like LuckPerms about permissions, without requiring any of them
package com.vividpaintings.fabric;

import com.vividpaintings.VividPaintings;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Fabric has no permissions of its own, but all mods for them support the same small library (fabric-permissions-api).
 * They already contain it, so if it is missing there is nobody to ask
 */
final class FabricPermissions {
    // `null` if there is no such mod
    private static final MethodHandle GET_VALUE = find();

    private FabricPermissions() {
    }

    /**
     * Helper to search for the method of the API
     * @return the method, null if no mod provides it
     */
    private static MethodHandle find() {
        try {
            Class<?> api = Class.forName("me.lucko.fabric.api.permissions.v0.Permissions");
            return MethodHandles.publicLookup().findStatic(api, "getPermissionValue", MethodType.methodType(TriState.class, Entity.class, String.class));
        } catch (ClassNotFoundException e) {
            // Not installed
            return null;
        } catch (ReflectiveOperationException | LinkageError e) {
            VividPaintings.LOGGER.warn("The installed version of fabric-permissions-api is not supported, using permission levels instead", e);
            return null;
        }
    }

    /**
     * Get the decision about a permission
     * @param name The full name of the permission
     * @return     `DEFAULT` if nobody decided about it
     */
    static TriState get(ServerPlayer player, String name) {
        if (GET_VALUE == null) return TriState.DEFAULT;
        try {
            return (TriState) GET_VALUE.invoke((Entity) player, name);
        } catch (Throwable e) {
            // Never allow something only because another mod has a problem
            VividPaintings.LOGGER.error("Could not check the permission {}", name, e);
            return TriState.FALSE;
        }
    }
}
