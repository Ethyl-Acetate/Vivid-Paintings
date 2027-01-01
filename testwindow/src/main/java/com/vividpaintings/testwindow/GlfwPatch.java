// `GlfwPatch.java`: Changes GLFW, the window library since Minecraft 1.13
package com.vividpaintings.testwindow;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * GLFW asks Windows which window is active in its own thread, and not which one the user really works with.
 * So the game can still lock the mouse after the user switched to another program
 */
final class GlfwPatch extends Patch {
    static final String CLASS = "org/lwjgl/glfw/GLFW";

    // Constants of GLFW
    private static final int FOCUSED = 0x20001;
    private static final int FOCUS_ON_SHOW = 0x2000C;
    private static final int CURSOR = 0x33001;

    private static final String FOCUS_CALLBACK = "org/lwjgl/glfw/GLFWWindowFocusCallbackI";

    /**
     * Constructor
     * <br>Everything that takes the focus, moves the mouse or tells the game about real input
     */
    GlfwPatch(ClassVisitor output) {
        super(output, "glfwCreateWindow", "glfwShowWindow", "glfwSetInputMode", "glfwSetWindowFocusCallback",
                "glfwFocusWindow", "glfwSetCursorPos", "glfwSetKeyCallback", "glfwSetCharCallback", "glfwSetCharModsCallback",
                "glfwSetMouseButtonCallback", "glfwSetCursorPosCallback", "glfwSetCursorEnterCallback", "glfwSetScrollCallback",
                "glfwSetDropCallback");
    }

    /**
     * Change one of the methods, the ones without a special case do nothing anymore
     */
    @Override
    MethodVisitor change(MethodVisitor output, String name, String descriptor) {
        switch (name) {
            case "glfwCreateWindow":
                return new MethodVisitor(Opcodes.ASM9, output) {
                    /**
                     * Open the window without the focus, also if it only becomes visible later
                     */
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        writeHint(this, FOCUSED);
                        writeHint(this, FOCUS_ON_SHOW);
                    }

                    /**
                     * Put the new window behind all others before the method returns it
                     */
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.LRETURN) {
                            visitInsn(Opcodes.DUP2);
                            writeBackground(this);
                        }
                        super.visitInsn(opcode);
                    }
                };
            case "glfwShowWindow":
                return new MethodVisitor(Opcodes.ASM9, output) {
                    /**
                     * Windows puts it in front of all others again when it becomes visible
                     */
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            visitVarInsn(Opcodes.LLOAD, 0);
                            writeBackground(this);
                        }
                        super.visitInsn(opcode);
                    }
                };
            case "glfwSetInputMode":
                return new MethodVisitor(Opcodes.ASM9, output) {
                    /**
                     * Ignore everything about the mouse
                     */
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        Label other = new Label();
                        visitVarInsn(Opcodes.ILOAD, 2);
                        visitLdcInsn(CURSOR);
                        visitJumpInsn(Opcodes.IF_ICMPNE, other);
                        visitInsn(Opcodes.RETURN);
                        visitLabel(other);
                        visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                    }
                };
            case "glfwSetWindowFocusCallback":
                writeFocusCallback(output);
                return null;
            default:
                writeEmpty(output, descriptor, 0);
                return null;
        }
    }

    /**
     * Helper to turn off an option for new windows
     */
    private static void writeHint(MethodVisitor output, int hint) {
        output.visitLdcInsn(hint);
        output.visitInsn(Opcodes.ICONST_0);
        output.visitMethodInsn(Opcodes.INVOKESTATIC, CLASS, "glfwWindowHint", "(II)V", false);
    }

    /**
     * Helper to put the window on the stack behind all others
     * <br>The changed class must only use the library itself, as some mod loaders hide our classes from it
     */
    private static void writeBackground(MethodVisitor output) {
        // Other systems than Windows decide about this on their own
        if (!System.getProperty("os.name").startsWith("Windows")) {
            output.visitInsn(Opcodes.POP2);
            return;
        }

        output.visitMethodInsn(Opcodes.INVOKESTATIC, "org/lwjgl/glfw/GLFWNativeWin32", "glfwGetWin32Window", "(J)J", false);
        output.visitLdcInsn(HWND_BOTTOM);
        for (int i = 0; i < 4; i++) {
            output.visitInsn(Opcodes.ICONST_0);
        }
        output.visitIntInsn(Opcodes.BIPUSH, KEEP_SIZE_POSITION_AND_FOCUS);
        output.visitMethodInsn(Opcodes.INVOKESTATIC, "org/lwjgl/system/windows/User32", "SetWindowPos", "(JJIIIII)Z", false);
        output.visitInsn(Opcodes.POP);
    }

    /**
     * Tell the game once that it has the focus, and never that it lost it
     */
    private static void writeFocusCallback(MethodVisitor output) {
        Label end = new Label();
        output.visitCode();
        // It is `null` when the window closes
        output.visitVarInsn(Opcodes.ALOAD, 2);
        output.visitJumpInsn(Opcodes.IFNULL, end);
        output.visitVarInsn(Opcodes.ALOAD, 2);
        output.visitVarInsn(Opcodes.LLOAD, 0);
        output.visitInsn(Opcodes.ICONST_1);
        output.visitMethodInsn(Opcodes.INVOKEINTERFACE, FOCUS_CALLBACK, "invoke", "(JZ)V", true);
        output.visitLabel(end);
        output.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        output.visitInsn(Opcodes.ACONST_NULL);
        output.visitInsn(Opcodes.ARETURN);
        output.visitMaxs(0, 0);
        output.visitEnd();
    }
}
