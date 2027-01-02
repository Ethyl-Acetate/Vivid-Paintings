// `Gallery.java`: The list of all uploaded pictures, saved as a JSON file in the folder of the world
package com.vividpaintings.server;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Json;
import com.vividpaintings.data.Tree;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

public final class Gallery {
    private static final String KEY_ENTRIES = "Entries";

    private final Path path;
    private final Executor disk;
    private final Map<UUID, GalleryEntry> entries = new LinkedHashMap<>();

    // Calculated from the entries, so they do not have to be searched for every request
    private final Map<String, List<GalleryEntry>> byFile = new HashMap<>();
    private final Map<UUID, Usage> byOwner = new HashMap<>();
    private long totalSize;

    // Whether the file could not be read completely. Then nothing may be changed or deleted, so it can still be repaired
    private boolean locked;

    private volatile boolean failed; // Whether the last attempt to write the file failed

    // The entries that wait for being written, null if there is nothing to do
    private final AtomicReference<List<GalleryEntry>> unsaved = new AtomicReference<>();

    /**
     * What a player has uploaded
     */
    private static final class Usage {
        private int count;
        private long size;
    }

    /**
     * Constructor
     * <br>Loads the gallery if it exists
     * @param disk Runs everything that writes to the disk, one after another
     */
    public Gallery(Path path, Executor disk) {
        this.path = path;
        this.disk = disk;
        if (!Files.exists(path)) return;

        try {
            load(Json.read(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            lock(e.getMessage());
        }
    }

    /**
     * A helper function to read all entries
     */
    private void load(Tree tree) {
        int version = DataFormat.versionOf(tree);
        if (version < 1 || version > DataFormat.VERSION) {
            lock("It was saved by a newer version of this mod, or it has no version");
            return;
        }
        if (!(DataFormat.upgrade(tree).get(KEY_ENTRIES) instanceof List<?> list)) {
            lock("It has no entries");
            return;
        }

        int damaged = 0;
        for (Object saved : list) {
            GalleryEntry entry = GalleryEntry.SCHEMA.load(saved);
            if (entry == null || entry.artwork().isBlank() || entries.containsKey(entry.id())) {
                damaged++;
            } else {
                add(entry);
            }
        }
        if (damaged > 0) {
            lock(damaged + " entries are damaged");
        }
    }

    private void lock(String reason) {
        locked = true;
        VividPaintings.LOGGER.error("The gallery {} could not be loaded: {}. Nothing will be changed or deleted until it is repaired " +
                                    "and the server is restarted", path, reason);
    }

    /**
     * Check whether nothing can be changed because the file is damaged
     */
    public boolean isLocked() {
        return locked;
    }

    /**
     * Write the gallery in the background
     * <br>If the last one is still waiting, it just writes the new content instead
     */
    public void save() {
        if (locked) return;

        // Entries never change, so a copy of the list is enough
        if (unsaved.getAndSet(new ArrayList<>(entries.values())) == null) {
            disk.execute(() -> write(unsaved.getAndSet(null)));
        }
    }

    /**
     * A helper function to replace the file
     */
    private void write(List<GalleryEntry> content) {
        List<Object> list = new ArrayList<>();
        for (GalleryEntry entry : content) {
            list.add(GalleryEntry.SCHEMA.save(entry));
        }
        Tree tree = DataFormat.mark(new Tree()).put(KEY_ENTRIES, list);

        try {
            Json.save(path, tree);
            failed = false;
        } catch (IOException e) {
            failed = true;
            VividPaintings.LOGGER.error("Could not save the gallery {}", path, e);
        }
    }

    /**
     * Try to write the gallery again if it failed before
     */
    public void saveAgain() {
        if (failed) {
            save();
        }
    }

    /**
     * Search for an entry
     * @return the entry if found, null if not
     */
    public GalleryEntry get(UUID id) {
        return entries.get(id);
    }

    /**
     * Add an entry, or replace the one with the same ID
     */
    public void put(GalleryEntry entry) {
        // Keep the position if it only changes
        GalleryEntry previous = entries.get(entry.id());
        if (previous != null) {
            forget(previous);
        }
        add(entry);
        save();
    }

    public void remove(UUID id) {
        GalleryEntry entry = entries.remove(id);
        if (entry != null) {
            forget(entry);
            save();
        }
    }

    /**
     * A helper function to add an entry to all lists
     */
    private void add(GalleryEntry entry) {
        entries.put(entry.id(), entry);
        Usage usage = byOwner.computeIfAbsent(entry.owner(), id -> new Usage());
        usage.count++;
        usage.size += entry.totalSize();
        for (String file : entry.artwork().files()) {
            List<GalleryEntry> users = byFile.computeIfAbsent(file, key -> new ArrayList<>());
            // Several entries share the same file
            if (users.isEmpty()) {
                totalSize += entry.sizeOf(file);
            }
            users.add(entry);
        }
    }

    /**
     * A helper function to undo the calculations of an entry
     */
    private void forget(GalleryEntry entry) {
        Usage usage = byOwner.get(entry.owner());
        usage.count--;
        usage.size -= entry.totalSize();
        if (usage.count == 0) {
            byOwner.remove(entry.owner());
        }
        for (String file : entry.artwork().files()) {
            List<GalleryEntry> users = byFile.get(file);
            users.removeIf(other -> other.id().equals(entry.id()));
            if (users.isEmpty()) {
                byFile.remove(file);
                totalSize -= entry.sizeOf(file);
            }
        }
    }

    /**
     * Get the number of pictures a player uploaded
     */
    public int countOf(UUID owner) {
        Usage usage = byOwner.get(owner);
        return usage == null ? 0 : usage.count;
    }

    /**
     * Get the size of all pictures a player uploaded
     */
    public long sizeOf(UUID owner) {
        Usage usage = byOwner.get(owner);
        return usage == null ? 0 : usage.size;
    }

    /**
     * Get the size of all files together
     */
    public long totalSize() {
        return totalSize;
    }

    /**
     * Get all entries that use a file
     */
    public List<GalleryEntry> usersOf(String file) {
        return byFile.getOrDefault(file, Collections.emptyList());
    }

    /**
     * Get all entries that wait for a review, the oldest ones first
     */
    public List<GalleryEntry> pending() {
        return entries.values().stream().filter(GalleryEntry::pending).sorted(Comparator.comparingLong(GalleryEntry::created)).toList();
    }

    /**
     * Get everything a player uploaded
     */
    public List<GalleryEntry> ofPlayer(UUID owner) {
        return entries.values().stream().filter(entry -> entry.owner().equals(owner)).toList();
    }

    /**
     * Get all entries, the oldest one is the first one
     */
    public Collection<GalleryEntry> all() {
        return Collections.unmodifiableCollection(entries.values());
    }

    /**
     * Get the hashes of all files that are needed
     */
    public Set<String> files() {
        return new HashSet<>(byFile.keySet());
    }

    /**
     * Helper to check whether a player can find an entry in the gallery
     * @param moderator Whether the player can see everything of others
     */
    private static boolean isVisible(GalleryEntry entry, UUID viewer, boolean moderator) {
        return entry.isPublic() || moderator || entry.owner().equals(viewer);
    }

    /**
     * Search the gallery
     * @param viewer    The player who searches, entries of others that are not public are left out
     * @param moderator Whether the player can see them
     * @param search    What to look for
     * @param listed    The favorites or the recently used entries of the player in their own order, only used if the search needs them
     */
    public List<GalleryEntry> search(UUID viewer, boolean moderator, GallerySearch search, List<UUID> listed) {
        // 1. Where to look, the newest entries go first
        Stream<GalleryEntry> found = switch (search.tab()) {
            case ALL -> entries.values().stream().sorted(Comparator.comparingLong(GalleryEntry::created).reversed());
            case MINE -> entries.values().stream().filter(entry -> entry.owner().equals(viewer))
                    .sorted(Comparator.comparingLong(GalleryEntry::created).reversed());
            // Some of them could have been deleted in the meantime
            case FAVORITES, RECENT -> listed.stream().map(entries::get).filter(Objects::nonNull);
        };

        // 2. Leave out everything that does not match
        String text = search.query().strip().toLowerCase(Locale.ROOT);
        found = found.filter(entry -> isVisible(entry, viewer, moderator))
                .filter(entry -> search.tag().isEmpty() || entry.tags().contains(search.tag()))
                .filter(entry -> text.isEmpty() || entry.name().toLowerCase(Locale.ROOT).contains(text) ||
                                 entry.ownerName().toLowerCase(Locale.ROOT).contains(text) ||
                                 entry.tags().stream().anyMatch(tag -> tag.contains(text)));

        // 3. Sort them, entries with the same name stay in the order from above
        return (switch (search.sort()) {
            case NEWEST -> found;
            case NAME -> found.sorted(Comparator.comparing(GalleryEntry::name, String.CASE_INSENSITIVE_ORDER));
            case UPLOADER -> found.sorted(Comparator.comparing(GalleryEntry::ownerName, String.CASE_INSENSITIVE_ORDER));
        }).toList();
    }

    /**
     * Get the tags of all entries a player can see, see `search`
     * @param max The maximum number of tags
     * @return    the tags, the most common ones first
     */
    public List<String> tags(UUID viewer, boolean moderator, int max) {
        Map<String, Integer> counts = new HashMap<>();
        for (GalleryEntry entry : entries.values()) {
            // A tag must not tell anything about pictures that are not public
            if (!isVisible(entry, viewer, moderator)) continue;
            for (String tag : entry.tags()) {
                counts.merge(tag, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(max).map(Map.Entry::getKey).toList();
    }
}
