// `CommandOutput.java`: Shows the result of a command to the one who used it
package com.vividpaintings.command;

public interface CommandOutput {
    /**
     * Show a line of text
     * @param message   The translation key of a text without the ID of this mod, which always comes first
     * @param arguments Inserted into the text
     */
    void reply(String message, Object... arguments);

    /**
     * Show a line of text that explains why the command did not work, see `reply`
     */
    void fail(String message, Object... arguments);
}
