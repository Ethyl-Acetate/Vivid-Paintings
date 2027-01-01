// `DisplayPatch.java`: Changes LWJGL 2, the window library before Minecraft 1.13. Only its version for Windows
package com.vividpaintings.testwindow;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * LWJGL 2 always brings its window to the front, and it moves the mouse without looking at the focus at all
 */
final class DisplayPatch extends Patch {
    static final String CLASS = "org/lwjgl/opengl/WindowsDisplay";

    // Shows a window of Windows without the focus
    private static final int SW_SHOWNA = 8;
    // Changes a window of Windows without giving it the focus
    private static final long SWP_NOACTIVATE = 0x10;

    /**
     * Constructor
     * <br>Everything that takes the focus, moves the mouse or reads real input
     */
    DisplayPatch(ClassVisitor output) {
        super(output, "setForegroundWindow", "setFocus", "grabMouse", "setCursorPosition", "updateClipping",
                "pollMouse", "readMouse", "pollKeyboard", "readKeyboard", "isActive", "createWindow", "setResizable");
    }

    /**
     * Change one of the methods, the ones without a special case do nothing anymore
     */
    @Override
    MethodVisitor change(MethodVisitor output, String name, String descriptor) {
        if (name.equals("createWindow")) {
            return new MethodVisitor(Opcodes.ASM9, output) {
                /**
                 * Replace the last parameter of `showWindow`, and put the window behind all others afterwards
                 */
                @Override
                public void visitMethodInsn(int opcode, String owner, String method, String parameters, boolean isInterface) {
                    if (method.equals("showWindow")) {
                        visitInsn(Opcodes.POP);
                        visitIntInsn(Opcodes.BIPUSH, SW_SHOWNA);
                    }
                    super.visitMethodInsn(opcode, owner, method, parameters, isInterface);
                    if (method.equals("showWindow")) {
                        visitVarInsn(Opcodes.ALOAD, 0);
                        visitFieldInsn(Opcodes.GETFIELD, CLASS, "hwnd", "J");
                        visitLdcInsn(HWND_BOTTOM);
                        for (int i = 0; i < 4; i++) {
                            visitInsn(Opcodes.ICONST_0);
                        }
                        visitLdcInsn((long) KEEP_SIZE_POSITION_AND_FOCUS);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, CLASS, "setWindowPos", "(JJIIIIJ)Z", false);
                        visitInsn(Opcodes.POP);
                    }
                }
            };
        }
        if (name.equals("setResizable")) {
            return new MethodVisitor(Opcodes.ASM9, output) {
                /**
                 * Add an option to the last parameter of `setWindowPos`
                 */
                @Override
                public void visitMethodInsn(int opcode, String owner, String method, String parameters, boolean isInterface) {
                    if (method.equals("setWindowPos")) {
                        visitLdcInsn(SWP_NOACTIVATE);
                        visitInsn(Opcodes.LOR);
                    }
                    super.visitMethodInsn(opcode, owner, method, parameters, isInterface);
                }
            };
        }
        // Only `isActive` returns something, the game always has the focus
        writeEmpty(output, descriptor, 1);
        return null;
    }
}
