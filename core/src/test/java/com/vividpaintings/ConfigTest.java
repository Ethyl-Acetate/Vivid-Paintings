// `ConfigTest.java`: Tests that settings are saved, and that wrong values and damaged files do no harm
package com.vividpaintings;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTest {
    /**
     * Other tests must not save anything
     */
    @AfterEach
    void reset() throws Exception {
        for (Object[] value : new Object[][]{{"file", null}, {"damaged", false}, {"instance", new Config()}}) {
            Field field = Config.class.getDeclaredField((String) value[0]);
            field.setAccessible(true);
            field.set(null, value[1]);
        }
    }

    private static ConfigOption option(String name) {
        ConfigOption option = ConfigOption.find(ConfigOption.SERVER, name);
        return option == null ? ConfigOption.find(ConfigOption.CLIENT, name) : option;
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * Nobody should add a setting without a way to change it in the game
     */
    @Test
    void everySettingCanBeChanged() {
        for (Class<?> part : new Class<?>[]{Config.Server.class, Config.Client.class}) {
            List<ConfigOption> options = part == Config.Server.class ? ConfigOption.SERVER : ConfigOption.CLIENT;
            for (Field field : part.getFields()) {
                assertNotNull(ConfigOption.find(options, field.getName()), field.getName());
            }
            assertEquals(part.getFields().length, options.size());
        }
    }

    /**
     * Every setting has a name and a description in both languages
     */
    @Test
    void everySettingIsTranslated() throws Exception {
        for (String language : new String[]{"en_us", "zh_cn"}) {
            String texts = read(Paths.get(Config.class.getResource("/assets/vividpaintings/lang/" + language + ".json").toURI()));
            for (List<ConfigOption> options : Arrays.asList(ConfigOption.SERVER, ConfigOption.CLIENT)) {
                for (ConfigOption option : options) {
                    assertTrue(texts.contains("\"vividpaintings.config." + option.name() + "\""), option.name());
                    assertTrue(texts.contains("\"vividpaintings.config." + option.name() + ".hint\""), option.name());
                }
            }
        }
    }

    @Test
    void valuesAreChecked() {
        for (List<ConfigOption> options : Arrays.asList(ConfigOption.SERVER, ConfigOption.CLIENT)) {
            for (ConfigOption option : options) {
                assertEquals(option.fallback(), option.parse(ConfigOption.format(option.fallback())));
            }
        }
        assertEquals(100, option("maxImageSide").parse(" 100 "));
        assertEquals(0.5, option("megabytesPerSecondTotal").parse("0.5"));
        assertEquals("20", ConfigOption.format(option("megabytesPerSecondTotal").fallback()));
        assertEquals(true, option("smoothCloseUp").parse("TRUE"));
        for (String wrong : new String[]{"", "x", "15", "100.5", "1e9", "NaN", "-100", "Infinity", "true"}) {
            assertNull(option("maxImageSide").parse(wrong), wrong);
        }
        for (String wrong : new String[]{"", "1", "yes"}) {
            assertNull(option("reviewUploads").parse(wrong), wrong);
        }
    }

    /**
     * Changes are written to the file, and values that someone edited by hand are corrected
     */
    @Test
    void changesAreSaved(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("vividpaintings.json");
        Files.write(file, "{\"server\": {\"maxImageSide\": 1, \"maxAvoidBlocks\": 3}}".getBytes(StandardCharsets.UTF_8));
        Config.load(file);
        assertEquals(16, Config.server().maxImageSide);
        assertEquals(3, Config.server().maxAvoidBlocks);

        int[] calls = new int[1];
        Config.onChange(() -> calls[0]++);
        Config.change(Collections.singletonMap(option("videoMemoryMegabytes"), 100));
        Config.onChange(() -> {
        });
        assertEquals(1, calls[0]);
        assertEquals(100, Config.client().videoMemoryMegabytes);
        Config.load(file);
        assertEquals(100, Config.client().videoMemoryMegabytes);
        assertEquals(3, Config.server().maxAvoidBlocks);
    }

    /**
     * A file with a typo is kept until someone changes a setting in the game, and even then nothing gets lost
     */
    @Test
    void damagedFilesAreKept(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("vividpaintings.json");
        String content = "{\"server\": {\"maxImageSide\": 100,, }";
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        Config.load(file);
        assertEquals(8192, Config.server().maxImageSide);
        assertEquals(content, read(file));

        Config.change(Collections.singletonMap(option("maxImageSide"), 200));
        assertEquals(content, read(directory.resolve("vividpaintings.json.damaged")));
        assertFalse(read(file).equals(content));
        Config.load(file);
        assertEquals(200, Config.server().maxImageSide);
    }
}
