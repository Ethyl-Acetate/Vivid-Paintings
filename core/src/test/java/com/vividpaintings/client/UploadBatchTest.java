// `UploadBatchTest.java`: Tests the upload of many images, with a server that does not need Minecraft
package com.vividpaintings.client;

import com.vividpaintings.Config;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.UploadMenu;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.ImageFormat;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.server.Permission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadBatchTest {
    @TempDir
    Path directory;

    private TestClient client;
    private ImageLimits limits;

    /**
     * Connect a client with a server
     */
    @BeforeEach
    void start() {
        Config.server().maxImagesPerPlayer = 1000;
        client = new TestClient(directory, 427, 240);
        limits = Config.server().limits();
    }

    /**
     * Leave the server after each test
     */
    @AfterEach
    void stop() {
        client.close();
        Config.server().maxImagesPerPlayer = 1000;
    }

    /**
     * Create an image with smooth colors, like a photo
     * @param alpha The transparency of a part of it, 255 for none
     */
    private static PixelBuffer photo(int width, int height, int seed, int alpha) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            int noise = (i * 31 + seed * 17) % 23;
            pixels[i] = (i % width < width / 4 ? alpha : 255) << 24 | (i % width * 200 / width + noise) << 16 |
                        (i / width * 200 / height + noise) << 8 | seed * 7 % 200 + noise;
        }
        return new PixelBuffer(width, height, pixels);
    }

    /**
     * Helper to write a file
     */
    private ImageSource save(String name, byte[] data) throws IOException {
        Path file = directory.resolve(name);
        Files.write(file, data);
        return ImageSource.of(file.toString());
    }

    /**
     * Helper to create several different images
     */
    private List<ImageSource> photos(int count) throws IOException {
        List<ImageSource> sources = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            sources.add(save("photo " + i + ".jpg", ImageCodec.encodeJpeg(photo(160 + i, 90, i, 255), 90)));
        }
        return sources;
    }

    /**
     * Helper to get everything that arrived on the server
     */
    private List<GalleryEntry> gallery() {
        return client.server().gallery().search(client.playerId(), false, GallerySearch.DEFAULT, Collections.emptyList());
    }

    /**
     * Helper to start a batch
     */
    private UploadBatch upload(List<ImageSource> sources, Compression compression) {
        UploadBatch batch = new UploadBatch();
        batch.add(sources);
        batch.start(limits, compression, false, Collections.emptyList());
        client.waitFor(() -> !batch.isRunning());
        return batch;
    }

    /**
     * Helper to get the states of all images
     */
    private static List<UploadBatch.State> states(UploadBatch batch) {
        return batch.items().stream().map(UploadBatch.Item::state).collect(Collectors.toList());
    }

    /**
     * A single bad image must not stop all others
     */
    @Test
    void oneFailureDoesNotStopTheOthers() throws Exception {
        List<ImageSource> sources = new ArrayList<>(photos(30));
        sources.set(3, save("text.png", new byte[]{'t', 'e', 'x', 't', 't', 'e', 'x', 't', 't', 'e', 'x', 't'}));
        sources.set(10, ImageSource.of(directory.resolve("missing.png").toString()));
        UploadBatch batch = upload(sources, Compression.NONE);

        // 1. Everything else is there, in the same order
        assertEquals(28, batch.count(UploadBatch.State.DONE));
        assertEquals(28, gallery().size());
        assertEquals("photo 0", batch.items().get(0).result().name());
        assertEquals("vividpaintings.error.unknown_format", batch.items().get(3).error().value());
        assertEquals("vividpaintings.error.not_found", batch.items().get(10).error().value());
        assertEquals(UploadBatch.State.DONE, batch.items().get(29).state());
        assertEquals(1, batch.progress());

        // 2. Try again after repairing one of them
        save("missing.png", ImageCodec.encodePng(photo(50, 50, 99, 255)));
        batch.retry();
        client.waitFor(() -> !batch.isRunning());
        assertEquals(29, batch.count(UploadBatch.State.DONE));
        assertEquals(UploadBatch.State.FAILED, batch.items().get(3).state());
        assertEquals(29, gallery().size());
    }

    /**
     * Cancel in the middle, then continue with the rest
     */
    @Test
    void uploadCanBeCancelled() throws Exception {
        UploadBatch batch = new UploadBatch();
        batch.add(photos(20));
        batch.start(limits, Compression.NONE, true, Collections.emptyList());
        client.waitFor(() -> batch.count(UploadBatch.State.DONE) == 5);
        batch.cancel();
        client.waitFor(() -> !batch.isRunning());

        // 1. Nothing more arrives, and everything that was finished stays
        int done = batch.count(UploadBatch.State.DONE);
        for (int i = 0; i < 300; i++) {
            client.work();
        }
        assertEquals(done, batch.count(UploadBatch.State.DONE));
        assertEquals(20 - done, batch.count(UploadBatch.State.CANCELLED));
        assertEquals(done, gallery().size());
        assertTrue(gallery().get(0).hidden());

        // 2. Continue where it stopped
        batch.retry();
        client.waitFor(() -> !batch.isRunning());
        assertEquals(20, gallery().size());

        // 3. Leaving the world stops it as well
        UploadBatch second = new UploadBatch();
        second.add(photos(20));
        second.start(limits, Compression.NONE, false, Collections.emptyList());
        PaintingClient.disconnected();
        for (int i = 0; i < 100; i++) {
            client.work();
        }
        assertNull(UploadBatch.current());
        assertEquals(20, gallery().size());
    }

    /**
     * The server can finish an image while the player cancels it, then it must not be uploaded again
     */
    @Test
    void finishedImageIsNotUploadedAgain() throws Exception {
        // 1. The server already has the first image, but the client does not know it yet
        UploadBatch batch = new UploadBatch();
        batch.add(photos(3));
        client.delayResults(true);
        batch.start(limits, Compression.NONE, false, Collections.emptyList());
        client.waitFor(() -> gallery().size() == 1);
        batch.cancel();
        client.work();

        // 2. Until the answer arrives nothing can start again, then it counts
        assertTrue(batch.isRunning());
        batch.retry();
        client.work();
        client.delayResults(false);
        client.waitFor(() -> !batch.isRunning());
        client.work();
        assertEquals(List.of(UploadBatch.State.DONE, UploadBatch.State.CANCELLED, UploadBatch.State.CANCELLED), states(batch));
        assertNotNull(batch.items().get(0).result());

        // 3. Only the other two are missing
        batch.retry();
        client.waitFor(() -> !batch.isRunning());
        assertEquals(3, batch.count(UploadBatch.State.DONE));
        assertEquals(3, gallery().size());
    }

    /**
     * The same with a single image in the menu, which must not change the painting
     */
    @Test
    void singleImageCanBeCancelled() throws Exception {
        UploadMenu menu = new UploadMenu(new TestClient.Painting(Artwork.BLANK), limits);
        client.open(menu);
        menu.load(photos(1));
        client.waitFor(() -> menu.prepared() != null);

        // 1. In time, then it can be uploaded again
        client.host().find("upload").click();
        client.host().find("cancel").click();
        client.waitFor(() -> client.host().find("upload") != null);
        assertEquals(0, gallery().size());
        assertNull(menu.error());

        // 2. Too late
        client.delayResults(true);
        client.host().find("upload").click();
        client.waitFor(() -> gallery().size() == 1);
        client.host().find("cancel").click();
        client.work();
        assertFalse(client.host().find("cancel").enabled());
        client.delayResults(false);
        client.waitFor(() -> client.menu() != menu);
        assertInstanceOf(GalleryMenu.class, client.menu());
        assertEquals(1, gallery().size());
        assertNull(UploadBatch.current());
    }

    /**
     * After some errors it makes no sense to load all other images
     */
    @Test
    void finalErrorsStopEverything() throws Exception {
        Config.server().maxImagesPerPlayer = 2;
        UploadBatch batch = upload(photos(6), Compression.NONE);
        UploadBatch.State done = UploadBatch.State.DONE;
        UploadBatch.State failed = UploadBatch.State.FAILED;
        assertEquals(List.of(done, done, failed, failed, failed, failed), states(batch));
        assertEquals("vividpaintings.error.too_many", batch.items().get(5).error().value());

        client.forbid(Permission.UPLOAD);
        assertEquals(List.of(failed, failed), states(upload(photos(2), Compression.NONE)));
    }

    /**
     * Prepare an image and wait for the result
     * @return the image, null if it failed
     */
    private ImageLoader.Prepared prepare(ImageSource source, int scale, int quality) {
        List<ImageLoader.Prepared> results = new ArrayList<>();
        Uploader.prepare(source, new Compression(scale, quality), limits, results::add, reason -> results.add(null));
        client.waitFor(() -> !results.isEmpty());
        return results.get(0);
    }

    /**
     * The server has to get the compressed files
     */
    @Test
    void imagesAreCompressed() throws Exception {
        byte[] original = ImageCodec.encodeJpeg(photo(400, 300, 5, 255), 95);
        ImageSource photo = save("photo.jpg", original);

        // 1. It is turned off by default
        ImageLoader.Prepared same = prepare(photo, 100, 100);
        assertEquals(original.length, same.file().length);
        assertEquals(original.length, same.originalSize());

        // 2. A lower quality makes it smaller, but it keeps its size
        ImageLoader.Prepared smaller = prepare(photo, 100, 50);
        assertTrue(smaller.file().length < original.length / 2);
        assertEquals(400, smaller.artwork().width());
        // A higher quality than the one of the original would only make the file bigger
        assertEquals(same.artwork(), prepare(photo, 100, 99).artwork());

        // 3. A photo stays a JPEG, as a PNG would be much bigger
        ImageLoader.Prepared scaled = prepare(photo, 50, 100);
        assertEquals(new Artwork(scaled.artwork().hash(), "", 200, 150, false), scaled.artwork());
        assertEquals(ImageFormat.JPEG, ImageFile.check(scaled.file()).info().format());

        // 4. Transparent images only get smaller, all others can become a JPEG
        ImageSource transparent = save("alpha.png", ImageCodec.encodePng(photo(400, 300, 5, 100)));
        ImageLoader.Prepared alpha = prepare(transparent, 50, 10);
        assertTrue(alpha.artwork().alpha());
        assertEquals(200, alpha.artwork().width());
        assertEquals(ImageFormat.PNG, ImageFile.check(alpha.file()).info().format());
        ImageSource opaque = save("opaque.png", ImageCodec.encodePng(photo(400, 300, 5, 255)));
        assertEquals(ImageFormat.PNG, ImageFile.check(prepare(opaque, 50, 100).file()).info().format());
        assertEquals(ImageFormat.JPEG, ImageFile.check(prepare(opaque, 100, 80).file()).info().format());

        // 5. Images that are too large for the server work after making them smaller
        limits = new ImageLimits(200, 200 * 200, 1 << 20);
        assertNull(prepare(photo, 100, 50));
        assertNull(prepare(photo, 55, 100));
        assertNotNull(prepare(photo, 50, 100));
    }

    /**
     * The server must accept all compressed images
     */
    @Test
    void compressedImagesCanBeUploaded() throws Exception {
        List<ImageSource> sources = new ArrayList<>(photos(3));
        sources.add(save("alpha.png", ImageCodec.encodePng(photo(1500, 1100, 1, 0))));
        sources.add(save("big.png", ImageCodec.encodePng(photo(2600, 1400, 1, 255))));
        UploadBatch batch = upload(sources, new Compression(85, 70));
        assertEquals(5, batch.count(UploadBatch.State.DONE));
        assertEquals(2210, batch.items().get(4).result().artwork().width());
        assertTrue(batch.items().get(4).result().artwork().hasPreview());
    }

    /**
     * Go through the menu like a player
     */
    @Test
    void menuUploadsOneOrManyImages() throws Exception {
        TestClient.Painting painting = new TestClient.Painting(Artwork.BLANK);
        UploadMenu menu = new UploadMenu(painting, limits);
        client.open(menu);
        assertNull(client.host().find("upload"));

        // 1. A single image is shown first, the file gets smaller after moving the slider
        menu.dropFiles(Collections.singletonList(save("photo.jpg", ImageCodec.encodeJpeg(photo(400, 300, 5, 255), 95)).location()));
        client.waitFor(() -> menu.prepared() != null);
        int size = menu.prepared().file().length;
        client.host().find("quality.original").slide(10);
        assertFalse(client.host().find("upload").enabled());
        client.waitFor(() -> menu.prepared() != null);
        assertTrue(menu.prepared().file().length < size);
        client.host().find("upload").click();
        client.waitFor(() -> client.menu() != menu);
        assertEquals(1, gallery().size());
        assertNull(UploadBatch.current());

        // 2. Several images are uploaded while the menu is closed
        UploadMenu second = new UploadMenu(painting, limits);
        client.open(second);
        List<String> paths = photos(12).stream().map(ImageSource::location).collect(Collectors.toList());
        second.dropFiles(paths);
        second.dropFiles(Arrays.asList("missing 1.png", "missing 2.png"));
        assertEquals(14, second.batch().items().size());
        client.host().find("upload_all").click();
        client.waitFor(() -> second.batch().count(UploadBatch.State.DONE) > 2);
        client.host().find("continue_in_background").click();
        UploadBatch running = UploadBatch.current();
        client.waitFor(() -> !running.isRunning());
        assertEquals(13, gallery().size());

        // 3. What went wrong is still there afterward
        UploadMenu third = new UploadMenu(painting, limits);
        client.open(third);
        assertEquals(running, third.batch());
        assertTrue(client.host().draw().contains("vividpaintings.gui.upload_result"));
        client.host().find("done").click();
        assertNull(UploadBatch.current());

        // 4. An image that could not be uploaded can be changed
        client.forbid(Permission.UPLOAD);
        UploadMenu fourth = new UploadMenu(painting, limits);
        client.open(fourth);
        fourth.load(paths.get(0));
        client.waitFor(() -> fourth.prepared() != null);
        client.host().find("upload").click();
        client.waitFor(() -> fourth.error() != null);
        assertEquals("vividpaintings.error.no_permission", fourth.error().value());
        assertNotNull(client.host().find("upload"));
    }
}
