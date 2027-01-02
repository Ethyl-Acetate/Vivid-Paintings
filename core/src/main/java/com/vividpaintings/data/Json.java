// `Json.java`: Converts a `Tree` to JSON and back, used for files that should be easy to read and to repair
package com.vividpaintings.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.vividpaintings.VividPaintings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class Json {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private Json() {
    }

    public static String write(Tree tree) {
        return GSON.toJson(toJson(tree));
    }

    /**
     * Read a text
     * @throws IOException if it is not a valid JSON object
     */
    public static Tree read(String text) throws IOException {
        try {
            JsonElement json = GSON.fromJson(text, JsonElement.class);
            if (json == null || !json.isJsonObject()) throw new IOException("The file does not contain a JSON object");
            return (Tree) fromJson(json);
        } catch (JsonParseException | NumberFormatException e) {
            throw new IOException("The JSON file is damaged: " + e.getMessage(), e);
        }
    }

    public static void save(Path path, Tree tree) throws IOException {
        replace(path, write(tree));
    }

    /**
     * Replace a file, if anything goes wrong the old one stays intact
     */
    public static void replace(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.write(temporary, text.getBytes(StandardCharsets.UTF_8));
        Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Read a file that the game can also work without
     * <br>If it is damaged it gets another name, so it is not overwritten and can still be repaired
     * @return the content, null if the file does not exist or can not be read
     */
    public static Tree load(Path path) {
        if (!Files.exists(path)) return null;

        try {
            Tree tree = read(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            int version = DataFormat.versionOf(tree);
            if (version >= 1 && version <= DataFormat.VERSION) return DataFormat.upgrade(tree);
            VividPaintings.LOGGER.warn("The file {} was saved by a newer version of this mod, or it has no version", path);
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("The file {} could not be read: {}", path, e.getMessage());
        }

        try {
            Files.move(path, path.resolveSibling(path.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Could not rename the file {}", path, e);
        }
        return null;
    }

    private static JsonElement toJson(Object value) {
        if (value instanceof Tree tree) {
            JsonObject object = new JsonObject();
            for (Map.Entry<String, Object> entry : tree.values().entrySet()) {
                object.add(entry.getKey(), toJson(entry.getValue()));
            }
            return object;
        }
        if (value instanceof List<?> list) {
            JsonArray array = new JsonArray();
            for (Object element : list) {
                array.add(toJson(element));
            }
            return array;
        }
        if (value instanceof Boolean bool) return new JsonPrimitive(bool);
        if (value instanceof Number number) return new JsonPrimitive(number);
        return new JsonPrimitive((String) value);
    }

    /**
     * A helper function to convert any JSON value
     * @return the value, null if it is missing
     */
    private static Object fromJson(JsonElement json) {
        if (json.isJsonObject()) {
            Tree tree = new Tree();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                tree.put(entry.getKey(), fromJson(entry.getValue()));
            }
            return tree;
        }
        if (json.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement element : json.getAsJsonArray()) {
                list.add(fromJson(element));
            }
            return list;
        }
        if (json.isJsonNull()) return null;

        JsonPrimitive primitive = json.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isNumber()) return toNumber(primitive);
        return primitive.getAsString();
    }

    /**
     * Helper to get a number, big whole numbers would lose digits as a `double`
     */
    private static Number toNumber(JsonPrimitive primitive) {
        try {
            return Long.parseLong(primitive.getAsString());
        } catch (NumberFormatException e) {
            return primitive.getAsDouble();
        }
    }
}
