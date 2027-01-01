// `Parts.java`: A file that is put together from parts of another one, without copying them
package com.vividpaintings.image;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Files can have a size of many megabytes, and the server only has to know whether anything would change.
 * So it compares the parts directly instead of building the whole file again
 */
final class Parts {
    // Normal files have a few hundred parts, each one needs some memory
    private static final int MAX = 200_000;

    private final List<Part> parts = new ArrayList<>();
    private int size;

    private record Part(byte[] data, int offset, int length) {
    }

    void add(byte... data) throws IOException {
        add(data, 0, data.length);
    }

    /**
     * Add a range of bytes, they must not be changed afterwards
     */
    void add(byte[] data, int offset, int length) throws IOException {
        if (length == 0) return;

        size = Math.addExact(size, length);
        // Most parts directly follow the previous one, so they can be joined
        Part last = parts.isEmpty() ? null : parts.get(parts.size() - 1);
        if (last != null && last.data == data && last.offset + last.length == offset) {
            parts.set(parts.size() - 1, new Part(data, last.offset, last.length + length));
            return;
        }
        if (parts.size() >= MAX) throw new IOException("The file has too many parts");
        parts.add(new Part(data, offset, length));
    }

    /**
     * Add a whole number with a fixed number of bytes, the highest byte comes first
     */
    void addNumber(long value, int bytes) throws IOException {
        byte[] data = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            data[i] = (byte) (value >>> 8 * (bytes - 1 - i));
        }
        add(data);
    }

    void addAll(Parts other) throws IOException {
        for (Part part : other.parts) {
            add(part.data, part.offset, part.length);
        }
    }

    int size() {
        return size;
    }

    boolean isEmpty() {
        return size == 0;
    }

    /**
     * Put everything together
     */
    byte[] toBytes() {
        byte[] result = new byte[size];
        int pos = 0;
        for (Part part : parts) {
            System.arraycopy(part.data, part.offset, result, pos, part.length);
            pos += part.length;
        }
        return result;
    }

    /**
     * Check whether the result would be exactly the same as a file
     */
    boolean matches(byte[] file) {
        if (file.length != size) return false;

        int pos = 0;
        for (Part part : parts) {
            // Parts of the same file at the same place are always equal
            if (part.data != file || part.offset != pos) {
                for (int i = 0; i < part.length; i++) {
                    if (part.data[part.offset + i] != file[pos + i]) return false;
                }
            }
            pos += part.length;
        }
        return true;
    }
}
