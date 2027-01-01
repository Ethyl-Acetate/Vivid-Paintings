// `ByteReader.java`: Reads the compact binary format of our packets, never trusts any length
package com.vividpaintings.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class ByteReader {
    private final byte[] data;
    private int pos;

    public ByteReader(byte[] data) {
        this.data = data;
    }

    public int readByte() throws IOException {
        if (pos >= data.length) throw new IOException("The packet is too short");
        return data[pos++] & 255;
    }

    public long readNumber() throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = readByte();
            value |= (long) (next & 0x7F) << shift;
            if ((next & 0x80) == 0) return value;
        }
        throw new IOException("The number is too long");
    }

    public long readLong() throws IOException {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = value << 8 | readByte();
        }
        return value;
    }

    /**
     * Read bytes together with their number
     * @param max The largest number of bytes that is allowed
     */
    public byte[] readBytes(int max) throws IOException {
        long length = readNumber();
        // Check this first, otherwise a tiny packet could make us reserve a lot of memory
        if (length < 0 || length > max || length > data.length - pos) throw new IOException("Invalid length");

        pos += (int) length;
        return Arrays.copyOfRange(data, pos - (int) length, pos);
    }

    /**
     * Read a text
     * @param max The largest number of characters that is allowed
     */
    public String readText(int max) throws IOException {
        // A character needs at most three bytes, pairs of two characters need four
        String text = new String(readBytes(max * 3), StandardCharsets.UTF_8);
        if (text.length() > max) throw new IOException("The text is too long");
        return text;
    }

    /**
     * Check that nothing is left
     * @throws IOException if there is more data than expected
     */
    public void finish() throws IOException {
        if (pos != data.length) throw new IOException("The packet is too long");
    }
}
