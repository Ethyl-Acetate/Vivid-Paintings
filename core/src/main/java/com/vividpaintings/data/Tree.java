// `Tree.java`: Named values that can contain each other, the common form of everything that is saved
package com.vividpaintings.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Each Minecraft version converts this to its NBT format, and the gallery is saved as JSON.
 * <br>A value is a `Boolean`, a `Number`, a `String`, another `Tree` or a `List` of these.
 * NBT has no type for booleans, so they come back as numbers
 */
public final class Tree {
    private final Map<String, Object> values = new LinkedHashMap<>();

    /**
     * Search for a value
     * @return the value if found, null if not
     */
    public Object get(String name) {
        return values.get(name);
    }

    public Tree put(String name, Object value) {
        values.put(name, value);
        return this;
    }

    public Map<String, Object> values() {
        return Collections.unmodifiableMap(values);
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
