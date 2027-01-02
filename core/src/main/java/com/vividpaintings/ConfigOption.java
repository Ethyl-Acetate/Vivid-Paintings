// `ConfigOption.java`: Describes one setting, so menus, commands and packets do not have to know each of them
package com.vividpaintings;

import com.vividpaintings.image.ImageLimits;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * The value is always an `Integer`, a `Double` or a `Boolean`. Everything else works with its text
 */
public final class ConfigOption {
    // For numbers that have no useful upper limit
    private static final int UNLIMITED = Integer.MAX_VALUE;

    // The highest permission level of Minecraft
    private static final int MAX_LEVEL = 4;

    // The settings of the server, in the order in which they are shown. Every one has an effect as soon as it changes
    public static final List<ConfigOption> SERVER = List.of(
            new ConfigOption(Config.Server.class, "reviewUploads"),
            // More than this would match nearly everything
            new ConfigOption(Config.Server.class, "bannedImageTolerance", 0, 20),
            new ConfigOption(Config.Server.class, "maxImageSide", 16, ImageLimits.MAX_SIDE),
            new ConfigOption(Config.Server.class, "maxMegapixels", 1, 1000),
            new ConfigOption(Config.Server.class, "maxFileMegabytes", 1, 1024),
            new ConfigOption(Config.Server.class, "maxImagesPerPlayer", 0, UNLIMITED),
            new ConfigOption(Config.Server.class, "maxMegabytesPerPlayer", 1, UNLIMITED),
            new ConfigOption(Config.Server.class, "maxMegabytesTotal", 1, UNLIMITED),
            new ConfigOption(Config.Server.class, "megabytesPerSecondPerPlayer", 0.05, UNLIMITED),
            new ConfigOption(Config.Server.class, "megabytesPerSecondTotal", 0.05, UNLIMITED),
            // More would take too long, as all positions around the painting are checked
            new ConfigOption(Config.Server.class, "maxAvoidBlocks", 0, 8),
            new ConfigOption(Config.Server.class, "minSlideTicks", 1, 1200),
            new ConfigOption(Config.Server.class, "uploadPermissionLevel", 0, MAX_LEVEL),
            new ConfigOption(Config.Server.class, "editOwnPermissionLevel", 0, MAX_LEVEL),
            new ConfigOption(Config.Server.class, "editOthersPermissionLevel", 0, MAX_LEVEL),
            new ConfigOption(Config.Server.class, "deleteOthersPermissionLevel", 0, MAX_LEVEL),
            new ConfigOption(Config.Server.class, "moderatorPermissionLevel", 0, MAX_LEVEL),
            new ConfigOption(Config.Server.class, "configurePermissionLevel", 0, MAX_LEVEL)
    );

    // The settings of this computer, in the order in which they are shown
    public static final List<ConfigOption> CLIENT = List.of(
            new ConfigOption(Config.Client.class, "videoMemoryMegabytes", 64, 8192),
            new ConfigOption(Config.Client.class, "diskCacheMegabytes", 64, UNLIMITED),
            new ConfigOption(Config.Client.class, "tileUploadsPerFrame", 1, 64),
            new ConfigOption(Config.Client.class, "smoothCloseUp")
    );

    private final Field field;
    private final double min;
    private final double max;
    private final Object fallback;

    /**
     * Constructor
     * <br>For settings that can only be on or off
     * @param owner The part of the settings it belongs to
     * @param name  The name of the field, this is also its name in the file
     */
    private ConfigOption(Class<?> owner, String name) {
        this(owner, name, 0, 0);
    }

    /**
     * Constructor
     * <br>For numbers
     */
    private ConfigOption(Class<?> owner, String name, double min, double max) {
        this.min = min;
        this.max = max;
        try {
            this.field = owner.getField(name);
            this.fallback = field.get(owner == Config.Server.class ? new Config.Server() : new Config.Client());
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("There is no setting with the name " + name + ".", e);
        }
    }

    /**
     * Search for a setting
     * @param options Where to search
     * @return        the setting if found, null if not
     */
    public static ConfigOption find(List<ConfigOption> options, String name) {
        return options.stream().filter(option -> option.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    public String name() {
        return field.getName();
    }

    /**
     * Get the value it has if nobody changes it
     */
    public Object fallback() {
        return fallback;
    }

    public double min() {
        return min;
    }

    public double max() {
        return max;
    }

    public boolean isSwitch() {
        return fallback instanceof Boolean;
    }

    public boolean isWhole() {
        return fallback instanceof Integer;
    }

    /**
     * Check whether there is an upper limit
     */
    public boolean isLimited() {
        return max < UNLIMITED;
    }

    /**
     * Get the current value
     */
    public Object get(Config config) {
        try {
            return field.get(part(config));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Change the value without saving it, numbers that are too small or too large are corrected
     */
    void set(Config config, Object value) {
        Object corrected = value;
        if (value instanceof Integer number) {
            corrected = (int) Math.clamp((double) number, min, max);
        } else if (value instanceof Double number) {
            // Comparisons with an invalid number are always false
            corrected = number.isNaN() ? fallback : (Object) Math.clamp(number, min, max);
        }
        try {
            field.set(part(config), corrected);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Helper to get the object that contains the value
     */
    private Object part(Config config) {
        return field.getDeclaringClass() == Config.Server.class ? config.server : config.client;
    }

    /**
     * Read a value that was typed by a player
     * @return the value, null if it is not valid
     */
    public Object parse(String text) {
        String value = text.trim();
        if (isSwitch()) {
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "true" -> true;
                case "false" -> false;
                default -> null;
            };
        }

        try {
            double number = Double.parseDouble(value);
            // This is also false for `NaN`
            if (!(number >= min && number <= max)) return null;
            if (!isWhole()) return number;
            return number == Math.rint(number) ? (Object) (int) number : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Get the shortest text of a value, `parse` turns it back into the same value
     */
    public static String format(Object value) {
        return value instanceof Double number ? BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() : String.valueOf(value);
    }
}
