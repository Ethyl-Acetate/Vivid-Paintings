// `OptionConfig.java`: Describes a list of settings to the mod `Configured`
package com.vividpaintings.configured;

import com.mrcrayfish.configured.api.ActionResult;
import com.mrcrayfish.configured.api.ConfigType;
import com.mrcrayfish.configured.api.IConfigEntry;
import com.mrcrayfish.configured.api.IConfigValue;
import com.mrcrayfish.configured.api.IModConfig;
import com.mrcrayfish.configured.api.ValueEntry;
import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientPlatform;
import com.vividpaintings.client.PaintingClient;
import com.vividpaintings.network.Packets;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * @param name    The name of the list, `client` or `server`
 * @param options The settings in the list
 */
record OptionConfig(String name, ConfigType type, List<ConfigOption> options) implements IModConfig {
    /**
     * Helper to create one of our texts
     */
    private static Component text(String key, Object... arguments) {
        return Component.translatable(VividPaintings.MOD_ID + "." + key, arguments);
    }

    /**
     * Helper to check whether the settings belong to the server the player is on
     */
    private boolean isRemote() {
        return options == ConfigOption.SERVER && PaintingClient.platform().connection() != ClientPlatform.Connection.NONE;
    }

    @Override
    public ConfigType getType() {
        return type;
    }

    @Override
    public String getFileName() {
        return VividPaintings.MOD_ID + ".json";
    }

    @Override
    public String getModId() {
        return VividPaintings.MOD_ID;
    }

    @Override
    public String getTranslationKey() {
        return VividPaintings.MOD_ID + ".gui.config." + name;
    }

    /**
     * Get the current values, every change is made to a copy until the player saves it
     */
    @Override
    public IConfigEntry createRootEntry() {
        boolean remote = isRemote();
        List<IConfigEntry> children = new ArrayList<>();
        for (ConfigOption option : options) {
            children.add(new ValueEntry(new Value(option, remote ? PaintingClient.serverValue(option) : option.get(Config.current()))));
        }
        return new Root(children);
    }

    /**
     * Save everything that was changed
     */
    @Override
    public ActionResult update(IConfigEntry entry) {
        Map<ConfigOption, Object> changes = new LinkedHashMap<>();
        for (IConfigEntry child : entry.getChildren()) {
            if (child.getValue() instanceof Value value && value.isChanged()) {
                changes.put(value.option, value.get());
            }
        }

        if (isRemote()) {
            PaintingClient.send(new Packets.ConfigChange(changes.entrySet().stream()
                    .map(change -> new Packets.Setting(change.getKey().name(), ConfigOption.format(change.getValue()))).toList()));
        } else {
            Config.change(changes);
        }
        return ActionResult.success();
    }

    /**
     * Check whether any value is not the default, then `Configured` offers to reset all of them
     */
    @Override
    public boolean isChanged() {
        return !isRemote() && options.stream().anyMatch(option -> !option.get(Config.current()).equals(option.fallback()));
    }

    @Override
    public Optional<Runnable> restoreDefaultsTask() {
        if (isRemote()) return Optional.empty();

        return Optional.of(() -> {
            Map<ConfigOption, Object> defaults = new LinkedHashMap<>();
            options.forEach(option -> defaults.put(option, option.fallback()));
            Config.change(defaults);
        });
    }

    /**
     * Check whether the player can change the settings now, the server checks this again
     */
    @Override
    public ActionResult canPlayerEdit(@Nullable Player player) {
        if (!isRemote()) return ActionResult.success();
        if (PaintingClient.platform().connection() == ClientPlatform.Connection.UNSUPPORTED) return ActionResult.fail(text("gui.config_unsupported"));

        // We already asked when joining the server, but the permission could have changed
        PaintingClient.send(new Packets.ConfigRequest());
        Packets.ServerConfig config = PaintingClient.serverConfig();
        if (config == null) return ActionResult.fail(text("gui.loading"));
        return config.allowed() ? ActionResult.success() : ActionResult.fail(text("error.config_forbidden"));
    }

    /**
     * The list itself
     */
    private record Root(List<IConfigEntry> children) implements IConfigEntry {
        @Override
        public List<IConfigEntry> getChildren() {
            return children;
        }

        @Override
        public boolean isRoot() {
            return true;
        }

        @Override
        public boolean isLeaf() {
            return false;
        }

        @Override
        public @Nullable IConfigValue<?> getValue() {
            return null;
        }

        @Override
        public String getEntryName() {
            return "";
        }

        @Override
        public @Nullable Component getTooltip() {
            return null;
        }

        @Override
        public @Nullable String getTranslationKey() {
            return null;
        }
    }

    /**
     * The value of a setting while the player changes it, this is an `Integer`, a `Double` or a `Boolean`
     */
    private static final class Value implements IConfigValue<Object> {
        private final ConfigOption option;
        private final Object saved;
        private Object current;

        private Value(ConfigOption option, Object saved) {
            this.option = option;
            this.saved = saved;
            this.current = saved;
        }

        @Override
        public Object get() {
            return current;
        }

        @Override
        public Object getDefault() {
            return option.fallback();
        }

        @Override
        public void set(Object value) {
            current = value;
        }

        @Override
        public boolean isValid(Object value) {
            return option.parse(ConfigOption.format(value)) != null;
        }

        @Override
        public boolean isDefault() {
            return current.equals(option.fallback());
        }

        @Override
        public boolean isChanged() {
            return !current.equals(saved);
        }

        @Override
        public void restore() {
            current = option.fallback();
        }

        @Override
        public Component getComment() {
            return text("config." + option.name() + ".hint");
        }

        @Override
        public String getTranslationKey() {
            return VividPaintings.MOD_ID + ".config." + option.name();
        }

        /**
         * Explain which numbers are allowed
         */
        @Override
        public Component getValidationHint() {
            String min = limit(option.min());
            return option.isLimited() ? text("command.config_range", getLabel(), min, limit(option.max())) : text("command.config_min", getLabel(), min);
        }

        private Component getLabel() {
            return Component.translatable(getTranslationKey());
        }

        /**
         * Helper to write a limit in the same way as the value
         */
        private String limit(double value) {
            return ConfigOption.format(option.isWhole() ? (Object) (int) value : (Object) value);
        }

        @Override
        public String getName() {
            return option.name();
        }

        @Override
        public void cleanCache() {
        }

        /**
         * All of our settings have an effect right away
         */
        @Override
        public boolean requiresWorldRestart() {
            return false;
        }

        @Override
        public boolean requiresGameRestart() {
            return false;
        }
    }
}
