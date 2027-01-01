// `Patch.java`: Replaces methods of a class
package com.vividpaintings.testwindow;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

abstract class Patch extends ClassVisitor {
    // Constants of Windows, they put a window behind all others without changing anything else
    static final long HWND_BOTTOM = 1;
    static final int KEEP_SIZE_POSITION_AND_FOCUS = 0x13;

    private final Set<String> changed;
    // The methods that were not found yet
    private final Set<String> missing;

    /**
     * Constructor
     * @param methods The names of all methods that need another body
     */
    Patch(ClassVisitor output, String... methods) {
        super(Opcodes.ASM9, output);
        this.changed = new HashSet<>(Arrays.asList(methods));
        this.missing = new HashSet<>(changed);
    }

    /**
     * Change one of the methods
     * @param output Receives the new code
     * @return       receives the original code, null to remove it
     */
    abstract MethodVisitor change(MethodVisitor output, String name, String descriptor);

    /**
     * Called for every method of the class
     */
    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        if (!changed.contains(name)) return super.visitMethod(access, name, descriptor, signature, exceptions);

        missing.remove(name);
        // Some of them are native, and a native method can not have a body
        MethodVisitor output = super.visitMethod(access & ~Opcodes.ACC_NATIVE, name, descriptor, signature, exceptions);
        return change(output, name, descriptor);
    }

    /**
     * Make sure that nothing was renamed in this version of the library
     */
    void checkComplete() {
        if (!missing.isEmpty()) throw new IllegalStateException("These methods do not exist: " + missing);
    }

    /**
     * Helper to write a method that does nothing
     * @param number What it returns if the result is a number or a boolean. Objects are always `null`
     */
    static void writeEmpty(MethodVisitor output, String descriptor, int number) {
        Type result = Type.getReturnType(descriptor);
        output.visitCode();
        switch (result.getSort()) {
            case Type.VOID:
                break;
            case Type.BOOLEAN:
            case Type.INT:
                output.visitInsn(Opcodes.ICONST_0 + number);
                break;
            case Type.LONG:
                output.visitInsn(Opcodes.LCONST_0 + number);
                break;
            case Type.OBJECT:
                output.visitInsn(Opcodes.ACONST_NULL);
                break;
            default:
                throw new IllegalStateException("Unexpected result: " + descriptor);
        }
        output.visitInsn(result.getOpcode(Opcodes.IRETURN));
        // The real values are calculated by the writer
        output.visitMaxs(0, 0);
        output.visitEnd();
    }
}
