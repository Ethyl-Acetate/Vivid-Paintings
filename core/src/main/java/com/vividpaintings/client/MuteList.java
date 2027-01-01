// `MuteList.java`: The images this player does not want to see, saved in the config folder and never sent to the server
package com.vividpaintings.client;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Json;
import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class MuteList {
    // More would make the file too large
    private static final int MAX_ENTRIES = 10000;

    private static MuteList instance;

    private final Path path; // Null if it is not saved
    private final Map<String, Image> images = new LinkedHashMap<>(); // The key is the hash of the original file
    private final Map<UUID, Uploader> uploaders = new LinkedHashMap<>();
    private Mode mode = Mode.LISTED;

    public enum Mode {
        LISTED, // Only the images and uploaders on the list
        OTHERS, // Everything that was not uploaded by this player
        ALL
    }

    /**
     * A muted image
     * @param name Only helps the player to find it again
     */
    public record Image(String hash, String name) {
        // How an image is saved
        private static final Schema<Image> SCHEMA = Schema.<Image>builder()
                .require("Image", Type.text(Hash.LENGTH, Hash::isValid), Image::hash)
                .add("Name", Type.name(GalleryEntry.MAX_NAME), "", Image::name)
                .build(v -> new Image(v.next(), v.next()));
    }

    /**
     * A player whose images are muted
     */
    public record Uploader(UUID id, String name) {
        // How an uploader is saved
        private static final Schema<Uploader> SCHEMA = Schema.<Uploader>builder()
                .require("Id", Type.uuid(), Uploader::id)
                .add("Name", Type.name(Names.MAX_PLAYER), "", Uploader::name)
                .build(v -> new Uploader(v.next(), v.next()));
    }

    /**
     * Everything that is saved
     */
    private record Content(Mode mode, List<Image> images, List<Uploader> uploaders) {
        // How the whole list is saved
        private static final Schema<Content> SCHEMA = Schema.<Content>builder()
                .add("Mode", Type.choice(Mode.class), Mode.LISTED, Content::mode)
                .add("Images", Type.list(Image.SCHEMA, MAX_ENTRIES), Collections.emptyList(), Content::images)
                .add("Uploaders", Type.list(Uploader.SCHEMA, MAX_ENTRIES), Collections.emptyList(), Content::uploaders)
                .build(v -> new Content(v.next(), v.next(), v.next()));
    }

    /**
     * Constructor
     * <br>Loads the list if it exists
     * @param path The file, null to not save anything
     */
    MuteList(Path path) {
        this.path = path;
        Tree tree = path == null ? null : Json.load(path);
        if (tree == null) return;

        Content content = Content.SCHEMA.load(tree);
        mode = content.mode;
        content.images.forEach(image -> images.put(image.hash, image));
        content.uploaders.forEach(uploader -> uploaders.put(uploader.id, uploader));
    }

    /**
     * Get the list of this player, it is loaded when it is needed for the first time
     */
    public static MuteList get() {
        if (instance == null) {
            instance = new MuteList(Config.file("muted"));
        }
        return instance;
    }

    /**
     * A helper function to save every change right away, this is only a tiny file
     */
    private void save() {
        if (path == null) return;

        try {
            Content content = new Content(mode, images(), uploaders());
            Json.save(path, DataFormat.mark(Content.SCHEMA.save(content)));
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not save the list of muted images {}", path, e);
        }
    }

    /**
     * Check whether an image must not be shown to this player
     * @param uploader The player who uploaded it, can be unknown
     */
    public boolean isMuted(Artwork artwork, UUID uploader) {
        if (artwork.isBlank()) return false;

        return switch (mode) {
            case ALL -> true;
            // If we do not know who uploaded it, it is better to show too little than too much
            case OTHERS -> !uploader.equals(PaintingClient.platform().playerId()) || images.containsKey(artwork.hash());
            case LISTED -> images.containsKey(artwork.hash()) || uploaders.containsKey(uploader);
        };
    }

    /**
     * Check whether a picture of the gallery is muted
     */
    public boolean isMuted(GalleryEntry entry) {
        return isMuted(entry.artwork(), entry.owner());
    }

    /**
     * Check whether the image of a painting is muted
     */
    public boolean isMuted(PaintingData data) {
        return isMuted(data.artwork(), data.uploader());
    }

    public Mode mode() {
        return mode;
    }

    /**
     * Choose what is muted in addition to the list, and save it
     */
    public void setMode(Mode value) {
        mode = value;
        save();
    }

    /**
     * Get all images on the list, the newest one is the last one
     */
    public List<Image> images() {
        return new ArrayList<>(images.values());
    }

    /**
     * Get all uploaders on the list, the newest one is the last one
     */
    public List<Uploader> uploaders() {
        return new ArrayList<>(uploaders.values());
    }

    /**
     * Check whether an image is on the list, it does not matter who uploaded it
     */
    public boolean hasImage(Artwork artwork) {
        return images.containsKey(artwork.hash());
    }

    /**
     * Check whether an uploader is on the list
     */
    public boolean hasUploader(UUID uploader) {
        return uploaders.containsKey(uploader);
    }

    /**
     * Add an image to the list, or remove it
     * @param name Helps the player to recognize it in the list
     */
    public void setImage(String hash, String name, boolean muted) {
        if (!muted) {
            images.remove(hash);
        } else if (images.size() < MAX_ENTRIES) {
            images.put(hash, new Image(hash, name));
        }
        save();
    }

    /**
     * Add a player to the list, or remove them
     */
    public void setUploader(UUID uploader, String name, boolean muted) {
        if (!muted) {
            uploaders.remove(uploader);
        } else if (uploaders.size() < MAX_ENTRIES) {
            uploaders.put(uploader, new Uploader(uploader, name));
        }
        save();
    }
}
