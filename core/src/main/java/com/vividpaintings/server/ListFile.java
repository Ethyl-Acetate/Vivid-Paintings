// `ListFile.java`: Saves a list as a JSON file in the background
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Json;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Used for small lists that the server can also work without. The gallery is more important, it has its own file
 */
final class ListFile<T> {
    private static final String KEY_ENTRIES = "Entries";

    private final Path path;
    private final Type<T> type;
    private final Executor disk;

    // What waits for being written, null if there is nothing to do
    private final AtomicReference<List<T>> unsaved = new AtomicReference<>();

    /**
     * Constructor
     * @param type How a single element is saved
     * @param disk Runs everything that writes to the disk, one after another
     */
    ListFile(Path path, Type<T> type, Executor disk) {
        this.path = path;
        this.type = type;
        this.disk = disk;
    }

    /**
     * Read the file, elements that are damaged are left out
     * @return the elements, empty if there is no file
     */
    List<T> load() {
        List<T> result = new ArrayList<>();
        Tree tree = Json.load(path);
        if (tree == null || !(tree.get(KEY_ENTRIES) instanceof List<?> list)) return result;

        for (Object saved : list) {
            T element = type.load(saved);
            if (element != null) {
                result.add(element);
            }
        }
        return result;
    }

    /**
     * Write the list in the background
     * <br>If the last one is still waiting, it just writes the new content instead
     */
    void save(Collection<T> content) {
        if (unsaved.getAndSet(new ArrayList<>(content)) != null) return;

        disk.execute(() -> {
            List<Object> list = new ArrayList<>();
            for (T element : unsaved.getAndSet(null)) {
                list.add(type.save(element));
            }
            try {
                Json.save(path, DataFormat.mark(new Tree()).put(KEY_ENTRIES, list));
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not save {}", path, e);
            }
        });
    }
}
