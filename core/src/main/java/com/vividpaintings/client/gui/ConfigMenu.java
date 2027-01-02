// `ConfigMenu.java`: Changes the settings of this computer and of the server
package com.vividpaintings.client.gui;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.client.ClientPlatform;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nothing changes until the player saves it. Outside of a world the settings of the server are the ones for singleplayer worlds
 */
public class ConfigMenu extends Menu {
    // Height of a row
    private static final int ROW = 24;

    // The top of the list
    private static final int TOP = 48;

    // Space between two buttons
    private static final int GAP = 4;

    // Width of the button that resets a setting
    private static final int RESET = 40;

    // Whole numbers with fewer steps than this get a slider, all other numbers a text box
    private static final int MAX_SLIDER = 64;

    // The maximum length of a number in a text box
    private static final int MAX_LENGTH = 12;

    private final Runnable back;
    private final Map<ConfigOption, Object> changes = new LinkedHashMap<>();
    private final Map<ConfigOption, String> typed = new LinkedHashMap<>(); // Numbers that are not valid, or not yet
    private final Map<ConfigOption, MenuHost.Control> resets = new LinkedHashMap<>(); // The visible buttons to reset a setting
    private MenuHost.Control save;
    private boolean server; // Whether the settings of the server are shown
    private int first; // The first visible row

    /**
     * Constructor
     * @param back Opens whatever was open before
     */
    public ConfigMenu(Runnable back) {
        super(Text.of("config"), null);
        this.back = back;
        // The values could have changed since the last time
        PaintingClient.requestServerConfig();
    }

    private static ClientPlatform.Connection connection() {
        return PaintingClient.platform().connection();
    }

    /**
     * Helper to find out why the settings of the server can not be changed
     * @return the reason, null if they can
     */
    private static Text problem() {
        return switch (connection()) {
            case NONE -> null;
            case UNSUPPORTED -> Text.of("config_unsupported").colored(Text.GRAY);
            case CONNECTED -> {
                Packets.ServerConfig config = PaintingClient.serverConfig();
                if (config == null) yield Text.of("loading").colored(Text.GRAY);
                yield config.allowed() ? null : Text.error("config_forbidden");
            }
        };
    }

    /**
     * Add one row for each setting that is visible
     */
    @Override
    protected void build() {
        int total = Math.min(width - 20, 420);
        int left = (width - total) / 2;
        int half = (total - GAP) / 2;
        host.button(left, 22, half, Text.of("config.client"), () -> show(false)).setEnabled(server);
        host.button(left + half + GAP, 22, half, Text.of("config.server"), () -> show(true)).setEnabled(!server);

        List<ConfigOption> options = options();
        resets.clear();
        first = Math.clamp(first, 0, Math.max(0, options.size() - visible()));
        for (int i = first; i < Math.min(options.size(), first + visible()); i++) {
            addRow(options.get(i), left, TOP + (i - first) * ROW, total);
        }

        save = host.button(left, height - 26, half, Text.of("save"), this::save);
        host.button(left + half + GAP, height - 26, half, Text.of("cancel"), this::close);
        update();
    }

    /**
     * Helper to get the number of rows that fit on the screen
     */
    private int visible() {
        return Math.max(1, (height - 32 - TOP) / ROW);
    }

    /**
     * Helper to get the settings of this tab that can be changed now
     */
    private List<ConfigOption> options() {
        if (!server) return ConfigOption.CLIENT;
        return problem() == null ? ConfigOption.SERVER : List.of();
    }

    private void show(boolean showServer) {
        server = showServer;
        first = 0;
        host.rebuild();
    }

    /**
     * A helper function to add the name of a setting, its value and a button to reset it
     */
    private void addRow(ConfigOption option, int left, int y, int total) {
        int valueWidth = Math.min(130, total / 3);
        int valueX = left + total - RESET - GAP - valueWidth;
        int labelWidth = valueX - left - 6;
        Text name = Text.config(option.name());
        Text hint = hint(option);

        // 1. The name is a button as well, because only widgets can explain themselves
        host.customButton(left, y, labelWidth, 20, name, (canvas, hovered) -> {
            boolean changed = changes.containsKey(option);
            int color = typed.containsKey(option) ? Text.RED : changed ? Text.YELLOW : Text.WHITE;
            canvas.shortText(name, left, y + 6, labelWidth, color);
        }, () -> {
        }).setHint(hint);

        // 2. The value
        Object value = value(option);
        if (option.isSwitch()) {
            host.button(valueX, y, valueWidth, Text.vanilla((Boolean) value ? "options.on" : "options.off"), () -> {
                set(option, !(Boolean) value);
                host.rebuild();
            }).setHint(hint);
        } else if (option.isWhole() && option.max() - option.min() <= MAX_SLIDER) {
            boolean level = option.name().endsWith("PermissionLevel");
            host.slider(valueX, y, valueWidth, (int) option.min(), (int) option.max(), (Integer) value,
                    number -> level ? Text.config("level." + number) : Text.literal(String.valueOf(number)), number -> set(option, number)).setHint(hint);
        } else {
            host.textBox(valueX + 1, y + 1, valueWidth - 2, 18, name, MAX_LENGTH, typed.getOrDefault(option, ConfigOption.format(value)), text -> {
                Object number = option.parse(text);
                typed.remove(option);
                if (number != null) {
                    set(option, number);
                } else {
                    typed.put(option, text);
                }
                update();
            }).setHint(hint);
        }

        // 3. Back to the default
        resets.put(option, host.button(left + total - RESET, y, RESET, Text.vanilla("controls.reset"), () -> {
            typed.remove(option);
            set(option, option.fallback());
            host.rebuild();
        }).setHint(Text.of("config_reset", describe(option, option.fallback()))));
    }

