// `ShaderPacks.java`: Finds out whether Iris is drawing with a shader pack, without requiring Iris
package com.vividpaintings.client.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class ShaderPacks {
    // `null` if Iris is not installed
    private static final MethodHandle IN_USE = find("isShaderPackInUse");
    private static final MethodHandle DRAWS_SHADOWS = find("isRenderingShadowPass");

    private ShaderPacks() {
    }

    /**
     * Helper to search for a method of Iris that answers a question
     */
    private static MethodHandle find(String name) {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, name, MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (ReflectiveOperationException | LinkageError e) {
            // Not installed
            return null;
        }
    }

    /**
     * Helper to ask Iris
     * @return the answer, also false if it is not installed
     */
    private static boolean ask(MethodHandle question) {
        if (question == null) return false;
        try {
            return (boolean) question.invoke();
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean inUse() {
        return ask(IN_USE);
    }

    /**
     * Check whether everything is drawn from the view of the sun at the moment
     */
    static boolean drawsShadows() {
        return ask(DRAWS_SHADOWS);
    }
}
