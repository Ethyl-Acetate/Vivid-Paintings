// `ByteWriter.java`: Writes the compact binary format of our packets
package com.vividpaintings.data;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class ByteWriter {
    private byte[] data = new byte[256];
    private int size;

    public void writeByte(int value) {
        reserve(1);
        data[size++] = (byte) value;
    }

    /**
     * Write a number with 7 bits per byte, so small numbers need less space
     */
    public void writeNumber(long value) {
        while ((value & ~0x7FL) != 0) {
            writeByte((int) value & 0x7F | 0x80);
            value >>>= 7;
        }
        writeByte((int) value);
    }

    /**
     * Write all 8 bytes of a number, better for random numbers
     */
    public void writeLong(long value) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            writeByte((int) (value >>> shift));
        }
    }

    /**
     * Write bytes together with their number
     */
    public void writeBytes(byte[] value) {
        writeNumber(value.length);
        reserve(value.length);
        System.arraycopy(value, 0, data, size, value.length);
        size += value.length;
    }

    public void writeText(String value) {
        writeBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    public byte[] toBytes() {
        return Arrays.copyOf(data, size);
    }

    private void reserve(int count) {
        if (size + count > data.length) {
            data = Arrays.copyOf(data, Math.max(data.length * 2, size + count));
        }
    }
}
