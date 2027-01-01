// `Hash.java`: Calculates the unique name of a file from its content
package com.vividpaintings.image;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class Hash {
    // The length of a hash in hex digits
    public static final int LENGTH = 64;

    private final MessageDigest digest = createDigest();

    /**
     * Calculate the hash of a complete file
     */
    public static String of(byte[] data) {
        Hash hash = new Hash();
        hash.add(data, 0, data.length);
        return hash.finish();
    }

    /**
     * Check whether a text can be used as a hash, and therefore safely as a file name
     */
    public static boolean isValid(String text) {
        if (text.length() != LENGTH) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) return false;
        }
        return true;
    }

    /**
     * Add the next part of a file
     */
    public void add(byte[] data, int offset, int length) {
        digest.update(data, offset, length);
    }

    /**
     * Get the hash of everything that was added
     */
    public String finish() {
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            // Normally this line is unreachable, every Java version has SHA-256
            throw new IllegalStateException(e);
        }
    }
}
