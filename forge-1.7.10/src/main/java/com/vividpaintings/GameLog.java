// `GameLog.java`: Writes our messages to the log of the game
package com.vividpaintings;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class GameLog implements Log {
    private final Logger logger = LogManager.getLogger(VividPaintings.MOD_ID);

    @Override
    public void info(String message, Object... arguments) {
        logger.info(message, arguments);
    }

    @Override
    public void warn(String message, Object... arguments) {
        logger.warn(message, arguments);
    }

    @Override
    public void error(String message, Object... arguments) {
        logger.error(message, arguments);
    }
}
