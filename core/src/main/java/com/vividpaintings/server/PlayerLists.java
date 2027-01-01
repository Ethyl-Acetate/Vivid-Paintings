// `PlayerLists.java`: The favorites and the recently used pictures of each player, every player has an own JSON file
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Json;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * Only contains the IDs of gallery entries, they can belong to pictures that were deleted in the meantime
 */
final class PlayerLists {
    // The maximum number of favorites of a player
    static final int MAX_FAVORITES = 1000;

    // The number of recently used pictures that are remembered, these are three pages
    static final int MAX_RECENT = 54;

    private final Path directory;
    private final Executor disk;

    // Stays in memory until the server stops. These lists are small, and this way a file is never read while it is being written
    private final Map<UUID, Entry> players = new HashMap<>();

    /**
     * The lists of one player, the last entry that was added is always the first one
     */
    private record Lists(List<UUID> favorites, List<UUID> recent) {
        // The lists of a new player
        private static final Lists EMPTY = new Lists(Collections.emptyList(), Collections.emptyList());

        // How the lists are saved
        private static final Schema<Lists> SCHEMA = Schema.<Lists>builder()
                .add("Favorites", Type.list(Type.uuid(), MAX_FAVORITES), EMPTY.favorites, Lists::favorites)
                .add("Recent", Type.list(Type.uuid(), MAX_RECENT), EMPTY.recent, Lists::recent)
                .build(v -> new Lists(v.next(), v.next()));
    }

    /**
     * What we know about one player
     */
    private static final class Entry {
        private Lists lists;

        // What waits for being written, null if there is nothing to do
        private final AtomicReference<Lists> unsaved = new AtomicReference<>();

        private Entry(Lists lists) {
            this.lists = lists;
        }
    }

    /**
     * Constructor
     * @param directory The folder for all players
     * @param disk      Runs everything that writes to the disk, one after another
     */
    PlayerLists(Path directory, Executor disk) {
        this.directory = directory;
        this.disk = disk;
    }

    /**
     * Helper to get the file of a player
     */
    private Path path(UUID player) {
        return directory.resolve(player + ".json");
    }

    /**
     * A helper function to get the lists of a player, they are loaded when they are needed for the first time
     */
    private Entry entry(UUID player) {
        return players.computeIfAbsent(player, id -> {
            Tree tree = Json.load(path(id));
            return new Entry(tree == null ? Lists.EMPTY : Lists.SCHEMA.load(tree));
        });
    }

    /**
     * A helper function to change the lists of a player and to write them in the background
     */
    private void change(UUID player, Lists changed) {
        Entry entry = entry(player);
        if (changed.equals(entry.lists)) return;

        entry.lists = changed;
        // If the last one is still waiting, it just writes the new content instead
        if (entry.unsaved.getAndSet(changed) != null) return;
        disk.execute(() -> {
            try {
                Json.save(path(player), DataFormat.mark(Lists.SCHEMA.save(entry.unsaved.getAndSet(null))));
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not save the favorites of {}", player, e);
            }
        });
    }

    /**
     * Get the favorites of a player, the last one that was added is the first one
     */
    List<UUID> favorites(UUID player) {
        return entry(player).lists.favorites;
    }

    /**
     * Get the pictures a player used, the last one is the first one
     */
    List<UUID> recent(UUID player) {
        return entry(player).lists.recent;
    }

    /**
     * Add a favorite, nothing changes if it already is one
     * @return true if it is a favorite now, false if there are too many
     */
    boolean addFavorite(UUID player, UUID picture) {
        Lists lists = entry(player).lists;
        if (lists.favorites.contains(picture)) return true;
        if (lists.favorites.size() >= MAX_FAVORITES) return false;

        change(player, new Lists(toFront(lists.favorites, picture, MAX_FAVORITES), lists.recent));
        return true;
    }

    /**
     * Remove a favorite, nothing changes if it is none
     */
    void removeFavorite(UUID player, UUID picture) {
        Lists lists = entry(player).lists;
        change(player, new Lists(filter(lists.favorites, id -> !id.equals(picture)), lists.recent));
    }

    /**
     * Remember that a player used a picture
     */
    void use(UUID player, UUID picture) {
        Lists lists = entry(player).lists;
        change(player, new Lists(lists.favorites, toFront(lists.recent, picture, MAX_RECENT)));
    }

    /**
     * Forget everything that does not exist anymore
     */
    void forgetMissing(UUID player, Predicate<UUID> exists) {
        Lists lists = entry(player).lists;
        change(player, new Lists(filter(lists.favorites, exists), filter(lists.recent, exists)));
    }

    /**
     * Helper to get all elements that match a condition
     */
    private static List<UUID> filter(List<UUID> list, Predicate<UUID> condition) {
        return list.stream().filter(condition).toList();
    }

    /**
     * Helper to create a list where an element is the first one, the last ones are left out if there are too many
     */
    private static List<UUID> toFront(List<UUID> list, UUID first, int max) {
        List<UUID> changed = new ArrayList<>();
        changed.add(first);
        for (UUID other : list) {
            if (!other.equals(first) && changed.size() < max) {
                changed.add(other);
            }
        }
        return Collections.unmodifiableList(changed);
    }
}
