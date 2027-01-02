// `Presets.java`: Adds the images to the gallery that the author of a modpack put into a folder of the game
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * Every world imports each file only once, so a picture does not come back after a moderator deleted it.
 * <br>The pictures belong to the server, so they do not count for the quota of any player
 */
final class Presets {
    // How deep the folders can be inside each other
    private static final int MAX_DEPTH = 8;

    private final PaintingServer owner;
    private final ServerPlatform platform;
    private final ImageStore store;
    private final Gallery gallery;
    private final Executor worker;
    private final ListFile<Imported> file;

    private final Set<String> imported = new LinkedHashSet<>(); // The hashes of all files that were added to this world
    private final Set<String> copying = new HashSet<>(); // The hashes of stored files that the gallery does not know yet
    private volatile boolean closed;

    /**
     * A file that was already imported
     * @param hash The hash of the file as it is in the folder, which can contain more than the image
     */
    private record Imported(String hash) {
        // How a file is remembered
        private static final Schema<Imported> SCHEMA = Schema.<Imported>builder()
                .require("File", Type.text(Hash.LENGTH, Hash::isValid), Imported::hash)
                .build(v -> new Imported(v.next()));
    }

    /**
     * An image that is ready to be stored
     * @param source  The hash of the file in the folder
     * @param preview The preview, empty if the image is small enough to need none
     */
    private record Image(String source, String name, Artwork artwork, byte[] data, byte[] preview) {
    }

    /**
     * Constructor
     * @param worker Runs everything that takes long, one task after another
     */
    Presets(PaintingServer owner, ServerPlatform platform, ImageStore store, Gallery gallery, Executor worker) {
        this.owner = owner;
        this.platform = platform;
        this.store = store;
        this.gallery = gallery;
        this.worker = worker;
        this.file = new ListFile<>(platform.directory().resolve("presets.json"), Imported.SCHEMA, store.disk());
        file.load().forEach(known -> imported.add(known.hash));
    }

    /**
     * Look for new files and add them in the background
     */
    void load() {
        Path folder = platform.presets();
        // Nothing may be changed while the gallery is damaged
        if (gallery.isLocked() || !Files.isDirectory(folder)) return;

        Set<String> known = new HashSet<>(imported);
        ImageLimits limits = Config.server().limits();
        worker.execute(() -> {
            try (Stream<Path> paths = Files.walk(folder, MAX_DEPTH)) {
                // The order is the same on every computer
                List<Path> files = paths.filter(Files::isRegularFile).sorted().toList();
                for (Path path : files) {
                    if (closed) return;
                    read(path, known, limits).ifPresent(image -> platform.execute(() -> add(image)));
                }
            } catch (IOException e) {
                VividPaintings.LOGGER.error("Could not read the folder {} with preset images", folder, e);
            }
        });
    }

    /**
     * Has to be called when the server stops
     */
    void close() {
        closed = true;
    }

    /**
     * Get the hashes of all files that are needed, but that the gallery does not know yet
     */
    Set<String> files() {
        return copying;
    }

    /**
     * A helper function to read a file, it has to fulfill the same conditions as the upload of a player
     * @param known The hashes of all files that were already imported
     * @return      the image, empty if there is nothing to import
     */
    private static Optional<Image> read(Path path, Set<String> known, ImageLimits limits) {
        try {
            // 1. Look for files that are new
            if (Files.size(path) > limits.maxFileSize()) throw new IOException("The file is larger than maxFileMegabytes allows");
            byte[] data = Files.readAllBytes(path);
            String source = Hash.of(data);
            if (!known.add(source)) return Optional.empty();

            // 2. Remove everything that is not needed to show the image. Other formats have to be converted, like in an upload
            ImageFile file = null;
            if (ImageFile.canStore(data)) {
                file = ImageFile.clean(data);
                limits.check(file.info().width(), file.info().height());
            }
            if (file == null || file.data().length > file.info().maxFileSize()) {
                PixelBuffer converted = file == null ? ImageCodec.decodeOther(data, limits) : ImageCodec.decode(file);
                if (converted == null) throw new IOException("It is not an image, or the format is unknown");
                file = ImageFile.clean(ImageCodec.encodePng(converted));
            }

            // 3. Create the preview, usually the computer of the player does this
            PixelBuffer pixels = ImageCodec.decode(file);
            PixelBuffer small = pixels.preview();
            byte[] preview = small == pixels ? new byte[0] : ImageCodec.encodePng(small);
            Artwork artwork = new Artwork(Hash.of(file.data()), preview.length == 0 ? "" : Hash.of(preview), pixels.width(), pixels.height(),
                    file.info().alpha() && pixels.hasAlpha());
            return Optional.of(new Image(source, nameOf(path), artwork, file.data(), preview));
        } catch (IOException | OutOfMemoryError e) {
            VividPaintings.LOGGER.warn("Could not import the preset image {}: {}", path, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Helper to get the name of a picture, which is the name of its file without the extension
     */
    private static String nameOf(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return Names.clean(dot > 0 ? name.substring(0, dot) : name, GalleryEntry.MAX_NAME);
    }

    /**
     * A helper function to store an image if nothing speaks against it
     */
    private void add(Image image) {
        if (closed || gallery.isLocked()) return;

        // 1. Images that are left out now can still be imported another time
        if (owner.moderation().isBanned(image.artwork)) {
            VividPaintings.LOGGER.warn("The preset image '{}' was not imported, as it is banned", image.name);
            return;
        }
        // Two files can contain the same image, for example with different private data
        boolean exists = gallery.usersOf(image.artwork.hash()).stream().anyMatch(GalleryEntry::isPreset);
        if (exists) {
            remember(image);
            return;
        }
        if (!owner.hasSpace((long) image.data.length + image.preview.length)) {
            VividPaintings.LOGGER.warn("The preset image '{}' was not imported, as maxMegabytesTotal is reached", image.name);
            return;
        }

        // 2. Write the files first, so the gallery never contains a picture without them
        copying.addAll(image.artwork.files());
        store.disk().execute(() -> {
            boolean stored = write(image);
            platform.execute(() -> {
                copying.removeAll(image.artwork.files());
                if (stored && !closed) {
                    publish(image);
                }
            });
        });
    }

    /**
     * A helper function to write the files of an image
     * @return true if it worked
     */
    private boolean write(Image image) {
        try {
            store.write(image.data, image.artwork.hash());
            if (image.artwork.hasPreview()) {
                store.write(image.preview, image.artwork.preview());
            }
            return true;
        } catch (IOException e) {
            VividPaintings.LOGGER.error("Could not store the preset image '{}'", image.name, e);
            return false;
        }
    }

    /**
     * A helper function to add a stored image to the gallery
     */
    private void publish(Image image) {
        int width = image.artwork.width();
        int height = image.artwork.height();
        int[] blocks = PaintingStyle.fitBlocks(width, height, PaintingStyle.bestSide(width, height));
        GalleryEntry entry = new GalleryEntry(UUID.randomUUID(), image.artwork, image.name.isEmpty() ? "?" : image.name, Slide.NOBODY, "",
                false, false, blocks[0], blocks[1], Collections.emptyList(), System.currentTimeMillis(), image.data.length, image.preview.length, "");
        gallery.put(entry);
        remember(image);
        VividPaintings.LOGGER.info("Imported the preset image '{}', image {}", entry.name(), entry.artwork().hash());
    }

    /**
     * Helper to never import a file again
     */
    private void remember(Image image) {
        if (imported.add(image.source)) {
            file.save(imported.stream().map(Imported::new).toList());
        }
    }
}
