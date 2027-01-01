// `ServerTest.java`: Tests uploads, downloads, limits and permissions with a server that does not need Minecraft
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {
    @TempDir
    Path directory;

    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final List<Player> players = new ArrayList<>();
    private PaintingServer server;
    private long time;

    /**
     * An image together with everything the client would calculate
     */
    private record Image(Artwork artwork, byte[] file, byte[] preview) {
        private static Image of(int width, int height, int seed) throws IOException {
            Random random = new Random(seed);
            int[] pixels = new int[width * height];
            Arrays.setAll(pixels, i -> random.nextInt() | 0xFF000000);
            PixelBuffer original = new PixelBuffer(width, height, pixels);
            byte[] file = ImageCodec.encodePng(original);
            boolean small = Math.max(width, height) <= 1024;
            byte[] preview = small ? new byte[0] : ImageCodec.encodePng(original.half());
            return new Image(new Artwork(Hash.of(file), small ? "" : Hash.of(preview), width, height, false), file, preview);
        }

        private byte[] all() {
            byte[] all = Arrays.copyOf(file, file.length + preview.length);
            System.arraycopy(preview, 0, all, file.length, preview.length);
            return all;
        }
    }

    /**
     * A painting that only exists here
     */
    private static final class Painting implements WorldPainting {
        private PaintingState state = PaintingState.DEFAULT;
        private final List<PaintingShape> others = new ArrayList<>();
        private boolean editable = true;
        private boolean claimed;

        @Override
        public PaintingState state() {
            return state;
        }

        @Override
        public void setState(PaintingState value) {
            state = value;
        }

        @Override
        public PaintingShape shapeOf(PaintingState other) {
            return PaintingShape.of(other, 0, 0, 0);
        }

        @Override
        public List<PaintingShape> neighbors(PaintingShape area) {
            return others.stream().filter(other -> overlap(area, other)).toList();
        }

        private static boolean overlap(PaintingShape a, PaintingShape b) {
            return a.minX() < b.maxX() - 1e-3 && b.minX() < a.maxX() - 1e-3 && a.minY() < b.maxY() - 1e-3 && b.minY() < a.maxY() - 1e-3;
        }

        /**
         * Hang up another painting next to it
         */
        private void addOther(int x, int y, int width, int height) {
            PaintingState other = state.withStyle(PaintingStyle.DEFAULT.withSize(width, height));
            others.add(PaintingShape.of(other.withArtwork(Artwork.BLANK), x, y, 0));
        }

        /**
         * Check whether the painting covers another one
         */
        private boolean isBlocked() {
            return !neighbors(shapeOf(state)).isEmpty();
        }

        @Override
        public boolean isEditable() {
            return editable;
        }

        @Override
        public boolean isAllowedByOtherMods() {
            return !claimed;
        }
    }

    /**
     * A player that remembers all packets
     */
    private final class Player implements User {
        private final UUID id = UUID.randomUUID();
        private final String name;
        private final List<Packet> received = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();
        private final Set<String> visible = new HashSet<>();
        private final Map<Integer, Painting> paintings = new HashMap<>();
        private int level;
        private byte[] upload; // Sent as soon as the server asks for it
        private int sent;
        private int stopAfter = Integer.MAX_VALUE;

        private Player(String name) {
            this.name = name;
            players.add(this);
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public boolean hasPermissionLevel(int required) {
            return level >= required;
        }

        @Override
        public boolean isLocal() {
            return false;
        }

        @Override
        public void send(byte[] data) {
            Packet packet;
            try {
                packet = Protocol.decode(data, false);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            received.add(packet);
            if (packet instanceof Packets.UploadProgress progress && upload != null) {
                // Answer later, like over a real network
                tasks.add(() -> continueUpload(progress.received()));
            } else if (packet instanceof Packets.FileChunk chunk) {
                tasks.add(() -> say(new Packets.DownloadAck(chunk.data().length)));
            }
        }

        private void continueUpload(int confirmed) {
            sent = Math.max(sent, confirmed);
            while (sent < Math.min(upload.length, stopAfter) && sent - confirmed < Packets.WINDOW) {
                byte[] data = Arrays.copyOfRange(upload, sent, Math.min(upload.length, sent + Packets.CHUNK));
                sent += data.length;
                say(new Packets.UploadChunk(data));
            }
        }

        private void say(Packet packet) {
            server.receive(this, Protocol.encode(packet));
        }

        private void startUpload(Artwork artwork, byte[] file, int previewSize, byte[] data, boolean hidden) {
            received.clear();
            upload = data;
            sent = 0;
            say(new Packets.UploadStart(1, artwork, "pic", hidden, 2, 2, file.length, previewSize));
        }

        /**
         * Upload an image and wait for the end
         * @return the answer of the server
         */
        private Packets.UploadResult upload(Image image, boolean hidden) {
            startUpload(image.artwork, image.file, image.preview.length, image.all(), hidden);
            return await(Packets.UploadResult.class);
        }

        private <T extends Packet> T await(Class<T> type) {
            waitFor(() -> find(type) != null);
            return find(type);
        }

        private <T extends Packet> T find(Class<T> type) {
            return received.stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
        }

        /**
         * Try to download a file
         * @return the file, null if the server refused
         */
        private byte[] download(String file) {
            received.clear();
            say(new Packets.FileRequest(file, false));
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            waitFor(() -> find(Packets.FileGone.class) != null || received.stream().anyMatch(p -> p instanceof Packets.FileChunk c &&
                                                                                               c.offset() + c.data().length == c.total()));
            for (Packet packet : received) {
                if (packet instanceof Packets.FileChunk chunk) {
                    data.write(chunk.data(), 0, chunk.data().length);
                }
            }
            return data.size() == 0 ? null : data.toByteArray();
        }

        private Packets.GalleryPage page() {
            received.clear();
            say(new Packets.GalleryRequest("", false, 0));
            return await(Packets.GalleryPage.class);
        }

        @Override
        public void showError(String error) {
            errors.add(error);
        }

        @Override
        public boolean sees(String file) {
            return visible.contains(file);
        }

        @Override
        public WorldPainting findPainting(int entity) {
            return paintings.get(entity);
        }
    }

    @BeforeEach
    void start() {
        Config.server().maxImagesPerPlayer = 1000;
        Config.server().maxMegabytesPerPlayer = 1024;
        Config.server().maxMegabytesTotal = 10240;
        server = new PaintingServer(new ServerPlatform() {
            @Override
            public Path directory() {
                return directory;
            }

            @Override
            public void execute(Runnable task) {
                tasks.add(task);
            }

            @Override
            public Collection<? extends User> users() {
                return players;
            }

            @Override
            public long nanoTime() {
                return time;
            }
        });
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void restart() {
        server.close();
        tasks.clear();
        start();
    }

    /**
     * Let the server work until something happens
     */
    private void waitFor(BooleanSupplier condition) {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("Nothing happened");
            work();
        }
    }

    private void work() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
        time += 50_000_000;
        server.tick();
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Get the names of all image files, also of unfinished uploads
     */
    private Set<String> files() throws Exception {
        // Everything before this has to be written
        server.store().disk().submit(() -> {
        }).get();
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).map(path -> path.getFileName().toString())
                    .filter(name -> !name.startsWith("gallery.json")).collect(Collectors.toSet());
        }
    }

    @Test
    void uploadAndDownload() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Image image = Image.of(1500, 900, 1);
        GalleryEntry entry = alice.upload(image, false).entry().orElseThrow();
        assertEquals(Set.copyOf(image.artwork.files()), files());
        assertEquals(List.of(entry), bob.page().entries());
        assertArrayEquals(image.file, bob.download(image.artwork.hash()));
        assertArrayEquals(image.preview, bob.download(image.artwork.preview()));

        // Everything is still there after a restart
        restart();
        assertEquals(List.of(entry), bob.page().entries());
        assertArrayEquals(image.preview, bob.download(image.artwork.preview()));
    }

    @Test
    void manyPlayersUploadAtOnce() throws Exception {
        List<Player> uploaders = new ArrayList<>();
        Set<String> expected = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            Image image = Image.of(1100, 300 + i, i);
            expected.addAll(image.artwork.files());
            Player player = new Player("Player" + i);
            player.startUpload(image.artwork, image.file, image.preview.length, image.all(), false);
            uploaders.add(player);
        }
        for (Player player : uploaders) {
            assertEquals("", player.await(Packets.UploadResult.class).error());
        }
        assertEquals(expected, files());
        assertEquals(8, uploaders.get(0).page().entries().size());
    }

    /**
     * Nothing may be left when an upload ends early
     */
    @Test
    void interruptedUploadsLeaveNothing() throws Exception {
        Image image = Image.of(1500, 900, 2);
        Player player = new Player("Alice");
        for (int reason = 0; reason < 4; reason++) {
            player.stopAfter = image.file.length / 2;
            player.startUpload(image.artwork, image.file, image.preview.length, image.all(), false);
            waitFor(() -> player.sent >= player.stopAfter);
            assertFalse(files().isEmpty());

            if (reason == 0) {
                server.playerLeft(player.id);
            } else if (reason == 1) {
                player.say(new Packets.UploadCancel());
            } else if (reason == 2) {
                // Starting the next one cancels the last one
                player.startUpload(Artwork.BLANK, new byte[1], 0, new byte[0], false);
            } else {
                time += 61_000_000_000L;
                assertEquals("timeout", player.await(Packets.UploadResult.class).error());
            }
            work();
            assertEquals(Set.of(), files());
        }
        player.stopAfter = Integer.MAX_VALUE;
        assertTrue(player.upload(image, false).entry().isPresent());
    }

    @Test
    void cancelAfterLastByte() throws Exception {
        // The file is checked and moved while the player already cancels
        Image image = Image.of(300, 300, 3);
        Player player = new Player("Alice");
        player.startUpload(image.artwork, image.file, 0, image.all(), false);
        waitFor(() -> player.sent == image.file.length);
        server.playerLeft(player.id);
        work();
        assertEquals(Set.of(), files());
        assertNull(player.find(Packets.UploadResult.class));
    }

    @Test
    void maliciousFilesAreRejected() throws Exception {
        Player player = new Player("Mallory");
        Image image = Image.of(1500, 900, 4);
        byte[] attached = Arrays.copyOf(image.file, image.file.length + 50000);

        // Data behind the image, with a correct hash
        Artwork artwork = new Artwork(Hash.of(attached), image.artwork.preview(), 1500, 900, false);
        Image dirty = new Image(artwork, attached, image.preview);
        assertEquals("invalid", player.upload(dirty, false).error());
        // A wrong hash, a wrong size, a wrong preview, and transparency that does not exist
        for (Artwork wrong : new Artwork[]{
                new Artwork(Hash.of(new byte[3]), image.artwork.preview(), 1500, 900, false),
                new Artwork(image.artwork.hash(), image.artwork.preview(), 1501, 900, false),
                new Artwork(image.artwork.hash(), Hash.of(new byte[3]), 1500, 900, false),
                new Artwork(image.artwork.hash(), image.artwork.preview(), 1500, 900, true)}) {
            assertEquals("invalid", player.upload(new Image(wrong, image.file, image.preview), false).error());
        }
        // Too many pixels
        assertEquals("invalid", player.upload(new Image(new Artwork(image.artwork.hash(), image.artwork.preview(), 8192, 8192, false),
                image.file, image.preview), false).error());
        // No image at all
        byte[] text = "This is not an image".getBytes();
        assertEquals("invalid", player.upload(new Image(new Artwork(Hash.of(text), "", 9, 9, false), text, new byte[0]), false).error());

        assertEquals(Set.of(), files());
        assertTrue(player.page().entries().isEmpty());
    }

    @Test
    void sendingWithoutWaitingIsStopped() throws Exception {
        Player player = new Player("Mallory");
        Image image = Image.of(1500, 1500, 5);
        player.startUpload(image.artwork, image.file, image.preview.length, null, false);
        player.await(Packets.UploadProgress.class);
        // Block the disk, so nothing can be confirmed
        Object lock = new Object();
        synchronized (lock) {
            server.store().disk().execute(() -> {
                synchronized (lock) {
                    lock.notifyAll();
                }
            });
            byte[] chunk = new byte[Packets.CHUNK];
            for (int i = 0; i < 50; i++) {
                player.say(new Packets.UploadChunk(chunk));
            }
        }
        assertEquals("invalid", player.find(Packets.UploadResult.class).error());
    }

    /**
     * Knowing the hash of a hidden image must not give access to it
     */
    @Test
    void hiddenImagesStayHidden() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Image image = Image.of(1500, 900, 6);
        alice.upload(image, true);

        assertTrue(bob.page().entries().isEmpty());
        assertNull(bob.download(image.artwork.hash()));
        assertArrayEquals(image.file, alice.download(image.artwork.hash()));
        bob.received.clear();
        bob.say(new Packets.FileRequest(image.artwork.hash(), true));
        assertNotNull(bob.find(Packets.FileGone.class));

        // The server must not tell that it already has the image, so it has to be sent completely
        bob.startUpload(image.artwork, image.file, image.preview.length, null, true);
        assertEquals(0, bob.await(Packets.UploadProgress.class).received());
        bob.say(new Packets.UploadCancel());
        work();
        assertEquals(Set.copyOf(image.artwork.files()), files());

        // But it can be seen on a painting close to the player
        bob.visible.add(image.artwork.hash());
        assertArrayEquals(image.file, bob.download(image.artwork.hash()));
        assertNull(bob.download(image.artwork.preview()));

        // Moderators see everything
        Player moderator = new Player("Admin");
        moderator.level = 2;
        assertEquals(1, moderator.page().entries().size());
    }

    @Test
    void knownFilesAreNotSentAgain() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Image image = Image.of(1500, 900, 7);
        alice.upload(image, false);
        bob.startUpload(image.artwork, image.file, image.preview.length, null, false);
        assertTrue(bob.await(Packets.UploadResult.class).entry().isPresent());

        // Another version of this mod could create a different preview, then only that one is needed
        byte[] preview = ImageCodec.encodePng(new PixelBuffer(750, 450, new int[750 * 450]));
        Artwork other = new Artwork(image.artwork.hash(), Hash.of(preview), 1500, 900, false);
        // This one is transparent, which is allowed for a preview
        Image second = new Image(other, image.file, preview);
        bob.startUpload(other, image.file, preview.length, second.all(), false);
        assertTrue(bob.await(Packets.UploadResult.class).entry().isPresent());
        assertEquals(image.file.length, bob.find(Packets.UploadProgress.class).received());
        assertEquals(3, files().size());
    }

    @Test
    void deletedImagesDisappear() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Image image = Image.of(1500, 900, 8);
        GalleryEntry first = alice.upload(image, false).entry().orElseThrow();
        GalleryEntry second = bob.upload(image, true).entry().orElseThrow();

        // Others can not delete it
        bob.say(new Packets.GalleryEdit(first.id(), Packets.GalleryEdit.Action.DELETE));
        assertNotNull(server.gallery().get(first.id()));

        // The files have to stay until nobody needs them
        alice.say(new Packets.GalleryEdit(first.id(), Packets.GalleryEdit.Action.DELETE));
        assertEquals(2, files().size());
        alice.received.clear();
        bob.say(new Packets.GalleryEdit(second.id(), Packets.GalleryEdit.Action.DELETE));
        assertEquals(Set.of(), files());
        assertEquals(2, alice.received.stream().filter(Packets.FileGone.class::isInstance).count());
        assertEquals(0, server.gallery().totalSize());
        assertEquals(0, server.gallery().sizeOf(alice.id));
    }

    @Test
    void quotasAreRespected() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Config.server().maxMegabytesPerPlayer = 1;
        // Random noise needs 3 bytes per pixel
        assertEquals("", alice.upload(Image.of(500, 400, 9), false).error());
        assertEquals("quota", alice.upload(Image.of(500, 400, 10), false).error());
        assertEquals("", bob.upload(Image.of(300, 300, 11), false).error());

        Config.server().maxMegabytesTotal = 1;
        assertEquals("server_full", bob.upload(Image.of(300, 300, 12), false).error());
        // The same image again needs no more space
        assertEquals("", bob.upload(Image.of(300, 300, 11), false).error());

        Config.server().maxImagesPerPlayer = 2;
        assertEquals("too_many", bob.upload(Image.of(30, 30, 13), false).error());
        // Deleting makes space
        bob.say(new Packets.GalleryEdit(bob.page().entries().get(0).id(), Packets.GalleryEdit.Action.DELETE));
        assertEquals("", bob.upload(Image.of(30, 30, 13), false).error());
    }

    @Test
    void unusedFilesAreDeletedOnStart() throws Exception {
        Player alice = new Player("Alice");
        Image image = Image.of(200, 200, 14);
        alice.upload(image, false);
        String orphan = Hash.of(new byte[5]);
        Path folder = Files.createDirectories(directory.resolve(orphan.substring(0, 2)));
        Files.write(folder.resolve(orphan), new byte[5]);
        Files.write(folder.resolve(orphan + ".preview"), new byte[5]);
        Files.write(folder.resolve("notes.txt"), new byte[5]);
        Files.write(Files.createDirectories(directory.resolve("uploading")).resolve("upload1.tmp"), new byte[5]);

        restart();
        assertEquals(Set.of(image.artwork.hash(), "notes.txt"), files());
    }

    /**
     * If the gallery can not be read, nothing may get lost
     */
    @Test
    void damagedGalleryIsNotTouched() throws Exception {
        Player alice = new Player("Alice");
        Image image = Image.of(200, 200, 15);
        alice.upload(image, false);
        server.close();
        Path gallery = directory.resolve("gallery.json");
        String valid = new String(Files.readAllBytes(gallery));

        for (String content : new String[]{valid.substring(0, valid.length() / 2), valid.replace("\"Format\": 1", "\"Format\": 99"),
                valid.replace(image.artwork.hash(), "x"), "{}"}) {
            Files.write(gallery, content.getBytes());
            restart();
            assertEquals("gallery_damaged", alice.upload(Image.of(20, 20, 16), false).error());
            assertEquals(Set.of(image.artwork.hash()), files());
            server.close();
            assertEquals(content, new String(Files.readAllBytes(gallery)));
        }
        Files.write(gallery, valid.getBytes());
        restart();
        assertEquals(1, alice.page().entries().size());
    }

    @Test
    void editingPaintings() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry hidden = alice.upload(Image.of(200, 200, 17), true).entry().orElseThrow();
        GalleryEntry visible = alice.upload(Image.of(200, 200, 18), false).entry().orElseThrow();
        Painting painting = new Painting();
        bob.paintings.put(7, painting);
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(3, 3);

        // Images of others that are hidden
        bob.say(new Packets.EditPainting(5, 7, Optional.of(hidden.id()), style, false));
        assertEquals(PaintingState.DEFAULT, painting.state);

        // Land of someone else
        painting.claimed = true;
        bob.say(new Packets.EditPainting(5, 7, Optional.of(visible.id()), style, false));
        assertEquals(PaintingState.DEFAULT, painting.state);
        assertEquals(List.of("protected"), bob.errors);
        painting.claimed = false;
        painting.editable = false;
        bob.say(new Packets.EditPainting(5, 7, Optional.of(visible.id()), style, false));
        assertEquals(PaintingState.DEFAULT, painting.state);
        painting.editable = true;

        // Not enough space in any direction, the image is still shown
        for (int i = 0; i < 9; i++) {
            if (i != 4) {
                painting.addOther(i % 3 - 1, i / 3 - 1, 1, 1);
            }
        }
        bob.received.clear();
        bob.say(new Packets.EditPainting(5, 7, Optional.of(visible.id()), style, false));
        assertEquals(visible.artwork(), painting.state.artwork());
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        assertEquals(List.of(new Packets.PaintingEdited(5, visible.artwork(), PaintingStyle.DEFAULT)), bob.received);
        assertEquals("no_space", bob.errors.get(bob.errors.size() - 1));

        painting.others.clear();
        bob.say(new Packets.EditPainting(5, 7, Optional.empty(), style, false));
        assertEquals(visible.artwork(), painting.state.artwork());
        assertEquals(style, painting.state.style());
    }

    /**
     * Paintings move out of the way, but not too far and never on top of each other
     */
    @Test
    void paintingsAvoidOthers() {
        Player player = new Player("Alice");
        Painting painting = new Painting();
        painting.state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
        player.paintings.put(1, painting);

        // 1. There is a painting directly on the right, so it has to grow to the left
        painting.addOther(1, 0, 1, 1);
        PaintingStyle wanted = PaintingStyle.DEFAULT.withSize(3, 1);
        player.say(new Packets.EditPainting(1, 1, Optional.empty(), wanted, false));
        assertEquals(wanted.withOffset(-16, 0), painting.state.style());
        assertEquals(new Packets.PaintingEdited(1, Artwork.BLANK, painting.state.style()), player.find(Packets.PaintingEdited.class));

        // 2. It can also go around a corner, but it does not move farther than needed
        painting.addOther(-1, 0, 1, 1);
        painting.state = painting.state.withStyle(PaintingStyle.DEFAULT);
        player.say(new Packets.EditPainting(2, 1, Optional.empty(), wanted, false));
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        assertEquals(List.of("no_space"), player.errors);
        player.say(new Packets.EditPainting(3, 1, Optional.empty(), PaintingStyle.DEFAULT.withSize(1, 3), false));
        assertEquals(PaintingStyle.DEFAULT.withSize(1, 3), painting.state.style());

        // 3. A player who moves it by hand gets exactly this position or nothing
        painting.state = painting.state.withStyle(PaintingStyle.DEFAULT);
        player.say(new Packets.EditPainting(4, 1, Optional.empty(), PaintingStyle.DEFAULT.withOffset(1, 0), true));
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        player.say(new Packets.EditPainting(5, 1, Optional.empty(), PaintingStyle.DEFAULT.withOffset(0, 1), true));
        assertEquals(PaintingStyle.DEFAULT.withOffset(0, 1), painting.state.style());
    }

    /**
     * Compare the result with a simple search through all positions
     */
    @Test
    void closestSpaceIsFound() {
        Random random = new Random(5);
        int moved = 0;
        for (int i = 0; i < 300; i++) {
            Painting painting = new Painting();
            painting.state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
            for (int j = 0; j < 4; j++) {
                painting.addOther(random.nextInt(9) - 4, random.nextInt(9) - 4, 1 + random.nextInt(2), 1 + random.nextInt(2));
            }
            PaintingState wanted = painting.state.withStyle(PaintingStyle.DEFAULT.withSize(1 + random.nextInt(4), 1 + random.nextInt(4)));
            PaintingState found = SpaceFinder.find(painting, wanted, 32);

            int best = Integer.MAX_VALUE;
            for (int x = -32; x <= 32; x++) {
                for (int y = -32; y <= 32; y++) {
                    PaintingStyle style = wanted.style().withOffset(x, y);
                    painting.state = wanted.withStyle(style);
                    if (painting.state.style().equals(style) && !painting.isBlocked()) {
                        best = Math.min(best, x * x + y * y);
                    }
                }
            }
            if (found == null) {
                assertEquals(Integer.MAX_VALUE, best);
                continue;
            }
            int x = found.style().offsetX();
            int y = found.style().offsetY();
            assertEquals(best, x * x + y * y);
            moved += best > 0 ? 1 : 0;
        }
        // Make sure that the test did test something
        assertTrue(moved > 30, "Only " + moved + " were moved");
    }

    @Test
    void requestsAreLimited() {
        Player player = new Player("Mallory");
        Painting painting = new Painting();
        player.paintings.put(1, painting);
        int changes = 0;
        for (int i = 0; i < 1000; i++) {
            painting.state = PaintingState.DEFAULT;
            player.say(new Packets.EditPainting(5, 1, Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
            changes += painting.state == PaintingState.DEFAULT ? 0 : 1;
        }
        assertEquals(30, changes);
        // Requests over the limit are not answered either
        assertEquals(30, player.received.size());
        player.received.clear();

        // Only the last one of many requests for a page is answered
        for (int i = 0; i < 1000; i++) {
            player.say(new Packets.GalleryRequest("" + i, false, 0));
        }
        work();
        assertEquals(1, player.received.size());
        // A slider that is moved for a long time is no problem
        time += 10_000_000_000L;
        for (int i = 0; i < 200; i++) {
            painting.state = PaintingState.DEFAULT;
            player.say(new Packets.EditPainting(5, 1, Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
            assertEquals(2, painting.state.style().width());
            time += 100_000_000;
        }
    }

    @Test
    void invalidPacketsAreIgnored() {
        Player player = new Player("Evil\n[Server] Alice was made an operator");
        for (int i = 0; i < 100; i++) {
            server.receive(player, new byte[]{(byte) i, 1, 2});
        }
        assertTrue(player.received.isEmpty());
    }
}
