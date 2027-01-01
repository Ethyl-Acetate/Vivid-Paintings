// `Log.java`: Writes messages to the log of the game, as each Minecraft version uses a different library for it
package com.vividpaintings;

/**
 * Every `{}` in a message is replaced by the next argument, an exception as the last argument is written completely
 */
public interface Log {
    void info(String message, Object... arguments);

    void warn(String message, Object... arguments);

    void error(String message, Object... arguments);
}
