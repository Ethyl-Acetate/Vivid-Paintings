// `ConsoleLog.java`: Prints messages to the console, used when no game is running
package com.vividpaintings;

final class ConsoleLog implements Log {
    @Override
    public void info(String message, Object... arguments) {
        print("INFO", message, arguments);
    }

    @Override
    public void warn(String message, Object... arguments) {
        print("WARN", message, arguments);
    }

    @Override
    public void error(String message, Object... arguments) {
        print("ERROR", message, arguments);
    }

    /**
     * A helper function to fill in the arguments
     */
    private static void print(String level, String message, Object[] arguments) {
        StringBuilder text = new StringBuilder(message);
        int pos = 0;
        for (Object argument : arguments) {
            pos = text.indexOf("{}", pos);
            // More arguments than places, this is usually an exception
            if (pos < 0) {
                text.append(' ').append(argument);
                break;
            }
            String value = String.valueOf(argument);
            text.replace(pos, pos + 2, value);
            pos += value.length();
        }
        System.out.println(level + " " + text);
    }
}
