// `Names.java`: Cleans names that come from players, they are shown to others and written to the log
package com.vividpaintings.data;

public final class Names {
    // Starts a color code in Minecraft
    private static final char COLOR_CODE = '\u00A7';

    // The maximum length of the name of a player
    public static final int MAX_PLAYER = 64;

    private Names() {
    }

    /**
     * Remove everything from a text that is not a visible character, and shorten it
     * <br>A line break in a name would allow players to write fake lines into the log of the server
     */
    public static String clean(String text, int max) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (!isAllowed(c)) continue;
            // Never cut a character into two halves
            if (result.length() + Character.charCount(c) > max) break;
            result.appendCodePoint(c);
        }
        return result.toString().trim();
    }

    /**
     * Helper to check a single character
     */
    private static boolean isAllowed(int c) {
        if (c == COLOR_CODE) return false;

        return switch (Character.getType(c)) {
            // Control characters, line breaks, invisible characters that change the direction of the text, and broken ones
            case Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.FORMAT,
                 Character.SURROGATE, Character.PRIVATE_USE -> false;
            default -> true;
        };
    }
}
