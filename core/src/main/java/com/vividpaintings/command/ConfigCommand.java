// `ConfigCommand.java`: Shows and changes settings with a command, used for the server and for the own computer
package com.vividpaintings.command;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

public final class ConfigCommand {
    // Can be used instead of a value
    private static final String DEFAULT = "default";

    private ConfigCommand() {
    }

    /**
     * Show all settings, show one of them, or change it
     * @param options   The settings that can be changed
     * @param arguments The name and the new value, both can be missing
     * @param change    Changes and saves the settings
     */
    public static void run(List<ConfigOption> options, String arguments, CommandOutput output, Consumer<Map<ConfigOption, Object>> change) {
        // 1. Show all of them
        String name = CommandText.first(arguments);
        if (name.isEmpty()) {
            for (ConfigOption option : options) {
                output.reply("command.config_value", option.name(), current(option));
            }
            return;
        }
        ConfigOption option = ConfigOption.find(options, name);
        if (option == null) {
            output.fail("command.config_unknown", name);
            return;
        }

        // 2. Show one of them
        String text = CommandText.rest(arguments);
        if (text.isEmpty()) {
            output.reply("command.config_value", option.name(), current(option));
            output.reply("config." + option.name() + ".hint");
            output.reply("command.config_default", ConfigOption.format(option.fallback()));
            return;
        }

        // 3. Change it
        Object value = text.equalsIgnoreCase(DEFAULT) ? option.fallback() : option.parse(text);
        if (value != null) {
            change.accept(Collections.singletonMap(option, value));
            output.reply("command.config_changed", option.name(), current(option));
        } else if (option.isSwitch()) {
            output.fail("command.config_switch", option.name());
        } else if (option.isLimited()) {
            output.fail("command.config_range", option.name(), limit(option, option.min()), limit(option, option.max()));
        } else {
            output.fail("command.config_min", option.name(), limit(option, option.min()));
        }
    }

    private static String current(ConfigOption option) {
        return ConfigOption.format(option.get(Config.current()));
    }

    /**
     * Helper to write a limit in the same way as the value
     */
    private static String limit(ConfigOption option, double value) {
        return ConfigOption.format(option.isWhole() ? (Object) (int) value : (Object) value);
    }

    /**
     * Get suggestions for the last word, see `run`
     */
    public static List<String> complete(List<ConfigOption> options, String arguments) {
        String[] words = CommandText.words(arguments);
        if (words.length == 1) return CommandText.matching(options.stream().map(ConfigOption::name), words[0]);

        ConfigOption option = ConfigOption.find(options, words[0]);
        if (option == null || words.length > 2) return Collections.emptyList();
        Stream<String> values = option.isSwitch() ? Stream.of("true", "false") : Stream.of(current(option));
        return CommandText.matching(Stream.concat(values, Stream.of(DEFAULT)), words[1]);
    }
}