    /**
     * A helper function to create the explanation of a setting
     */
    private static Text hint(ConfigOption option) {
        Text description = Text.config(option.name() + ".hint");
        Text fallback = describe(option, option.fallback());
        if (option.isSwitch()) return Text.of("config_hint", description, fallback);

        Object min = option.isWhole() ? (Object) (int) option.min() : (Object) option.min();
        if (!option.isLimited()) return Text.of("config_hint_min", description, fallback, ConfigOption.format(min));
        Object max = option.isWhole() ? (Object) (int) option.max() : (Object) option.max();
        return Text.of("config_hint_range", description, fallback, ConfigOption.format(min), ConfigOption.format(max));
    }

    /**
     * Helper to show a value to the player
     */
    private static Text describe(ConfigOption option, Object value) {
        if (option.isSwitch()) return Text.vanilla((Boolean) value ? "options.on" : "options.off");
        return Text.literal(ConfigOption.format(value));
    }

    /**
     * Helper to get the value a setting has without the changes of the player
     */
    private Object saved(ConfigOption option) {
        boolean remote = ConfigOption.SERVER.contains(option) && connection() == ClientPlatform.Connection.CONNECTED;
        return remote ? PaintingClient.serverValue(option) : option.get(Config.current());
    }

    /**
     * Helper to get the value that is shown
     */
    private Object value(ConfigOption option) {
        return changes.getOrDefault(option, saved(option));
    }

    /**
     * Helper to remember a value, unless it is the one that is already saved
     */
    private void set(ConfigOption option, Object value) {
        if (value.equals(saved(option))) {
            changes.remove(option);
        } else {
            changes.put(option, value);
        }
        update();
    }

    /**
     * Helper to only allow saving if everything is valid, and resetting if there is something to reset
     */
    private void update() {
        save.setEnabled(typed.isEmpty());
        resets.forEach((option, button) -> button.setEnabled(typed.containsKey(option) || !value(option).equals(option.fallback())));
    }

    /**
     * Has to be called when the settings of the server arrived or changed
     */
    public void refresh() {
        host.rebuild();
    }

    /**
     * Save all changes, the ones of a server are sent to it
     */
    private void save() {
        Map<ConfigOption, Object> local = new LinkedHashMap<>(changes);
        if (connection() != ClientPlatform.Connection.NONE) {
            List<Packets.Setting> remote = new ArrayList<>();
            for (ConfigOption option : ConfigOption.SERVER) {
                Object value = local.remove(option);
                if (value != null) {
                    remote.add(new Packets.Setting(option.name(), ConfigOption.format(value)));
                }
            }
            if (!remote.isEmpty() && problem() == null) {
                PaintingClient.send(new Packets.ConfigChange(remote));
            }
        }
        if (!local.isEmpty()) {
            Config.change(local);
        }
        close();
    }

    /**
     * Scroll through the list
     */
    @Override
    public void scroll(int direction) {
        first += direction;
        host.rebuild();
    }

    /**
     * Go back without saving anything
     */
    @Override
    public void close() {
        back.run();
    }

    /**
     * Draw the title, and why there are no settings
     */
    @Override
    public void draw(Canvas canvas, int mouseX, int mouseY) {
        canvas.centeredText(title(), width / 2, 8, Text.WHITE);
        Text problem = server ? problem() : null;
        if (problem != null) {
            canvas.centeredText(problem, width / 2, height / 2, problem.color());
        }
        int total = Math.min(width - 20, 420);
        ScrollBar.draw(canvas, (width + total) / 2 + 3, TOP, visible() * ROW - 4, first, visible(), options().size());
    }
}
