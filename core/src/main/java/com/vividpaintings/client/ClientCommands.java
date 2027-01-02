// `ClientCommands.java`: The commands for the own computer, nothing of this is sent to the server
package com.vividpaintings.client;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.command.CommandOutput;
import com.vividpaintings.command.CommandText;
import com.vividpaintings.command.ConfigCommand;
import com.vividpaintings.client.gui.ConfigMenu;
import com.vividpaintings.client.tile.ClientImages;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

public final class ClientCommands {
    // The name of the command, different from the one of the server as a game can only know one of them
    public static final String NAME = "vividpaintings_client";

    // Opens the menu with all settings, or changes one of them
    private static final String CONFIG = "config";

    // Deletes all images that were downloaded
    private static final String CLEAR_CACHE = "clear_cache";

    private ClientCommands() {
    }

    /**
     * Use the command
     * @param text Everything behind the name of the command
     */
    public static void run(String text, CommandOutput output) {
        String name = CommandText.first(text);
        String arguments = CommandText.rest(text);
        switch (name) {
            case "" -> {
                output.reply("command.help.client_config");
                output.reply("command.help.clear_cache");
            }
            case CONFIG -> {
                if (arguments.isEmpty()) {
                    // The chat is still open now, and it would also close the menu
                    PaintingClient.platform().afterFrame(() -> PaintingClient.platform().open(new ConfigMenu(() -> PaintingClient.platform().open(null))));
                } else {
                    ConfigCommand.run(ConfigOption.CLIENT, arguments, output, Config::change);
                }
            }
            case CLEAR_CACHE -> ClientImages.get().clearCache(bytes -> output.reply("command.cache_cleared", bytes / 1024 / 1024));
            default -> output.fail("command.unknown", name);
        }
    }

    /**
     * Get suggestions for the last word
     * @param text What was typed so far
     */
    public static List<String> complete(String text) {
        String[] words = CommandText.words(text);
        if (words.length == 1) return CommandText.matching(Stream.of(CONFIG, CLEAR_CACHE), words[0]);
        return words[0].equals(CONFIG) ? ConfigCommand.complete(ConfigOption.CLIENT, text.substring(words[0].length() + 1)) : Collections.emptyList();
    }
}
