// `UserException.java`: A problem that is shown to the player, as they can do something about it
package com.vividpaintings.client;

import com.vividpaintings.client.gui.Text;

final class UserException extends Exception {
    final transient Text text;

    /**
     * Constructor
     * <br>See `Text.error` for the parameters
     */
    UserException(String key, Object... arguments) {
        super(key);
        this.text = Text.error(key, arguments);
    }
}
