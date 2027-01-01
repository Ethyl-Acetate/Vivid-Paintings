// `ShaderPacks.java`: Finds out whether OptiFine or Oculus is drawing with a shader pack, without requiring them
package com.vividpaintings.client.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class ShaderPacks {
    // `null` if the mod is not installed
    private static final MethodHandle OCULUS = findOculus();
    private static final MethodHandle OPTIFINE = findOptiFine();

    private ShaderPacks() {
    }

    /**
     * Oculus is a port of Iris and has the same API
     */
    private static MethodHandle findOculus() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (ReflectiveOperationException | LinkageError e) {
            // Not installed
            return null;
        }
    }

    private static MethodHandle findOptiFine() {
        try {
            Class<?> shaders = Class.forName("net.optifine.shaders.Shaders");
            return MethodHandles.publicLookup().findStaticGetter(shaders, "shaderPackLoaded", boolean.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            // Not installed
            return null;
        }
    }

    public static boolean inUse() {
        return ask(OCULUS) || ask(OPTIFINE);
    }

    private static boolean ask(MethodHandle handle) {
        if (handle == null) return false;
        try {
            return (boolean) handle.invoke();
        } catch (Throwable e) {
            return false;
        }
    }
}
