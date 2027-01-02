// `FabricPermissions.java`: Asks mods like LuckPerms about permissions, without requiring any of them
package com.vividpaintings.fabric;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.server.QuotaLimit;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Fabric has no permissions of its own, but all mods for them support the same small library (fabric-permissions-api).
 * They already contain it, so if it is missing there is nobody to ask
 */
final class FabricPermissions {
    // `null` if there is no such mod
    private static final MethodHandle GET_VALUE = find("Permissions", "getPermissionValue", TriState.class);

    // Reads numbers and texts that are attached to a player or to a group (metadata), also `null` if there is no such mod
    private static final MethodHandle GET_OPTION = find("Options", "get", Optional.class);

    private FabricPermissions() {
    }

    /**
     * Helper to search for a method of the API that answers a question about an entity
     * @param type The type of the answer
     * @return     the method, null if no mod provides it
     */
    private static MethodHandle find(String className, String method, Class<?> type) {
        try {
            Class<?> api = Class.forName("me.lucko.fabric.api.permissions.v0." + className);
            return MethodHandles.publicLookup().findStatic(api, method, MethodType.methodType(type, Entity.class, String.class));
        } catch (ClassNotFoundException e) {
            // Not installed
            return null;
        } catch (ReflectiveOperationException | LinkageError e) {
            VividPaintings.LOGGER.warn("The installed version of fabric-permissions-api is not supported, `{}` is not available", className, e);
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

    /**
     * Get a number that is attached to a player or to a group of the player
     * @param name The full name of the number
     * @return     the number, empty if nobody set it or if it is not valid
     */
    static OptionalInt getNumber(ServerPlayer player, String name) {
        if (GET_OPTION == null) return OptionalInt.empty();
        try {
            Optional<?> value = (Optional<?>) GET_OPTION.invoke((Entity) player, name);
            return value.isPresent() ? QuotaLimit.parse(String.valueOf(value.get())) : OptionalInt.empty();
        } catch (Throwable e) {
            VividPaintings.LOGGER.error("Could not read the option {}", name, e);
            return OptionalInt.empty();
        }
    }
}
