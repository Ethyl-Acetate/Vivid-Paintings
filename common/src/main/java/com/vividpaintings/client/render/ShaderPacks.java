// `ShaderPacks.java`: Finds out whether Iris is drawing with a shader pack, without requiring Iris
package com.vividpaintings.client.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class ShaderPacks {
    // `null` if Iris is not installed
    private static final MethodHandle IN_USE = find();

    private ShaderPacks() {
    }

    private static MethodHandle find() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (ReflectiveOperationException | LinkageError e) {
            // Not installed
            return null;
        }
    }

    public static boolean inUse() {
        if (IN_USE == null) return false;
        try {
            return (boolean) IN_USE.invoke();
        } catch (Throwable e) {
            return false;
        }
    }
}
