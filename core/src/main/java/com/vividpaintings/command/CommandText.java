// `CommandText.java`: Helps to read the text behind the name of a command
package com.vividpaintings.command;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class CommandText {
    // More suggestions would not fit on the screen
    private static final int MAX_SUGGESTIONS = 50;

    private CommandText() {
    }

    /**
     * Get the first word of a text
     * @return the word, empty if there is none
     */
    public static String first(String text) {
        String trimmed = text.trim();
        int end = trimmed.indexOf(' ');
        return end < 0 ? trimmed : trimmed.substring(0, end);
    }

    /**
     * Get everything behind the first word
     */
    public static String rest(String text) {
        String trimmed = text.trim();
        int end = trimmed.indexOf(' ');
        return end < 0 ? "" : trimmed.substring(end + 1).trim();
    }

    /**
     * Get all words of a text that the player is still typing
     * @return the words, the last one is empty if the text ends with a space
     */
    public static String[] words(String text) {
        return text.split(" +", -1);
    }

    /**
     * Get the possible values that start with what the player already typed
     */
    public static List<String> matching(Stream<String> values, String start) {
        String lower = start.toLowerCase(Locale.ROOT);
        return values.filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).distinct().limit(MAX_SUGGESTIONS).toList();
    }
}
