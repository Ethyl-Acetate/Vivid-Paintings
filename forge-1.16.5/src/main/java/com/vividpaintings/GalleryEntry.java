// `GalleryEntry.java`: One uploaded picture as it is listed in the gallery
package com.vividpaintings;

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.network.PacketBuffer;

import java.util.UUID;

/**
 * Describes a picture in the gallery
 * @param id        A random ID
 * @param artwork   The image, several entries can share the same one
 * @param name      The name chosen by its owner
 * @param owner     UUID of the player who uploaded it
 * @param ownerName Name of that player at the time of the upload
 * @param hidden    Whether only its owner can see and use it
 * @param width     Suggested width in blocks
 * @param height    Suggested height in blocks
 * @param created   When it was uploaded, in milliseconds
 */
public record GalleryEntry(UUID id, Artwork artwork, String name, UUID owner, String ownerName, boolean hidden,
                           int width, int height, long created) {
    // The maximum length of a name
    public static final int MAX_NAME = 100;

    // The maximum length of a player name
    private static final int MAX_OWNER = 64;

    /**
     * Create a copy with a different visibility
     */
    public GalleryEntry withHidden(boolean value) {
        return new GalleryEntry(id, artwork, name, owner, ownerName, value, width, height, created);
    }

    public void write(PacketBuffer buf) {
        buf.writeUUID(id);
        artwork.write(buf);
        buf.writeUtf(name, MAX_NAME);
        buf.writeUUID(owner);
        buf.writeUtf(ownerName, MAX_OWNER);
        buf.writeBoolean(hidden);
        buf.writeVarInt(width);
        buf.writeVarInt(height);
        buf.writeLong(created);
    }

    public static GalleryEntry read(PacketBuffer buf) {
        return new GalleryEntry(buf.readUUID(), Artwork.read(buf), buf.readUtf(MAX_NAME),
                buf.readUUID(), buf.readUtf(MAX_OWNER), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readLong());
    }

    public CompoundNBT save() {
        CompoundNBT tag = new CompoundNBT();
        tag.putUUID("Id", id);
        tag.put("Artwork", artwork.save());
        tag.putString("Name", name);
        tag.putUUID("Owner", owner);
        tag.putString("OwnerName", ownerName);
        tag.putBoolean("Hidden", hidden);
        tag.putInt("Width", width);
        tag.putInt("Height", height);
        tag.putLong("Created", created);
        return tag;
    }

    public static GalleryEntry load(CompoundNBT tag) {
        return new GalleryEntry(tag.getUUID("Id"), Artwork.load(tag.getCompound("Artwork")), tag.getString("Name"),
                tag.getUUID("Owner"), tag.getString("OwnerName"), tag.getBoolean("Hidden"),
                tag.getInt("Width"), tag.getInt("Height"), tag.getLong("Created"));
    }
}
