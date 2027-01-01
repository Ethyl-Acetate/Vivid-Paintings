// `Gallery.java`: The list of all uploaded pictures, saved with the world
package com.vividpaintings.server;

import com.vividpaintings.GalleryEntry;
import com.vividpaintings.VividPaintings;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.INBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class Gallery extends WorldSavedData {
    private final Map<UUID, GalleryEntry> entries = new LinkedHashMap<>();

    private Gallery() {
        super(VividPaintings.MOD_ID);
    }

    /**
     * Get the gallery of a server, creates it if needed
     */
    public static Gallery of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Gallery::new, VividPaintings.MOD_ID);
    }

    @Override
    public void load(CompoundNBT tag) {
        entries.clear();
        for (INBT element : tag.getList("Entries", Constants.NBT.TAG_COMPOUND)) {
            GalleryEntry entry = GalleryEntry.load((CompoundNBT) element);
            entries.put(entry.id(), entry);
        }
    }

    @Override
    public CompoundNBT save(CompoundNBT tag) {
        ListNBT list = new ListNBT();
        for (GalleryEntry entry : entries.values()) {
            list.add(entry.save());
        }
        tag.put("Entries", list);
        return tag;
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
        entries.put(entry.id(), entry);
        setDirty();
    }

    public void remove(UUID id) {
        entries.remove(id);
        setDirty();
    }

    public long countOf(UUID owner) {
        return entries.values().stream().filter(entry -> entry.owner().equals(owner)).count();
    }

    /**
     * Check whether any entry still uses an image
     */
    public boolean uses(String hash) {
        return entries.values().stream().anyMatch(entry -> entry.artwork().hash().equals(hash));
    }

    /**
     * Search the gallery, newest entries first
     * @param viewer    The player who searches, hidden entries of others are left out
     * @param moderator Whether the player can see hidden entries
     * @param mine      Whether to list only entries of the player
     * @param query     Text to find in the name or owner, empty to find everything
     */
    public List<GalleryEntry> search(UUID viewer, boolean moderator, boolean mine, String query) {
        String text = query.strip().toLowerCase(Locale.ROOT);
        return entries.values().stream()
                .filter(entry -> entry.owner().equals(viewer) || !mine && (moderator || !entry.hidden()))
                .filter(entry -> text.isEmpty() || entry.name().toLowerCase(Locale.ROOT).contains(text) ||
                                 entry.ownerName().toLowerCase(Locale.ROOT).contains(text))
                .sorted(Comparator.comparingLong(GalleryEntry::created).reversed())
                .toList();
    }
}
