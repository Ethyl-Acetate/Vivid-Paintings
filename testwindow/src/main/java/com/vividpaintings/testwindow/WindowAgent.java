// `WindowAgent.java`: Changes the window library of Minecraft while it is loaded, so an automatic check does not
// take the focus or the mouse away from the user
package com.vividpaintings.testwindow;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/**
 * This has to be a Java agent, as some mod loaders open a window long before they load any mod
 * <br>The game believes that it always has the focus and the mouse, otherwise some checks would depend on
 * what the user does at the same time. Real input never arrives, but the window can be moved and closed like any other
 */
public final class WindowAgent implements ClassFileTransformer {
    private WindowAgent() {
    }

    /**
     * Called by Java before the game starts
     */
    public static void premain(String arguments, Instrumentation instrumentation) {
        instrumentation.addTransformer(new WindowAgent());
    }

    /**
     * Change the two classes that control the window
     * @return the new class, null to keep the original one
     */
    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] original) {
        boolean glfw = GlfwPatch.CLASS.equals(name);
        if (!glfw && !DisplayPatch.CLASS.equals(name)) return null;

        try {
            ClassReader reader = new ClassReader(original);
            // No need to calculate the frames, which would load other classes of the game
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            Patch patch = glfw ? new GlfwPatch(writer) : new DisplayPatch(writer);
            reader.accept(patch, 0);
            patch.checkComplete();
            System.out.println("[testwindow] The game will not take the focus or the mouse");
            return writer.toByteArray();
        } catch (Throwable e) {
            // Java would ignore it, and then the game would take the mouse without any explanation
            System.err.println("[testwindow] This version of the window library is not supported");
            e.printStackTrace();
            Runtime.getRuntime().halt(1);
            return null;
        }
    }
}
