// `ServerTest.java`: Tests uploads, downloads, limits and permissions with a server that does not need Minecraft
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.CropWindow;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.ImageReport;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Side;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.SpaceFinder;
import com.vividpaintings.painting.Wand;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {
    @TempDir
    Path directory;

    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final List<Player> players = new ArrayList<>();
    private final List<FoundPainting> hanging = new ArrayList<>(); // What the commands can find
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
            return from(original, ImageCodec.encodePng(original));
        }

        /**
         * Use an existing file
         */
        private static Image from(PixelBuffer original, byte[] file) throws IOException {
            boolean small = Math.max(original.width(), original.height()) <= 1024;
            byte[] preview = small ? new byte[0] : ImageCodec.encodePng(original.half());
            return new Image(new Artwork(Hash.of(file), small ? "" : Hash.of(preview), original.width(), original.height(), false), file, preview);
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
        private GridPos block = new GridPos(0, 0, 0);
        private Predicate<GridPos> walls = wall -> true;
        private Predicate<GridPos> land = place -> true; // Where the player may build
        private double reach = Double.MAX_VALUE; // From the starting point
        private final List<PaintingShape> others = new ArrayList<>();
        private final SlideSwitch slides = new SlideSwitch();
        private long worldTime;
        private boolean editable = true;
        private boolean claimed;

        @Override
        public PaintingState state() {
            return state;
        }

        @Override
        public GridPos block() {
            return block;
        }

        @Override
        public void place(GridPos newBlock, PaintingState value) {
            block = newBlock;
            state = value;
        }

        @Override
        public boolean isWall(GridPos wall) {
            return walls.test(wall);
        }

        @Override
        public List<PaintingShape> neighbors(PaintingShape area) {
            return others.stream().filter(other -> overlap(area, other)).toList();
        }

        /**
         * Some time passes between two commands, as they can not be used faster than the slideshow allows
         */
        @Override
        public String showPage(int index) {
            worldTime += 20;
            return slides.showPage(state.data(), index, worldTime, 5);
        }

        private static boolean overlap(PaintingShape a, PaintingShape b) {
            return a.minX() < b.maxX() - 1e-3 && b.minX() < a.maxX() - 1e-3 && a.minY() < b.maxY() - 1e-3 && b.minY() < a.maxY() - 1e-3 &&
                   a.minZ() < b.maxZ() - 1e-3 && b.minZ() < a.maxZ() - 1e-3;
        }

        /**
         * Hang up another painting next to it
         */
        private void addOther(int x, int y, int width, int height) {
            PaintingState other = state.withStyle(PaintingStyle.DEFAULT.withSize(width, height));
            others.add(PaintingShape.of(other.withArtwork(Artwork.BLANK), x, y, 0));
        }

        /**
         * Go back to the starting point
         */
        private void reset() {
            place(new GridPos(0, 0, 0), state.withStyle(PaintingStyle.DEFAULT));
        }

        @Override
        public boolean isEditable() {
            return editable;
        }

        @Override
        public boolean isAllowedByOtherMods() {
            return !claimed;
        }

        @Override
        public boolean isReachable(PaintingShape shape) {
            return shape.isInReach(0.5, 0.5, 0.5, reach);
        }

        @Override
        public boolean isAllowedAt(GridPos place, PaintingState value) {
            return land.test(place);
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
        private final List<String> messages = new ArrayList<>();
        private final Set<String> visible = new HashSet<>();
        private final Map<Integer, Painting> paintings = new HashMap<>();
        private final Map<Permission, Boolean> decided = new EnumMap<>(Permission.class); // By a mod for permissions
        private final Map<QuotaLimit, Integer> limits = new EnumMap<>(QuotaLimit.class); // Set by such a mod
        private Wand.Mode wandMode;
        private int level;
        private byte[] upload; // Sent as soon as the server asks for it
        private List<String> tags = List.of(); // For all following uploads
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
        public boolean hasPermission(Permission permission) {
            return decided.getOrDefault(permission, level >= permission.level());
        }

        @Override
        public OptionalInt findLimit(QuotaLimit limit) {
            return limits.containsKey(limit) ? OptionalInt.of(limits.get(limit)) : OptionalInt.empty();
        }

        @Override
        public void setWandMode(Wand.Mode mode) {
            wandMode = mode;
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

        /**
         * Let the player find a painting that they hung up
         */
        private void own(int entity, Painting painting) {
            painting.state = painting.state.withData(painting.state.data().withOwner(id, name));
            paintings.put(entity, painting);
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
            say(new Packets.UploadStart(1, artwork, "pic", hidden, 2, 2, tags, file.length, previewSize));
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
            say(new Packets.GalleryRequest(GallerySearch.DEFAULT, 0));
            return await(Packets.GalleryPage.class);
        }

        /**
         * Search in the gallery
         * @return the names of the pictures on the first page
         */
        private List<String> search(GallerySearch search) {
            received.clear();
            say(new Packets.GalleryRequest(search, 0));
            return await(Packets.GalleryPage.class).entries().stream().map(GalleryEntry::name).toList();
        }

        /**
         * Put a picture on a painting
         */
        private void use(int entity, GalleryEntry entry) {
            say(new Packets.EditPainting(1, entity, paintings.get(entity).block, Optional.of(entry.id()), PaintingStyle.DEFAULT, false));
        }

        @Override
        public void showError(String error, Object... arguments) {
            errors.add(error);
        }

        @Override
        public void showMessage(String message, Object... arguments) {
            messages.add(message);
        }

        /**
         * Open a page of the review menu
         * @return the page, null if the server did not answer
         */
        private Packets.ReviewPage review(Packets.ReviewPage.Tab tab) {
            received.clear();
            say(new Packets.ReviewRequest(tab, 0));
            return find(Packets.ReviewPage.class);
        }

        /**
         * Report a picture of the gallery
         * @return the answer of the server
         */
        private String report(GalleryEntry entry, String reason) {
            received.clear();
            time += 10_000_000_000L;
            say(new Packets.Report(Optional.of(entry.id()), 0, "", reason));
            return find(Packets.ReportResult.class).error();
        }

        private void edit(GalleryEntry entry, Packets.GalleryEdit.Action action) {
            say(new Packets.GalleryEdit(entry.id(), action));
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
            public Path presets() {
                return directory.resolve("game/presets");
            }

            @Override
            public Collection<FoundPainting> paintings() {
                return hanging;
            }

            @Override
            public List<String> blocks() {
                return List.of("minecraft:stone", "minecraft:gold_block");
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
        // The settings are the same for all tests
        Map<ConfigOption, Object> defaults = new HashMap<>();
        ConfigOption.SERVER.forEach(option -> defaults.put(option, option.fallback()));
        Config.change(defaults);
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
                    .filter(name -> !name.contains(".json")).collect(Collectors.toSet());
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
                // Only the first one has something to cancel
                player.say(new Packets.UploadCancel());
                assertEquals("cancelled", player.await(Packets.UploadResult.class).error());
                player.received.clear();
                player.say(new Packets.UploadCancel());
                assertNull(player.find(Packets.UploadResult.class));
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
        bob.own(7, painting);
        PaintingState start = painting.state;
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(3, 3);

        // Images of others that are hidden
        bob.say(new Packets.EditPainting(5, 7, painting.block, Optional.of(hidden.id()), style, false));
        assertEquals(start, painting.state);

        // Land of someone else
        painting.claimed = true;
        bob.say(new Packets.EditPainting(5, 7, painting.block, Optional.of(visible.id()), style, false));
        assertEquals(start, painting.state);
        assertEquals(List.of("protected"), bob.errors);
        painting.claimed = false;
        painting.editable = false;
        bob.say(new Packets.EditPainting(5, 7, painting.block, Optional.of(visible.id()), style, false));
        assertEquals(start, painting.state);
        painting.editable = true;

        // Not enough space in any direction, the image is still shown
        for (int i = 0; i < 9; i++) {
            if (i != 4) {
                painting.addOther(i % 3 - 1, i / 3 - 1, 1, 1);
            }
        }
        bob.received.clear();
        bob.say(new Packets.EditPainting(5, 7, painting.block, Optional.of(visible.id()), style, false));
        assertEquals(visible.artwork(), painting.state.artwork());
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        assertEquals(List.of(new Packets.PaintingEdited(5, painting.block, painting.state.data())), bob.received);
        assertEquals("no_space", bob.errors.get(bob.errors.size() - 1));

        painting.others.clear();
        bob.say(new Packets.EditPainting(5, 7, painting.block, Optional.empty(), style, false));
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
        player.own(1, painting);

        // 1. There is a painting directly on the right, so it has to grow to the left. Then its center is at another block
        painting.addOther(1, 0, 1, 1);
        PaintingStyle wanted = PaintingStyle.DEFAULT.withSize(3, 1);
        player.say(new Packets.EditPainting(1, 1, painting.block, Optional.empty(), wanted, false));
        assertEquals(wanted, painting.state.style());
        assertEquals(new GridPos(-1, 0, 0), painting.block);
        assertEquals(new Packets.PaintingEdited(1, painting.block, painting.state.data()), player.find(Packets.PaintingEdited.class));

        // 2. There is no space between two paintings, but above them
        painting.addOther(-1, 0, 1, 1);
        painting.reset();
        player.say(new Packets.EditPainting(2, 1, painting.block, Optional.empty(), wanted, false));
        assertEquals(wanted, painting.state.style());
        assertEquals(1, Math.abs(painting.block.y()));

        // 3. Unless there is no wall
        painting.reset();
        painting.walls = block -> block.y() == 0;
        player.say(new Packets.EditPainting(3, 1, painting.block, Optional.empty(), wanted, false));
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        assertEquals(List.of("no_space"), player.errors);

        // 4. A player who moves it by hand gets exactly this position or nothing
        player.say(new Packets.EditPainting(4, 1, painting.block, Optional.empty(), PaintingStyle.DEFAULT.withOffset(1, 0), true));
        assertEquals(PaintingStyle.DEFAULT, painting.state.style());
        player.say(new Packets.EditPainting(5, 1, painting.block, Optional.empty(), PaintingStyle.DEFAULT.withOffset(0, 1), true));
        assertEquals(PaintingStyle.DEFAULT.withOffset(0, 1), painting.state.style());
    }

    /**
     * A painting can be moved along the whole wall, it always hangs on the solid block that is closest to its center
     */
    @Test
    void movedPaintingsHangOnOtherBlocks() {
        Player player = new Player("Alice");
        Painting painting = new Painting();
        painting.state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
        player.own(1, painting);
        // There is a window in the wall, and it ends after some blocks
        painting.walls = block -> block.z() == -1 && block.x() <= 10 && block.x() != 5 && block.x() != 6;

        // 1. Move it step by step. The client still uses the first block for its offsets, as if all answers were late
        GridPos start = painting.block;
        for (int i = 1; i <= 10 * 16 + 15; i++) {
            PaintingShape before = PaintingShape.of(painting.state, painting.block);
            time += 1_000_000_000L;
            player.say(new Packets.EditPainting(i, 1, start, Optional.empty(), PaintingStyle.DEFAULT.withOffset(i, 0), true));

            PaintingShape after = PaintingShape.of(painting.state, painting.block);
            double x = i / 16.0;
            // Completely in front of the window, so it stays where it was. Then it can only jump over it
            boolean window = x > 5 - 1 / 16.0 && x < 6 + 1 / 16.0;
            assertTrue(after.isSame(window ? before : before.moved(Side.EAST, x + 0.5 - before.center().x)), "Wrong place after " + i + " steps");
            if (window) continue;

            int expected = Math.min(10, (int) Math.ceil(x - 0.5));
            if (expected == 5 || expected == 6) {
                expected = x < 5.5 ? 4 : 7;
            }
            assertEquals(new GridPos(expected, 0, 0), painting.block, "Wrong block after " + i + " steps");
        }
        assertEquals(Set.of("no_wall"), new HashSet<>(player.errors));

        // 2. This is the end of the wall
        player.errors.clear();
        player.say(new Packets.EditPainting(1, 1, painting.block, Optional.empty(), painting.state.style().withOffset(16, 0), true));
        assertEquals(List.of("no_wall"), player.errors);
        assertEquals(15, painting.state.style().offsetX());

        // 3. Changing anything else does not choose a block again, even if the current one is already gone
        painting.walls = block -> false;
        PaintingStyle smooth = painting.state.style().withFilter(PaintingStyle.Filter.SMOOTH);
        player.say(new Packets.EditPainting(1, 1, painting.block, Optional.empty(), smooth, false));
        assertEquals(smooth, painting.state.style());
        assertEquals(new GridPos(10, 0, 0), painting.block);
    }

    /**
     * Nobody can move a painting to a place where they could not hang it up
     */
    @Test
    void paintingsStayAwayFromForeignLand() {
        Player player = new Player("Mallory");
        Painting painting = new Painting();
        painting.state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
        player.own(1, painting);
        painting.land = block -> block.x() < 2;
        painting.reach = 5;

        // 1. One step at a time, the center must not leave the land
        for (int i = 1; i <= 40; i++) {
            time += 1_000_000_000L;
            player.say(new Packets.EditPainting(i, 1, new GridPos(0, 0, 0), Optional.empty(), PaintingStyle.DEFAULT.withOffset(i, 0), true));
        }
        assertEquals(new GridPos(1, 0, 0), painting.block);
        assertEquals(PaintingStyle.DEFAULT.withOffset(8, 0), painting.state.style());
        assertEquals(Set.of("protected"), new HashSet<>(player.errors));

        // 2. Over the foreign land, or to any position with a forged packet
        PaintingState before = painting.state;
        player.errors.clear();
        painting.land = block -> block.x() != 3;
        for (GridPos block : new GridPos[]{new GridPos(7, 0, 0), new GridPos(30_000_000, 0, 0), new GridPos(Integer.MIN_VALUE, Integer.MAX_VALUE, 0)}) {
            time += 1_000_000_000L;
            player.say(new Packets.EditPainting(1, 1, block, Optional.empty(), PaintingStyle.DEFAULT, true));
        }
        assertEquals(List.of("too_far", "too_far", "too_far"), player.errors);
        assertEquals(before, painting.state);
        assertEquals(new GridPos(1, 0, 0), painting.block);
    }

    /**
     * Compare the result with a simple search through all positions, in front of walls with many holes
     */
    @Test
    void closestPlaceIsFound() {
        Random random = new Random(5);
        int moved = 0;
        int failed = 0;
        for (int i = 0; i < 400; i++) {
            // 1. Create a random situation, also on the floor and with images that do not fill whole blocks
            Side facing = random.nextBoolean() ? Side.SOUTH : Side.UP;
            Painting painting = new Painting();
            painting.block = new GridPos(3, -60, -7);
            Artwork artwork = new Artwork(Hash.of(new byte[1]), "", 1 + random.nextInt(300), 1 + random.nextInt(300), false);
            painting.state = PaintingState.DEFAULT.withDirection(facing, Side.EAST).withArtwork(artwork);
            Side right = painting.state.right();
            Side top = painting.state.top();
            for (int j = 0; j < 3; j++) {
                GridPos block = painting.block.move(right, random.nextInt(9) - 4).move(top, random.nextInt(9) - 4);
                painting.others.add(PaintingShape.of(painting.state.withStyle(PaintingStyle.DEFAULT.withSize(1 + random.nextInt(2), 1 + random.nextInt(2))), block));
            }
            Set<GridPos> walls = new HashSet<>();
            for (int j = 0; j < 12; j++) {
                walls.add(painting.block.move(facing, -1).move(right, random.nextInt(9) - 4).move(top, random.nextInt(9) - 4));
            }
            painting.walls = walls::contains;
            PaintingState wanted = painting.state.withStyle(PaintingStyle.DEFAULT.withSize(1 + random.nextInt(4), 1 + random.nextInt(4)).withFrame(""));
            int offsetX = random.nextInt(33) - 16;
            int offsetY = random.nextInt(33) - 16;
            int max = 24;

            // 2. Try everything
            PaintingShape shape = PaintingShape.of(wanted, painting.block).moved(right, offsetX / 16.0).moved(top, offsetY / 16.0);
            int best = Integer.MAX_VALUE;
            for (int x = -max; x <= max; x++) {
                for (int y = -max; y <= max; y++) {
                    PaintingShape place = shape.moved(right, x / 16.0).moved(top, y / 16.0);
                    if (painting.neighbors(place).isEmpty() && walls.stream().anyMatch(wall -> covers(place, wall, right, top))) {
                        best = Math.min(best, x * x + y * y);
                    }
                }
            }

            // 3. Compare it
            SpaceFinder.Place found = SpaceFinder.find(painting, wanted, offsetX, offsetY, max, true).place();
            if (found == null) {
                assertEquals(Integer.MAX_VALUE, best);
                failed++;
                continue;
            }
            PaintingShape place = PaintingShape.of(found.state(), found.block());
            double distance = place.center().distance(shape.center()) * 16;
            assertEquals(best, distance * distance, 1e-3);
            assertTrue(painting.neighbors(place).isEmpty());
            moved += best > 0 ? 1 : 0;

            // 4. It has to hang on the closest block
            GridPos chosen = found.block().move(facing, -1);
            assertTrue(walls.contains(chosen) && covers(place, chosen, right, top));
            for (GridPos wall : walls) {
                if (covers(place, wall, right, top)) {
                    assertTrue(distance(place, chosen, right, top) <= distance(place, wall, right, top) + 1e-3);
                }
            }
        }
        // Make sure that the test did test something
        assertTrue(moved > 100 && failed > 5, moved + " were moved and " + failed + " failed");
    }

    /**
     * Helper to check whether a painting covers enough of a block to hang on it
     */
    private static boolean covers(PaintingShape shape, GridPos block, Side right, Side top) {
        for (Side side : new Side[]{right, top}) {
            double size = 2 * Math.abs(shape.half().dot(side.vector()));
            double distance = Math.abs(centerOf(block).sub(shape.center()).dot(side.vector()));
            double overlap = Math.min(size, Math.min(1, (size + 1) / 2 - distance));
            if (overlap < Math.min(1 / 16.0, size / 2) - 1e-6) return false;
        }
        return true;
    }

    private static double distance(PaintingShape shape, GridPos block, Side right, Side top) {
        Vector3d distance = centerOf(block).sub(shape.center());
        return Math.hypot(distance.dot(right.vector()), distance.dot(top.vector()));
    }

    private static Vector3d centerOf(GridPos block) {
        return new Vector3d(block.x() + 0.5, block.y() + 0.5, block.z() + 0.5);
    }

    /**
     * Only the owner and moderators can change a painting, other mods can decide about each permission
     */
    @Test
    void onlyOwnersAndModeratorsEditPaintings() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player admin = new Player("Admin");
        admin.level = 2;
        Painting painting = new Painting();
        alice.own(1, painting);
        bob.paintings.put(1, painting);
        admin.paintings.put(1, painting);

        // 1. Everyone without a mod for permissions
        assertTrue(canEdit(alice, painting));
        assertFalse(canEdit(bob, painting));
        assertEquals("not_owner", bob.errors.get(0));
        assertTrue(canEdit(admin, painting));
        // Changing it does not change the owner
        assertEquals(alice.id, painting.state.data().owner());

        // 2. With such a mod
        alice.decided.put(Permission.EDIT_OWN, false);
        bob.decided.put(Permission.EDIT_OTHERS, true);
        admin.decided.put(Permission.EDIT_OTHERS, false);
        assertFalse(canEdit(alice, painting));
        assertEquals("edit_forbidden", alice.errors.get(0));
        assertTrue(canEdit(bob, painting));
        assertFalse(canEdit(admin, painting));

        // 3. A painting without an owner belongs to nobody, not to everybody
        bob.decided.clear();
        painting.state = painting.state.withData(painting.state.data().withOwner(PaintingData.NOBODY, ""));
        bob.errors.clear();
        assertFalse(canEdit(bob, painting));
        assertEquals(Set.of("no_owner"), new HashSet<>(bob.errors));
    }

    /**
     * Helper to try all ways to change a painting, they must have the same result
     */
    private boolean canEdit(Player player, Painting painting) {
        time += 10_000_000_000L;
        // 1. The menu
        player.received.clear();
        server.openMenu(player, 1);
        boolean menu = player.find(Packets.OpenMenu.class) != null;

        // 2. A packet, also if it was sent without opening the menu
        PaintingStyle before = painting.state.style();
        PaintingStyle.Filter filter = before.filter() == PaintingStyle.Filter.SHARP ? PaintingStyle.Filter.SMOOTH : PaintingStyle.Filter.SHARP;
        player.say(new Packets.EditPainting(1, 1, painting.block, Optional.empty(), before.withFilter(filter), false));
        boolean packet = !painting.state.style().equals(before);
        // The client always has to know what the painting looks like
        assertEquals(painting.state.style(), player.find(Packets.PaintingEdited.class).data().style());

        // 3. The wand
        before = painting.state.style();
        String block = before.frame().equals("minecraft:stone") ? "minecraft:dirt" : "minecraft:stone";
        server.useWand(player, 1, wand(Wand.Mode.FRAME).withBlock(block));
        boolean wand = !painting.state.style().equals(before);
        assertEquals(menu, packet);
        assertEquals(menu, wand);
        return menu;
    }

    /**
     * Helper to create a wand in a certain mode
     */
    private static Wand wand(Wand.Mode mode) {
        return Wand.DEFAULT.withMode(mode);
    }

    @Test
    void galleryPermissionsAreIndependent() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry visible = alice.upload(Image.of(30, 30, 20), false).entry().orElseThrow();
        GalleryEntry hidden = alice.upload(Image.of(30, 30, 21), true).entry().orElseThrow();

        // 1. Only hiding
        bob.decided.put(Permission.MODERATE, true);
        bob.say(new Packets.GalleryEdit(visible.id(), Packets.GalleryEdit.Action.DELETE));
        assertNotNull(server.gallery().get(visible.id()));
        bob.say(new Packets.GalleryEdit(visible.id(), Packets.GalleryEdit.Action.HIDE));
        assertTrue(server.gallery().get(visible.id()).hidden());
        bob.say(new Packets.GalleryEdit(visible.id(), Packets.GalleryEdit.Action.SHOW));
        assertTrue(bob.page().moderator());
        assertFalse(bob.page().canDelete());

        // 2. Only deleting, but nothing that they can not even see
        bob.decided.put(Permission.MODERATE, false);
        bob.decided.put(Permission.DELETE_OTHERS, true);
        bob.say(new Packets.GalleryEdit(visible.id(), Packets.GalleryEdit.Action.HIDE));
        assertFalse(server.gallery().get(visible.id()).hidden());
        bob.say(new Packets.GalleryEdit(hidden.id(), Packets.GalleryEdit.Action.DELETE));
        assertNotNull(server.gallery().get(hidden.id()));
        assertTrue(bob.page().canDelete());
        bob.say(new Packets.GalleryEdit(visible.id(), Packets.GalleryEdit.Action.DELETE));
        assertNull(server.gallery().get(visible.id()));

        // 3. Everyone can delete their own images, but uploading can be forbidden
        alice.decided.put(Permission.DELETE_OTHERS, false);
        alice.decided.put(Permission.UPLOAD, false);
        alice.say(new Packets.GalleryEdit(hidden.id(), Packets.GalleryEdit.Action.DELETE));
        assertNull(server.gallery().get(hidden.id()));
        assertEquals("no_permission", alice.upload(Image.of(30, 30, 22), false).error());
    }

    /**
     * Add a picture without uploading anything
     * @param created When it was uploaded
     */
    private GalleryEntry addPicture(String name, Player owner, int created, boolean hidden, String... tags) {
        Artwork artwork = new Artwork(Hash.of((name + created).getBytes(StandardCharsets.UTF_8)), "", 30, 20, false);
        GalleryEntry entry = new GalleryEntry(UUID.randomUUID(), artwork, name, owner.id, owner.name, hidden, false, 3, 2, List.of(tags), created, 10, 0, "");
        server.gallery().put(entry);
        return entry;
    }

    /**
     * Only the uploader and moderators can change the information
     */
    @Test
    void picturesCanBeEdited() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry entry = addPicture("old", alice, 1, false);

        // 1. Only by the uploader and moderators
        bob.say(new Packets.GalleryUpdate(entry.id(), "stolen", 1, 1, List.of()));
        assertEquals(entry, server.gallery().get(entry.id()));
        alice.say(new Packets.GalleryUpdate(entry.id(), "new\nname", 6, 4, List.of("Landscape", "landscape", "#Sea")));
        GalleryEntry changed = entry.withInfo("newname", 6, 4, List.of("landscape", "sea"));
        assertEquals(changed, server.gallery().get(entry.id()));
        bob.level = 2;
        bob.say(new Packets.GalleryUpdate(entry.id(), "moderated", 6, 4, changed.tags()));
        assertEquals("moderated", server.gallery().get(entry.id()).name());
        assertEquals(alice.id, server.gallery().get(entry.id()).owner());

        // 2. A picture always has a name
        alice.say(new Packets.GalleryUpdate(entry.id(), " ", 6, 4, changed.tags()));
        assertEquals("moderated", server.gallery().get(entry.id()).name());

        // 3. Everything is saved, and deleted pictures do not come back
        restart();
        assertEquals(entry.withInfo("moderated", 6, 4, changed.tags()), server.gallery().get(entry.id()));
        alice.say(new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.DELETE));
        alice.say(new Packets.GalleryUpdate(entry.id(), "ghost", 6, 4, List.of()));
        assertNull(server.gallery().get(entry.id()));
        assertTrue(alice.errors.isEmpty());
    }

    /**
     * Search with all orders, tabs and tags, hidden pictures stay hidden
     */
    @Test
    void galleryIsSortedAndFiltered() {
        Player alice = new Player("alice");
        Player bob = new Player("Bob");
        addPicture("banana", alice, 1, false, "fruit", "yellow");
        addPicture("Apple", bob, 2, false, "fruit");
        addPicture("cherry", alice, 3, false, "fruit", "red");
        addPicture("sun", bob, 4, false, "yellow");
        addPicture("secret", bob, 5, true, "fruit", "hidden tag");

        // 1. The order
        GallerySearch search = GallerySearch.DEFAULT;
        assertEquals(List.of("sun", "cherry", "Apple", "banana"), alice.search(search));
        assertEquals(List.of("Apple", "banana", "cherry", "sun"), alice.search(search.withSort(GallerySearch.Sort.NAME)));
        // Pictures of the same player stay sorted by their age
        assertEquals(List.of("cherry", "banana", "sun", "Apple"), alice.search(search.withSort(GallerySearch.Sort.UPLOADER)));

        // 2. The filters
        assertEquals(List.of("cherry", "banana"), alice.search(search.withTab(GallerySearch.Tab.MINE)));
        assertEquals(List.of("cherry", "Apple", "banana"), alice.search(search.withTag("fruit")));
        assertEquals(List.of("sun", "banana"), alice.search(search.withQuery(" YELL")));
        assertEquals(List.of("Apple"), alice.search(search.withTag("fruit").withQuery("bob")));
        assertEquals(List.of(), alice.search(search.withTag("hidden tag")));

        // 3. Nobody learns anything about hidden pictures from the tags
        assertEquals(List.of("fruit", "yellow", "red"), alice.page().tags());
        assertEquals(List.of("fruit", "yellow", "hidden tag", "red"), bob.page().tags());
    }

    /**
     * The lists of a player have the right order and survive a restart
     */
    @Test
    void favoritesAndRecentPicturesAreRemembered() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry first = addPicture("first", alice, 1, false);
        GalleryEntry second = addPicture("second", bob, 2, false);
        GalleryEntry secret = addPicture("secret", bob, 3, true);
        GallerySearch favorites = GallerySearch.DEFAULT.withTab(GallerySearch.Tab.FAVORITES);
        GallerySearch recent = GallerySearch.DEFAULT.withTab(GallerySearch.Tab.RECENT);

        // 1. The last one goes first, also if it is an old picture
        for (GalleryEntry entry : List.of(second, first, first, secret)) {
            alice.say(new Packets.Favorite(entry.id(), true));
        }
        assertEquals(List.of("first", "second"), alice.search(favorites));
        assertEquals(List.of(), bob.search(favorites));
        assertEquals(List.of(second.id(), first.id()), alice.page().favorites());

        // 2. Pictures are only used if they really are on a painting
        Painting painting = new Painting();
        alice.own(1, painting);
        alice.use(1, first);
        alice.use(1, second);
        alice.use(1, first);
        alice.use(1, secret);
        assertEquals(List.of("first", "second"), alice.search(recent));
        assertEquals(first.artwork(), painting.state.artwork());
        assertEquals(alice.id, painting.state.data().uploader());
        painting.editable = false;
        alice.use(1, second);
        assertEquals(List.of("first", "second"), alice.search(recent));

        // 3. Everything is still there after a restart
        restart();
        assertEquals(List.of("first", "second"), alice.search(favorites));
        assertEquals(List.of("first", "second"), alice.search(recent));

        // 4. Remove one, delete one and hide one
        alice.say(new Packets.Favorite(first.id(), false));
        assertEquals(List.of("second"), alice.search(favorites));
        bob.say(new Packets.GalleryEdit(second.id(), Packets.GalleryEdit.Action.HIDE));
        assertEquals(List.of(), alice.search(favorites));
        alice.say(new Packets.GalleryEdit(first.id(), Packets.GalleryEdit.Action.DELETE));
        assertEquals(List.of(), alice.search(recent));

        // 5. A damaged file is replaced, but not deleted
        server.close();
        Path file = directory.resolve("players").resolve(alice.id + ".json");
        Files.write(file, new byte[]{'{', 'x'});
        restart();
        assertEquals(List.of(), alice.search(favorites));
        alice.say(new Packets.Favorite(addPicture("third", alice, 4, false).id(), true));
        restart();
        assertEquals(List.of("third"), alice.search(favorites));
        assertEquals(2, Files.size(directory.resolve("players").resolve(alice.id + ".json.damaged")));
    }

    /**
     * Nobody can fill the disk with favorites, but deleted pictures make space for new ones
     */
    @Test
    void favoritesAreLimited() {
        Player alice = new Player("Alice");
        List<GalleryEntry> entries = new ArrayList<>();
        for (int i = 0; i <= PlayerLists.MAX_FAVORITES; i++) {
            entries.add(addPicture("picture" + i, alice, i, false));
            time += 1_000_000_000;
            alice.say(new Packets.Favorite(entries.get(i).id(), true));
        }
        assertEquals(List.of("too_many_favorites"), alice.errors);
        server.gallery().remove(entries.get(0).id());
        alice.say(new Packets.Favorite(entries.get(PlayerLists.MAX_FAVORITES).id(), true));
        assertEquals(1, alice.errors.size());
        assertEquals("picture" + PlayerLists.MAX_FAVORITES, alice.search(GallerySearch.DEFAULT.withTab(GallerySearch.Tab.FAVORITES)).get(0));
    }

    /**
     * The server must not stutter while players look through a big gallery
     */
    @Test
    void bigGalleriesAreFast() {
        Player alice = new Player("Alice");
        List<GalleryEntry> all = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            all.add(addPicture("picture " + i * 7919 % 5000, alice, i, false, "tag" + i % 300, "tag" + i % 7));
            if (i % 5 == 0) {
                time += 1_000_000_000;
                alice.say(new Packets.Favorite(all.get(i).id(), true));
            }
        }

        // The first rounds are slow, as Java still has to optimize the code
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 30; round++) {
            long start = System.nanoTime();
            for (GallerySearch.Tab tab : GallerySearch.Tab.values()) {
                for (GallerySearch.Sort sort : GallerySearch.Sort.values()) {
                    server.gallery().search(alice.id, false, new GallerySearch("picture", tab, sort, ""), all.stream().map(GalleryEntry::id).toList());
                    server.gallery().tags(alice.id, false, Packets.GalleryPage.MAX_TAGS);
                }
            }
            best = Math.min(best, System.nanoTime() - start);
        }
        int searches = GallerySearch.Tab.values().length * GallerySearch.Sort.values().length;
        System.out.println("Searching 5000 pictures takes " + best / searches / 1000 + " microseconds");
        assertTrue(best / searches < 20_000_000);
        assertEquals(List.of("picture 0", "picture 1", "picture 10"),
                alice.search(GallerySearch.DEFAULT.withSort(GallerySearch.Sort.NAME)).subList(0, 3));
        assertEquals((5000 + Packets.GalleryPage.SIZE - 1) / Packets.GalleryPage.SIZE, alice.page().pages());
        // The one that was used most often goes first
        assertEquals(Packets.GalleryPage.MAX_TAGS, alice.page().tags().size());
        assertTrue(alice.page().tags().get(0).length() == 4);
    }

    @Test
    void wandsChangePaintings() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Painting source = new Painting();
        Painting target = new Painting();
        alice.own(1, source);
        bob.own(2, target);
        bob.paintings.put(1, source);
        source.state = source.state.withDirection(Side.SOUTH, Side.NORTH);
        target.state = target.state.withDirection(Side.SOUTH, Side.NORTH).withStyle(PaintingStyle.DEFAULT.withOffset(3, 0));

        // 1. There is nothing to copy or to turn yet
        for (Wand.Mode mode : new Wand.Mode[]{Wand.Mode.COPY, Wand.Mode.ROTATE, Wand.Mode.MIRROR, Wand.Mode.FRAME, Wand.Mode.BACKGROUND}) {
            PaintingState before = target.state;
            bob.errors.clear();
            assertEquals(wand(mode), server.useWand(bob, 2, wand(mode)));
            assertEquals(before, target.state);
            assertEquals(List.of(mode.needsBlock() ? "no_block" : "blank"), bob.errors);
        }

        // 2. Everyone can copy a painting, but only to their own ones. Upgrades and the position are not copied
        Artwork artwork = new Artwork(Hash.of(new byte[1]), "", 300, 200, false);
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(3, 2).withOffset(-5, 1).withGlow(PaintingStyle.Glow.IMAGE).withBackground("minecraft:stone");
        source.state = source.state.withData(source.state.data().withUpgrade(PaintingData.Upgrade.GLOWING).withUpgrade(PaintingData.Upgrade.STURDY)
                .withArtwork(artwork).withStyle(style));
        PaintingState original = source.state;
        Wand copied = server.useWand(bob, 1, wand(Wand.Mode.COPY));
        assertTrue(copied.hasCopied());
        assertEquals(copied, server.useWand(bob, 1, copied));
        assertEquals(original, source.state);
        assertEquals(copied, server.useWand(bob, 2, copied));
        assertEquals(artwork, target.state.artwork());
        assertEquals(style.withOffset(3, 0).withGlow(PaintingStyle.Glow.OFF), target.state.style());
        assertEquals(Set.of(), target.state.data().upgrades());
        assertEquals(bob.id, target.state.data().owner());

        // 3. Four turns and three flips change nothing
        style = target.state.style();
        for (int i = 1; i <= 4; i++) {
            server.useWand(bob, 2, wand(Wand.Mode.ROTATE));
            assertEquals(i % 4, target.state.style().rotation());
            assertEquals(i % 2 == 0 ? 3 : 2, target.state.style().width());
        }
        for (PaintingStyle.Mirroring mirror : new PaintingStyle.Mirroring[]{PaintingStyle.Mirroring.HORIZONTAL, PaintingStyle.Mirroring.VERTICAL, PaintingStyle.Mirroring.NONE}) {
            server.useWand(bob, 2, wand(Wand.Mode.MIRROR));
            assertEquals(mirror, target.state.style().mirror());
        }
        assertEquals(style.withOffset(0, 0), target.state.style().withOffset(0, 0));

        // 4. Blocks
        server.useWand(bob, 2, wand(Wand.Mode.FRAME).withBlock("mod:block"));
        server.useWand(bob, 2, wand(Wand.Mode.BACKGROUND).usedInAir());
        assertEquals("mod:block", target.state.style().frame());
        assertEquals(PaintingStyle.TRANSPARENT, target.state.style().background());

        // 5. Without enough space nothing changes
        PaintingState before = target.state;
        target.walls = wall -> wall.equals(target.block.move(Side.SOUTH, -1));
        for (int i = 0; i < 9; i++) {
            if (i != 4) {
                target.addOther(target.block.x() + (i % 3 - 1) * 3, target.block.y() + (i / 3 - 1) * 2, 1, 1);
            }
        }
        bob.errors.clear();
        time += 10_000_000_000L;
        Wand big = wand(Wand.Mode.COPY).withCopied(source.state.data().withStyle(PaintingStyle.DEFAULT.withSize(16, 11)).asItem(true));
        server.useWand(bob, 2, big);
        assertEquals(List.of("no_space"), bob.errors);
        assertEquals(before, target.state);
    }

    /**
     * Paintings from items can be big, so they need a place as well
     */
    @Test
    void newPaintingsNeedSpace() {
        Player player = new Player("Alice");
        for (int size : new int[]{1, 3}) {
            // 1. Enough space
            Painting painting = new Painting();
            painting.state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH).withStyle(PaintingStyle.DEFAULT.withSize(size, size));
            player.errors.clear();
            PaintingState wanted = painting.state;
            assertTrue(server.hangUp(player, painting));
            assertEquals(wanted, painting.state);
            assertEquals(new GridPos(0, 0, 0), painting.block);

            // 2. It avoids another painting, but not into the land of someone else
            painting.addOther(0, 0, 1, 1);
            painting.land = block -> false;
            assertFalse(server.hangUp(player, painting));
            painting.land = block -> true;
            assertTrue(server.hangUp(player, painting));
            assertFalse(PaintingShape.of(painting.state, painting.block).isSame(PaintingShape.of(wanted, 0, 0, 0)));
            assertTrue(painting.neighbors(PaintingShape.of(painting.state, painting.block)).isEmpty());

            // 3. There is no place at all
            painting.place(new GridPos(0, 0, 0), wanted);
            painting.others.clear();
            painting.addOther(0, 0, 15, 15);
            assertFalse(server.hangUp(player, painting));
            assertEquals(List.of("protected", "no_space"), player.errors);
        }
    }

    /**
     * New pictures are only visible for the uploader and moderators until someone approves them
     */
    @Test
    void newPicturesWaitForReview() throws Exception {
        Config.server().reviewUploads = true;
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player moderator = new Player("Admin");
        moderator.level = 2;
        Image image = Image.of(1500, 900, 30);
        GalleryEntry entry = alice.upload(image, false).entry().orElseThrow();
        alice.upload(Image.of(30, 30, 31), true);

        // 1. Only moderators are told about it, and only once
        assertTrue(entry.pending());
        assertEquals(List.of("pending", "pending"), alice.messages);
        assertEquals(List.of("new_pending"), moderator.messages);
        assertEquals(List.of(), bob.messages);

        // 2. It hangs on a wall, but nobody else can see it there
        Painting painting = new Painting();
        alice.own(1, painting);
        alice.use(1, entry);
        assertEquals(entry.artwork(), painting.state.artwork());
        bob.visible.addAll(image.artwork.files());
        for (String file : image.artwork.files()) {
            assertNull(bob.download(file));
            assertNotNull(alice.download(file));
            assertNotNull(moderator.download(file));
        }
        assertEquals(0, bob.page().entries().size());
        assertEquals(0, bob.page().openCases());
        assertEquals(2, alice.page().entries().size());
        assertEquals(2, moderator.page().openCases());

        // 3. Others can neither use nor change it, and do not get the review page. The uploader can not approve it either
        Painting other = new Painting();
        bob.own(2, other);
        bob.use(2, entry);
        assertTrue(other.state.artwork().isBlank());
        for (Packets.GalleryEdit.Action action : Packets.GalleryEdit.Action.values()) {
            bob.edit(entry, action);
            assertEquals(entry, server.gallery().get(entry.id()));
            time += 10_000_000_000L;
        }
        alice.edit(entry, Packets.GalleryEdit.Action.APPROVE);
        alice.edit(entry, Packets.GalleryEdit.Action.HIDE);
        alice.edit(entry, Packets.GalleryEdit.Action.SHOW);
        assertEquals(entry, server.gallery().get(entry.id()));
        assertNull(bob.review(Packets.ReviewPage.Tab.PENDING));
        assertNull(alice.review(Packets.ReviewPage.Tab.PENDING));

        // 4. Uploading a known image does not help, not even together with a player who is allowed to see it
        Packets.UploadResult again = bob.upload(image, false);
        assertTrue(again.entry().orElseThrow().pending());
        Player carol = new Player("Carol");
        carol.visible.addAll(image.artwork.files());
        assertNull(carol.download(image.artwork.hash()));
        bob.edit(again.entry().get(), Packets.GalleryEdit.Action.DELETE);

        // 5. Approve it, then everyone who can see it loads it again
        restart();
        Packets.ReviewPage page = moderator.review(Packets.ReviewPage.Tab.PENDING);
        assertEquals(Optional.of(entry), page.entry());
        assertEquals(2, page.pending());
        assertEquals(2, page.pages());
        bob.received.clear();
        moderator.edit(entry, Packets.GalleryEdit.Action.APPROVE);
        assertEquals(image.artwork.files().stream().map(Packets.FileAvailable::new).toList(), bob.received);
        assertArrayEquals(image.file, bob.download(image.artwork.hash()));
        assertEquals(List.of(entry.withPending(false)), bob.page().entries());

        // 6. Hidden pictures stay hidden after the review
        GalleryEntry hidden = moderator.review(Packets.ReviewPage.Tab.PENDING).entry().orElseThrow();
        moderator.edit(hidden, Packets.GalleryEdit.Action.APPROVE);
        assertEquals(hidden.withPending(false), server.gallery().get(hidden.id()));
        assertEquals(1, bob.page().entries().size());
        assertNull(bob.download(hidden.artwork().hash()));

        // 7. Moderators do not need a review, and without this setting nobody does
        assertFalse(moderator.upload(Image.of(30, 30, 32), false).entry().orElseThrow().pending());
        Config.server().reviewUploads = false;
        assertFalse(alice.upload(Image.of(30, 30, 33), false).entry().orElseThrow().pending());
    }

    /**
     * Report pictures of the gallery and on paintings
     */
    @Test
    void reportsReachModerators() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player carol = new Player("Carol");
        Player moderator = new Player("Admin");
        moderator.level = 2;
        GalleryEntry first = addPicture("first", alice, 1, false);
        GalleryEntry second = addPicture("second", alice, 2, false);
        GalleryEntry secret = addPicture("secret", alice, 3, true);

        // 1. Reports that make no sense
        assertEquals("picture_gone", bob.report(secret, "I can not see it"));
        assertEquals("own_picture", alice.report(first, "it is mine"));
        assertEquals("no_reason", bob.report(first, " \n "));
        assertNull(bob.review(Packets.ReviewPage.Tab.REPORTED));
        assertEquals(List.of(), moderator.messages);

        // 2. The second report of a player replaces the first one
        assertEquals("", bob.report(first, "wrong"));
        assertEquals("", bob.report(first, "not\nnice"));
        assertEquals("", bob.report(second, "boring"));
        assertEquals("", carol.report(second, "also boring"));
        assertEquals(List.of("new_report"), moderator.messages);

        // 3. A painting, the entry of its uploader is the right one
        GalleryEntry copy = new GalleryEntry(UUID.randomUUID(), second.artwork(), "copy", carol.id, "Carol", false, false, 1, 1, List.of(), 9, 10, 0, "");
        server.gallery().put(copy);
        Painting painting = new Painting();
        alice.own(1, painting);
        painting.state = painting.state.withData(painting.state.data().withPicture(copy));
        bob.paintings.put(1, painting);
        bob.visible.add(copy.artwork().hash());
        bob.say(new Packets.Report(Optional.empty(), 1, copy.artwork().hash(), "stolen"));
        assertEquals(1, server.moderation().openCases() - 2);
        bob.say(new Packets.Report(Optional.empty(), 5, copy.artwork().hash(), "no painting"));
        assertEquals("picture_gone", bob.received.stream().filter(Packets.ReportResult.class::isInstance).map(Packets.ReportResult.class::cast)
                .reduce((a, b) -> b).orElseThrow().error());

        // 4. Everything is still there after a restart, the picture with the most reports goes first
        restart();
        Packets.ReviewPage page = moderator.review(Packets.ReviewPage.Tab.REPORTED);
        assertEquals(Optional.of(second), page.entry());
        assertEquals(List.of("boring", "also boring"), page.reports().stream().map(ImageReport::reason).toList());
        assertEquals(List.of("Bob", "Carol"), page.reports().stream().map(ImageReport::reporterName).toList());
        assertEquals(3, page.reported());

        // 5. Keep one and delete one
        bob.edit(second, Packets.GalleryEdit.Action.DISMISS);
        alice.edit(second, Packets.GalleryEdit.Action.DISMISS);
        assertEquals(3, server.moderation().openCases());
        moderator.edit(second, Packets.GalleryEdit.Action.DISMISS);
        assertNotNull(server.gallery().get(second.id()));
        moderator.edit(first, Packets.GalleryEdit.Action.DELETE);
        assertEquals(1, server.moderation().openCases());
        restart();
        assertEquals(Optional.of(copy), moderator.review(Packets.ReviewPage.Tab.REPORTED).entry());
    }

    /**
     * Helper to choose images that the painting already shows
     */
    private static List<Packets.SlideChoice> known(GalleryEntry... entries) {
        return Arrays.stream(entries).map(entry -> new Packets.SlideChoice(entry.artwork().hash(), Optional.empty())).toList();
    }

    /**
     * Helper to choose pictures of the gallery
     */
    private static List<Packets.SlideChoice> added(GalleryEntry... entries) {
        return Arrays.stream(entries).map(entry -> new Packets.SlideChoice(entry.artwork().hash(), Optional.of(entry.id()))).toList();
    }

    /**
     * Change a slideshow in all possible ways, and in some that are not allowed
     */
    @Test
    void slideshowsCanBeEdited() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry first = addPicture("first", alice, 1, false);
        GalleryEntry second = addPicture("second", alice, 2, false);
        GalleryEntry secret = addPicture("secret", alice, 3, true);
        GalleryEntry own = addPicture("own", bob, 4, true);
        Painting painting = new Painting();
        bob.own(1, painting);
        bob.use(1, first);

        // 1. Nothing works without the upgrade, but the client always gets an answer
        bob.received.clear();
        bob.say(new Packets.EditSlides(3, 1, added(first, second), Slideshow.of(Slideshow.Mode.PULSE, 40)));
        assertEquals(List.of("slideshow_needed"), bob.errors);
        assertEquals(List.of(new Packets.PaintingEdited(3, painting.block, painting.state.data())), bob.received);
        assertEquals(1, painting.state.data().slideCount());

        // 2. Pictures that the player can not see are left out
        painting.state = painting.state.withData(painting.state.data().withUpgrade(PaintingData.Upgrade.SLIDESHOW));
        bob.say(new Packets.EditSlides(4, 1, added(first, second, secret, own), Slideshow.of(Slideshow.Mode.PULSE, 40)));
        assertEquals(List.of(Slide.of(first), Slide.of(second), Slide.of(own)), painting.state.data().slides());
        assertEquals(Slideshow.Mode.PULSE, painting.state.data().slideshow().mode());
        assertEquals(40, painting.state.data().slideshow().interval());
        GallerySearch recent = new GallerySearch("", GallerySearch.Tab.RECENT, GallerySearch.Sort.NEWEST, "");
        assertEquals(Set.of("first", "second", "own"), new HashSet<>(bob.search(recent)));

        // 3. Everyone who may edit it can move the images around, also if they could not add them
        server.gallery().put(second.withHidden(true));
        bob.say(new Packets.EditSlides(5, 1, known(own, second, first, second, secret), Slideshow.of(Slideshow.Mode.SIGNAL, 1)));
        assertEquals(List.of(Slide.of(own), Slide.of(second), Slide.of(first), Slide.of(second)), painting.state.data().slides());
        assertEquals(own.artwork(), painting.state.artwork());

        // 4. One image always stays
        PaintingState before = painting.state;
        for (List<Packets.SlideChoice> choices : List.of(known(), known(secret), added(secret))) {
            bob.say(new Packets.EditSlides(6, 1, choices, Slideshow.of(Slideshow.Mode.TIMER, 1)));
        }
        assertEquals(before, painting.state);
        assertEquals(List.of("slideshow_needed", "picture_gone", "picture_gone", "picture_gone"), bob.errors);

        // 5. Other players and protected land
        alice.paintings.put(1, painting);
        alice.say(new Packets.EditSlides(7, 1, added(first), Slideshow.of(Slideshow.Mode.TIMER, 1)));
        assertEquals(List.of("not_owner"), alice.errors);
        painting.claimed = true;
        bob.say(new Packets.EditSlides(8, 1, added(first), Slideshow.of(Slideshow.Mode.TIMER, 1)));
        assertEquals("protected", bob.errors.get(4));
        painting.claimed = false;
        painting.editable = false;
        bob.say(new Packets.EditSlides(9, 1, added(first), Slideshow.of(Slideshow.Mode.TIMER, 1)));
        assertEquals(before, painting.state);
        painting.editable = true;

        // 6. Choosing another picture in the gallery only replaces the first one
        bob.use(1, first);
        assertEquals(List.of(Slide.of(first), Slide.of(second), Slide.of(first), Slide.of(second)), painting.state.data().slides());

        // 7. Too many packets
        int changes = 0;
        for (int i = 0; i < 200; i++) {
            PaintingState last = painting.state;
            bob.say(new Packets.EditSlides(i, 1, known(first), Slideshow.of(Slideshow.Mode.TIMER, i + 1)));
            bob.say(new Packets.EditSlides(i, 1, known(first), Slideshow.of(Slideshow.Mode.PULSE, i + 1)));
            changes += last.equals(painting.state) ? 0 : 1;
        }
        assertTrue(changes < 30, changes + " changes at once");
    }

    /**
     * The wand can only copy a slideshow to a painting with the same upgrade
     */
    @Test
    void wandsCopySlideshows() {
        Player alice = new Player("Alice");
        List<Slide> slides = List.of(Slide.of(addPicture("a", alice, 1, false)), Slide.of(addPicture("b", alice, 2, false)));
        Painting source = new Painting();
        Painting target = new Painting();
        source.state = source.state.withData(source.state.data().withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, Slideshow.of(Slideshow.Mode.SIGNAL, 9)));
        alice.own(1, source);
        alice.own(2, target);
        Wand wand = server.useWand(alice, 1, wand(Wand.Mode.COPY));
        assertTrue(wand.hasCopied());

        PaintingState before = target.state;
        assertEquals(wand, server.useWand(alice, 2, wand));
        assertEquals(before, target.state);
        assertEquals(List.of("slideshow_needed"), alice.errors);

        target.state = target.state.withData(target.state.data().withUpgrade(PaintingData.Upgrade.SLIDESHOW));
        server.useWand(alice, 2, wand);
        assertEquals(slides, target.state.data().slides());
        assertEquals(source.state.data().slideshow(), target.state.data().slideshow());
    }

    /**
     * A player can report each image of a slideshow, but not any other one
     */
    @Test
    void slidesCanBeReported() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player moderator = new Player("Admin");
        moderator.level = 2;
        GalleryEntry first = addPicture("first", alice, 1, false);
        GalleryEntry second = addPicture("second", alice, 2, true);
        GalleryEntry other = addPicture("other", alice, 3, true);
        Painting painting = new Painting();
        alice.own(1, painting);
        painting.state = painting.state.withData(painting.state.data().withUpgrade(PaintingData.Upgrade.SLIDESHOW)
                .withSlides(List.of(Slide.of(first), Slide.of(second)), Slideshow.of(Slideshow.Mode.TIMER, 20)));
        bob.paintings.put(1, painting);
        bob.visible.addAll(List.of(first.artwork().hash(), second.artwork().hash()));

        bob.say(new Packets.Report(Optional.empty(), 1, other.artwork().hash(), "not here"));
        assertEquals(0, server.moderation().openCases());
        bob.say(new Packets.Report(Optional.empty(), 1, second.artwork().hash(), "wrong"));
        assertEquals(Optional.of(second), moderator.review(Packets.ReviewPage.Tab.REPORTED).entry());
    }

    /**
     * Nobody can fill the disk or the menu of the moderators with reports
     */
    @Test
    void reportsAreLimited() {
        Player alice = new Player("Alice");
        GalleryEntry popular = addPicture("popular", alice, 0, false);
        for (int i = 0; i <= Moderation.MAX_REPORTS; i++) {
            assertEquals(i < Moderation.MAX_REPORTS ? "" : "enough_reports", new Player("Player" + i).report(popular, "wrong"));
        }
        Player bob = new Player("Bob");
        for (int i = 1; i <= Moderation.MAX_REPORTS_PER_PLAYER + 1; i++) {
            assertEquals(i <= Moderation.MAX_REPORTS_PER_PLAYER ? "" : "too_many_reports", bob.report(addPicture("p" + i, alice, i, false), "wrong"));
        }
        int answers = 0;
        bob.received.clear();
        for (int i = 0; i < 100; i++) {
            bob.say(new Packets.Report(Optional.of(popular.id()), 0, "", "wrong"));
            answers += bob.find(Packets.ReportResult.class).error().equals("too_fast") ? 0 : 1;
            bob.received.clear();
        }
        assertTrue(answers <= 5);
    }

    /**
     * Delete an image that several players uploaded, and keep it away
     */
    @Test
    void imagesCanBePurgedAndBanned() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player moderator = new Player("Admin");
        moderator.level = 2;
        Image image = Image.of(1500, 900, 40);
        GalleryEntry first = alice.upload(image, false).entry().orElseThrow();
        GalleryEntry second = bob.upload(image, true).entry().orElseThrow();
        GalleryEntry other = alice.upload(Image.of(30, 30, 41), false).entry().orElseThrow();

        // 1. Deleting only one entry is not enough
        moderator.edit(second, Packets.GalleryEdit.Action.DELETE);
        assertEquals(3, files().size());
        second = bob.upload(image, true).entry().orElseThrow();

        // 2. Not even the uploader can do this, as it also affects others
        for (Packets.GalleryEdit.Action action : List.of(Packets.GalleryEdit.Action.PURGE, Packets.GalleryEdit.Action.BAN)) {
            alice.edit(first, action);
            bob.edit(first, action);
        }
        bob.say(new Packets.Unban(image.artwork.hash()));
        assertEquals(3, server.gallery().all().size());

        // 3. Delete all of them at once, everyone forgets the files
        alice.received.clear();
        moderator.edit(first, Packets.GalleryEdit.Action.PURGE);
        assertEquals(List.of(other), List.copyOf(server.gallery().all()));
        assertEquals(other.artwork().files(), List.copyOf(files()));
        assertEquals(image.artwork.files().stream().map(Packets.FileGone::new).toList(), alice.received);

        // 4. It can be uploaded again until it is banned
        first = alice.upload(image, false).entry().orElseThrow();
        moderator.edit(first, Packets.GalleryEdit.Action.BAN);
        assertEquals("banned", alice.upload(image, false).error());
        assertEquals("banned", moderator.upload(image, false).error());
        restart();
        assertEquals("banned", bob.upload(image, false).error());
        assertEquals(other.artwork().files(), List.copyOf(files()));

        // 5. It can not be hidden in the preview of another image either
        Image small = Image.of(750, 450, 42);
        GalleryEntry bad = alice.upload(small, false).entry().orElseThrow();
        moderator.edit(bad, Packets.GalleryEdit.Action.BAN);
        Image hiding = new Image(new Artwork(image.artwork.hash(), small.artwork.hash(), 1500, 900, false), image.file, small.file);
        assertEquals("banned", bob.upload(hiding, false).error());

        // 6. An upload that is already running when the image gets banned
        Image late = Image.of(300, 300, 43);
        bob.stopAfter = late.file.length / 2;
        bob.startUpload(late.artwork, late.file, 0, late.all(), false);
        waitFor(() -> bob.sent >= bob.stopAfter);
        server.moderation().ban(Operator.of(moderator), late.artwork.hash());
        bob.stopAfter = Integer.MAX_VALUE;
        bob.continueUpload(bob.sent);
        assertEquals("banned", bob.await(Packets.UploadResult.class).error());
        assertEquals(other.artwork().files(), List.copyOf(files()));

        // 7. Allow it again
        Packets.ReviewPage page = moderator.review(Packets.ReviewPage.Tab.BANNED);
        assertEquals(List.of(late.artwork.hash(), small.artwork.hash(), image.artwork.hash()), page.banned().stream().map(BannedImage::hash).toList());
        assertEquals("Alice", page.banned().get(2).uploaderName());
        assertEquals("Admin", page.banned().get(2).bannedBy());
        moderator.say(new Packets.Unban(image.artwork.hash()));
        assertEquals("", bob.upload(image, false).error());
    }

    /**
     * Change settings from the menu, they have an effect right away
     */
    @Test
    void settingsCanBeChanged() throws Exception {
        Player alice = new Player("Alice");
        Player moderator = new Player("Admin");
        moderator.level = 2;

        // 1. Others learn nothing about the settings
        alice.say(new Packets.ConfigRequest());
        assertEquals(List.of(new Packets.ServerConfig(false, List.of())), alice.received);
        alice.say(new Packets.ConfigChange(List.of(new Packets.Setting("uploadPermissionLevel", "4"))));
        assertEquals(0, Config.server().uploadPermissionLevel);
        assertEquals(List.of("config_forbidden"), alice.errors);

        // 2. Everyone who opened the menu sees the change
        moderator.say(new Packets.ConfigRequest());
        assertEquals(ConfigOption.SERVER.size(), moderator.find(Packets.ServerConfig.class).values().size());
        moderator.received.clear();
        alice.received.clear();
        moderator.say(new Packets.ConfigChange(List.of(new Packets.Setting("maxImageSide", "100"), new Packets.Setting("megabytesPerSecondTotal", "0.5"))));
        assertTrue(moderator.find(Packets.ServerConfig.class).values().contains(new Packets.Setting("maxImageSide", "100")));
        // Everyone has to know the rules for paintings
        assertEquals(List.of(new Packets.Rules(Config.server().maxAvoidBlocks), new Packets.ServerConfig(false, List.of())), alice.received);
        assertEquals(0.5, Config.server().megabytesPerSecondTotal);
        assertEquals("invalid", alice.upload(Image.of(101, 50, 50), false).error());
        assertEquals("", alice.upload(Image.of(100, 50, 50), false).error());

        // 3. Nothing changes if one of the values is wrong, or if it belongs to the client
        for (Packets.Setting wrong : List.of(new Packets.Setting("maxImageSide", "1"), new Packets.Setting("maxImageSide", "NaN"),
                new Packets.Setting("reviewUploads", "maybe"), new Packets.Setting("videoMemoryMegabytes", "100"))) {
            time += 10_000_000_000L;
            moderator.say(new Packets.ConfigChange(List.of(new Packets.Setting("maxAvoidBlocks", "5"), wrong)));
            assertEquals(2, Config.server().maxAvoidBlocks);
        }
        assertEquals(List.of("config_invalid", "config_invalid", "config_invalid", "config_invalid"), moderator.errors);

        // 4. The permission itself can change as well
        time += 10_000_000_000L;
        moderator.say(new Packets.ConfigChange(List.of(new Packets.Setting("configurePermissionLevel", "3"))));
        moderator.say(new Packets.ConfigChange(List.of(new Packets.Setting("configurePermissionLevel", "0"))));
        assertEquals(3, Config.server().configurePermissionLevel);
    }

    /**
     * Someone who uses commands and remembers the answers
     */
    private record Typist(String name, int level, User player, List<String> answers) implements CommandUser {
        private Typist(String name, int level, User player) {
            this(name, level, player, new ArrayList<>());
        }

        @Override
        public UUID id() {
            return player == null ? PaintingData.NOBODY : player.id();
        }

        @Override
        public boolean hasPermission(Permission permission) {
            return level >= permission.level();
        }

        @Override
        public void reply(String message, Object... arguments) {
            answers.add(message + Arrays.toString(arguments));
        }

        @Override
        public void fail(String message, Object... arguments) {
            answers.add("! " + message + Arrays.toString(arguments));
        }
    }

    /**
     * Use a command
     * @return the answers
     */
    private List<String> use(Typist user, String text) {
        user.answers.clear();
        server.commands().execute(user, text);
        return List.copyOf(user.answers);
    }

    /**
     * Delete and ban images with commands
     */
    @Test
    void commandsDeleteImages() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Typist console = new Typist("Server", 4, null);
        GalleryEntry shared = alice.upload(Image.of(30, 30, 60), false).entry().orElseThrow();
        bob.upload(Image.of(30, 30, 60), true);
        GalleryEntry single = bob.upload(Image.of(30, 30, 61), false).entry().orElseThrow();
        String hash = shared.artwork().hash();
        String start = hash.substring(0, 12);

        // 1. Players without any permission do not have the command at all
        Typist player = new Typist("Alice", 0, alice);
        assertFalse(ServerCommands.isAllowed(player));
        assertEquals(List.of("! command.unknown[delete]"), use(player, "delete " + hash));
        assertEquals(List.of(), use(player, ""));
        assertEquals(List.of(), server.commands().suggest(player, "delete "));
        assertTrue(ServerCommands.isAllowed(console));
        assertEquals(12, use(console, "").size());

        // 2. Find the hash, also of hidden pictures
        assertEquals(3, server.gallery().all().size());
        assertEquals(List.of("command.found[2]", "command.found_picture[" + single.artwork().hash().substring(0, 12) + ", pic, Bob]",
                "command.found_picture[" + start + ", pic, Bob]"), use(console, "search bob"));
        assertTrue(server.commands().suggest(console, "delete ").contains(start));
        assertEquals(List.of(start), server.commands().suggest(console, "ban " + hash.substring(0, 10).toUpperCase(Locale.ROOT)));

        // 3. Delete it everywhere
        assertEquals(List.of("! command.hash_short[6]"), use(console, "delete " + hash.substring(0, 5)));
        assertEquals(List.of("! command.hash_unknown[zzzzzzz]"), use(console, "delete zzzzzzz"));
        assertEquals(List.of("command.deleted[" + start + ", 2]"), use(console, "delete " + start));
        assertEquals(Set.of(single.artwork().hash()), files());

        // 4. Ban it, although nobody has it anymore
        assertEquals(List.of("command.banned[" + start + ", 0]"), use(console, "BAN " + hash));
        assertEquals("banned", alice.upload(Image.of(30, 30, 60), false).error());
        assertEquals(List.of(start), server.commands().suggest(console, "unban "));
        assertEquals(List.of("command.unbanned[" + start + "]"), use(console, "unban " + start));
        assertEquals("", alice.upload(Image.of(30, 30, 60), false).error());

        // 5. Delete everything of a player, but only after a confirmation
        bob.upload(Image.of(30, 30, 60), false);
        assertEquals(List.of("! command.player_unknown[Nobody]"), use(console, "delete_player Nobody confirm"));
        assertEquals(List.of("command.confirm_delete_player[bob, 2, confirm]"), use(console, "delete_player bob"));
        assertEquals(List.of("Bob"), server.commands().suggest(console, "delete_player b"));
        assertEquals(List.of("confirm"), server.commands().suggest(console, "delete_player Bob "));
        assertEquals(List.of("command.deleted_player[" + bob.id + ", 2]"), use(console, "delete_player " + bob.id + " confirm"));
        assertEquals(List.of(alice.id), server.gallery().all().stream().map(GalleryEntry::owner).toList());
        assertEquals(Set.of(hash), files());

        // 6. Two players had the same name
        new Player("Alice").upload(Image.of(30, 30, 62), false);
        assertEquals(3, use(console, "delete_player Alice confirm").size());
        assertEquals(2, server.gallery().all().size());

        // 7. Only players can open a menu
        assertEquals(List.of("! command.players_only[]"), use(console, "review"));
        alice.received.clear();
        assertEquals(List.of(), use(new Typist("Alice", 2, alice), "review"));
        assertEquals(List.of(new Packets.OpenReview()), alice.received);
    }

    /**
     * Files nobody needs are deleted, but not the ones of uploads in progress
     */
    @Test
    void commandCleansUp() throws Exception {
        Player alice = new Player("Alice");
        Typist console = new Typist("Server", 4, null);
        Image image = Image.of(200, 200, 70);
        alice.upload(image, false);
        Image unfinished = Image.of(1500, 900, 71);
        alice.stopAfter = unfinished.file.length / 2;
        alice.startUpload(unfinished.artwork, unfinished.file, unfinished.preview.length, unfinished.all(), false);
        waitFor(() -> alice.sent >= alice.stopAfter);
        String orphan = Hash.of(new byte[5]);
        Files.write(Files.createDirectories(directory.resolve(orphan.substring(0, 2))).resolve(orphan), new byte[5]);

        // 1. The answer arrives later
        assertEquals(List.of(), use(console, "cleanup"));
        waitFor(() -> !console.answers.isEmpty());
        assertEquals(List.of("command.cleaned_up[1]"), console.answers);

        // 2. The upload still works
        alice.stopAfter = Integer.MAX_VALUE;
        alice.continueUpload(alice.sent);
        assertEquals("", alice.await(Packets.UploadResult.class).error());
        assertEquals(3, files().size());
    }

    /**
     * Change settings and permissions with commands
     */
    @Test
    void commandsChangeSettings() {
        Typist console = new Typist("Server", 4, null);
        assertEquals(ConfigOption.SERVER.size(), use(console, "config").size());
        assertEquals("command.config_value[maxImageSide, 8192]", use(console, "config maximageside").get(0));
        assertEquals(List.of("command.config_changed[maxImageSide, 4096]"), use(console, "config maxImageSide 4096"));
        assertEquals(4096, Config.server().maxImageSide);
        assertEquals(List.of("! command.config_range[maxImageSide, 16, 32768]"), use(console, "config maxImageSide 5").stream()
                .map(answer -> answer.replaceFirst("16, \\d+", "16, 32768")).toList());
        assertEquals(List.of("! command.config_switch[reviewUploads]"), use(console, "config reviewUploads 1"));
        assertEquals(List.of("! command.config_min[megabytesPerSecondTotal, 0.05]"), use(console, "config megabytesPerSecondTotal 0"));
        assertEquals(List.of("! command.config_unknown[videoMemoryMegabytes]"), use(console, "config videoMemoryMegabytes 5"));
        use(console, "config maxImageSide default");
        assertEquals(8192, Config.server().maxImageSide);

        // The permission levels have shorter names here
        assertEquals(Permission.values().length, use(console, "permission").size());
        assertEquals(List.of("command.permission[delete.others, 4]"), use(console, "permission delete.others 4"));
        assertEquals(4, Config.server().deleteOthersPermissionLevel);
        assertEquals(List.of("! command.permission_range[]"), use(console, "permission upload 5"));
        assertEquals(List.of("! command.permission_unknown[fly]"), use(console, "permission fly 1"));
        Typist operator = new Typist("Admin", 2, new Player("Admin"));
        assertEquals(List.of("! command.unknown[delete]"), use(operator, "delete 123456"));

        // Suggestions for each word
        assertEquals(List.of("config", "cleanup").stream().sorted().toList(), server.commands().suggest(console, "c").stream().sorted().toList());
        assertEquals(List.of("reviewUploads"), server.commands().suggest(console, "config rev"));
        assertEquals(List.of("true", "false", "default"), server.commands().suggest(console, "config reviewUploads "));
        assertEquals(List.of(), server.commands().suggest(console, "config reviewUploads true "));
        assertEquals(List.of("edit.own", "edit.others"), server.commands().suggest(console, "permission edit"));
    }

    /**
     * Mods for permissions can give each player their own limits
     */
    @Test
    void limitsDependOnThePlayer() throws Exception {
        Config.server().maxImagesPerPlayer = 2;
        Config.server().maxMegabytesPerPlayer = 1;
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");

        // 1. Without an own limit the settings count
        for (Player player : List.of(alice, bob)) {
            for (int i = 0; i < 2; i++) {
                assertEquals("", player.upload(Image.of(30, 30, 80 + i), false).error());
            }
            assertEquals("too_many", player.upload(Image.of(30, 30, 82), false).error());
        }
        long size = server.gallery().sizeOf(alice.id);
        assertEquals(new Quota(2, size, 2, 1), alice.page().quota());

        // 2. Only one of the limits can be different as well
        alice.limits.put(QuotaLimit.IMAGES, 3);
        assertEquals(new Quota(2, size, 3, 1), alice.page().quota());
        assertEquals("", alice.upload(Image.of(30, 30, 82), false).error());
        assertEquals("too_many", alice.upload(Image.of(30, 30, 83), false).error());
        assertEquals("too_many", bob.upload(Image.of(30, 30, 82), false).error());
        alice.limits.put(QuotaLimit.IMAGES, 10);
        // Random noise needs 3 bytes per pixel
        assertEquals("quota", alice.upload(Image.of(600, 600, 84), false).error());
        alice.limits.put(QuotaLimit.MEGABYTES, 50);
        assertEquals("", alice.upload(Image.of(600, 600, 84), false).error());

        // 3. A limit that got lower deletes nothing, and a negative one is the same as none
        alice.limits.put(QuotaLimit.IMAGES, 0);
        assertEquals("too_many", alice.upload(Image.of(30, 30, 85), false).error());
        assertEquals(4, alice.page().quota().images());
        alice.limits.put(QuotaLimit.IMAGES, -1);
        assertEquals(2, alice.page().quota().maxImages());

        // 4. Numbers that were set by a mod
        assertEquals(OptionalInt.of(50), QuotaLimit.parse(" 50 "));
        for (String invalid : List.of("", "many", "1.5", "99999999999")) {
            assertEquals(OptionalInt.empty(), QuotaLimit.parse(invalid));
        }
    }

    /**
     * Helper to add a file to the folder of the modpack
     */
    private void addPreset(String name, byte[] file) throws IOException {
        Path path = directory.resolve("game/presets").resolve(name);
        Files.createDirectories(path.getParent());
        Files.write(path, file);
    }

    /**
     * Helper to start the server again and wait until all presets were added
     * @return the names of all pictures in the gallery
     */
    private List<String> loadPresets(int expected) {
        restart();
        waitFor(() -> server.gallery().all().size() >= expected);
        // Nothing more may follow
        for (int i = 0; i < 100; i++) {
            work();
        }
        return server.gallery().all().stream().map(GalleryEntry::name).sorted().toList();
    }

    /**
     * Images of a modpack are in the gallery of each new world
     */
    @Test
    void presetsAreImportedOnce() throws Exception {
        Image small = Image.of(200, 100, 90);
        Image large = Image.of(1500, 900, 91);
        addPreset("small.png", small.file);
        addPreset("more/large.PNG", large.file);
        // The same image again, and a file with something else behind the image
        addPreset("more/copy.png", small.file);
        addPreset("readme.txt", "No image".getBytes(StandardCharsets.UTF_8));
        addPreset("broken.png", Arrays.copyOf(small.file, 500));

        // 1. Both of them belong to nobody, and the preview was created
        assertEquals(2, loadPresets(2).size());
        GalleryEntry entry = server.gallery().all().stream().filter(other -> other.name().equals("large")).findFirst().orElseThrow();
        assertTrue(entry.isPreset() && entry.isPublic());
        assertEquals(new Artwork(large.artwork.hash(), large.artwork.preview(), 1500, 900, false), entry.artwork());
        assertEquals(5, entry.width());
        assertEquals(3, entry.height());

        // 2. Everyone can use them, but they do not count for anybody, and only moderators can delete them
        Player alice = new Player("Alice");
        assertEquals(2, alice.page().entries().size());
        assertEquals(0, alice.page().quota().images());
        assertArrayEquals(large.file, alice.download(large.artwork.hash()));
        assertArrayEquals(large.preview, alice.download(large.artwork.preview()));
        alice.edit(entry, Packets.GalleryEdit.Action.DELETE);
        alice.say(new Packets.GalleryUpdate(entry.id(), "mine", 1, 1, List.of()));
        alice.say(new Packets.EditTags(List.of(entry.id()), List.of("mine"), List.of()));
        assertEquals(entry, server.gallery().get(entry.id()));

        // 3. They are not cleaned up, and a restart does not add them again
        Typist console = new Typist("Server", 4, null);
        use(console, "cleanup");
        waitFor(() -> !console.answers.isEmpty());
        assertEquals(List.of("command.cleaned_up[0]"), console.answers);
        assertEquals(2, loadPresets(2).size());
        assertArrayEquals(large.file, alice.download(large.artwork.hash()));

        // 4. Deleted ones never come back, but new files are still added
        Player moderator = new Player("Admin");
        moderator.level = 2;
        moderator.edit(entry, Packets.GalleryEdit.Action.DELETE);
        addPreset("new.png", Image.of(50, 50, 92).file);
        List<String> names = loadPresets(2);
        assertEquals(2, names.size());
        assertFalse(names.contains("large"));
        assertTrue(names.contains("new"));

        // 5. A banned one is not added in another world either
        addPreset("bad.png", Image.of(60, 60, 93).file);
        server.moderation().ban(Operator.of(moderator), Image.of(60, 60, 93).artwork.hash());
        assertEquals(names, loadPresets(2));

        // 6. Both hashes of the large image are gone, the others are still here
        assertEquals(Set.of(small.artwork.hash(), Image.of(50, 50, 92).artwork.hash()),
                files().stream().filter(name -> !name.contains(".")).collect(Collectors.toSet()));
    }

    /**
     * A world that was given to someone else still contains all pictures, as nothing is stored outside of it
     */
    @Test
    void worldsCanMoveToAnotherComputer() throws Exception {
        // 1. Create a world with an image of the modpack and one of a player
        Image preset = Image.of(1500, 900, 94);
        Image own = Image.of(1200, 800, 95);
        addPreset("preset.png", preset.file);
        loadPresets(1);
        assertEquals("", new Player("Alice").upload(own, false).error());
        List<GalleryEntry> entries = new Player("Alice").page().entries();
        assertEquals(2, entries.size());
        server.close();

        // 2. Copy only the world, the other computer does not have the folder with the preset images
        Path other = Files.createDirectories(directory.resolve("other"));
        List<Path> world;
        try (Stream<Path> paths = Files.walk(directory)) {
            world = paths.filter(path -> !path.startsWith(other) && !path.startsWith(directory.resolve("game"))).toList();
        }
        for (Path path : world) {
            Path target = other.resolve(directory.relativize(path).toString());
            if (Files.isDirectory(path)) {
                Files.createDirectories(target);
            } else {
                Files.copy(path, target);
            }
        }
        directory = other;
        tasks.clear();
        start();

        // 3. Another player can use everything there, also after unused files were deleted
        Player bob = new Player("Bob");
        Typist console = new Typist("Server", 4, null);
        use(console, "cleanup");
        waitFor(() -> !console.answers.isEmpty());
        assertEquals(List.of("command.cleaned_up[0]"), console.answers);
        assertEquals(entries, bob.page().entries());
        assertEquals(0, bob.page().quota().images());
        for (Image image : List.of(preset, own)) {
            assertArrayEquals(image.file, bob.download(image.artwork.hash()));
            assertArrayEquals(image.preview, bob.download(image.artwork.preview()));
        }
    }

    /**
     * Other formats are converted like in an upload, and the folder can be missing
     */
    @Test
    void presetsAreConverted() throws Exception {
        assertEquals(List.of(), loadPresets(0));
        BufferedImage image = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        image.setRGB(3, 4, 0x123456);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "bmp", out));
        addPreset("old format.bmp", out.toByteArray());
        Config.server().maxImageSide = 100;
        addPreset("too large.png", Image.of(101, 10, 94).file);

        assertEquals(List.of("old format"), loadPresets(1));
        Artwork artwork = server.gallery().all().iterator().next().artwork();
        Player alice = new Player("Alice");
        PixelBuffer pixels = ImageCodec.decode(ImageFile.check(alice.download(artwork.hash())));
        assertEquals(0xFF123456, pixels.pixels()[4 * 40 + 3]);
    }

    /**
     * Images that look like a banned one have to be approved first
     */
    @Test
    void similarImagesNeedAReview() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Player moderator = new Player("Admin");
        moderator.level = 2;
        PixelBuffer bad = ellipses(900, 600, 1);
        Image original = Image.from(bad, ImageCodec.encodePng(bad));
        Image compressed = Image.from(bad, ImageFile.clean(ImageCodec.encodeJpeg(bad, 60)).data());
        PixelBuffer scaled = bad.scaled(700, 467);
        Image smaller = Image.from(scaled, ImageCodec.encodePng(scaled));
        PixelBuffer good = ellipses(900, 600, 2);
        Image other = Image.from(good, ImageCodec.encodePng(good));

        // 1. Nothing is banned yet
        GalleryEntry first = alice.upload(original, false).entry().orElseThrow();
        assertFalse(first.pending());
        moderator.edit(first, Packets.GalleryEdit.Action.BAN);
        waitFor(() -> !server.moderation().banned().iterator().next().look().isEmpty());

        // 2. The file is different, but it looks the same
        moderator.messages.clear();
        GalleryEntry again = bob.upload(compressed, false).entry().orElseThrow();
        assertTrue(again.pending());
        assertEquals(original.artwork.hash(), server.gallery().get(again.id()).similar());
        assertEquals(List.of("new_similar"), moderator.messages);
        // The uploader is not told why, otherwise it would be easy to try until it works
        assertEquals("", again.similar());
        assertEquals(List.of("pending"), bob.messages);
        assertEquals(0, alice.page().entries().size());
        assertEquals("", bob.page().entries().get(0).similar());

        // 3. Moderators see which one it is, and decide
        Packets.ReviewPage page = moderator.review(Packets.ReviewPage.Tab.PENDING);
        assertEquals(original.artwork.hash(), page.similar().orElseThrow().hash());
        assertEquals("pic", page.similar().get().name());
        moderator.edit(again, Packets.GalleryEdit.Action.APPROVE);
        assertEquals("", server.gallery().get(again.id()).similar());
        assertEquals(1, alice.page().entries().size());
        // The same file does not need another review
        assertFalse(alice.upload(compressed, false).entry().orElseThrow().pending());

        // 4. It still works after a restart, and others are not affected
        restart();
        assertTrue(alice.upload(smaller, false).entry().orElseThrow().pending());
        assertFalse(alice.upload(other, false).entry().orElseThrow().pending());

        // 5. It can be turned off
        Config.server().bannedImageTolerance = 0;
        PixelBuffer tiny = bad.scaled(300, 200);
        assertFalse(alice.upload(Image.from(tiny, ImageCodec.encodePng(tiny)), false).entry().orElseThrow().pending());
    }

    /**
     * Helper to create an image that is no random noise
     */
    private static PixelBuffer ellipses(int width, int height, int seed) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        Random random = new Random(seed);
        for (int i = 0; i < 30; i++) {
            graphics.setColor(new Color(random.nextInt(0x1000000)));
            graphics.fillOval(random.nextInt(width) - 100, random.nextInt(height) - 100, 100 + random.nextInt(200), 100 + random.nextInt(200));
        }
        graphics.dispose();
        return ImageCodec.toPixels(image);
    }

    /**
     * Change the tags of many pictures at once
     */
    @Test
    void tagsOfManyPicturesCanBeChanged() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        GalleryEntry plain = addPicture("plain", alice, 1, false);
        GalleryEntry full = addPicture("full", alice, 2, false, "a", "b", "c", "d", "e", "f", "g", "h");
        GalleryEntry foreign = addPicture("foreign", bob, 3, false, "old");
        List<UUID> all = List.of(plain.id(), full.id(), foreign.id(), plain.id(), UUID.randomUUID());

        // 1. Pictures of others are left out, and a picture with too many tags does not change at all
        alice.say(new Packets.EditTags(all, List.of("New", "a"), List.of("old", "b")));
        assertEquals(List.of(new Packets.TagsEdited(2, List.of())), alice.received);
        assertEquals(List.of("new", "a"), server.gallery().get(plain.id()).tags());
        assertEquals(List.of("a", "c", "d", "e", "f", "g", "h", "new"), server.gallery().get(full.id()).tags());
        assertEquals(foreign, server.gallery().get(foreign.id()));
        alice.received.clear();
        alice.say(new Packets.EditTags(all, List.of("x"), List.of()));
        assertEquals(List.of(new Packets.TagsEdited(1, List.of("full"))), alice.received);
        assertEquals(8, server.gallery().get(full.id()).tags().size());

        // 2. Moderators can change all of them
        bob.level = 2;
        bob.say(new Packets.EditTags(all, List.of(), List.of("a", "x", "old", "new")));
        assertEquals(List.of(new Packets.TagsEdited(3, List.of())), bob.received);
        assertEquals(List.of(), server.gallery().get(plain.id()).tags());
        assertEquals(List.of(), server.gallery().get(foreign.id()).tags());

        // 3. Uploads have their tags right from the start
        alice.tags = List.of("Landscape", "#sea", "landscape");
        GalleryEntry uploaded = alice.upload(Image.of(30, 30, 95), false).entry().orElseThrow();
        assertEquals(List.of("landscape", "sea"), uploaded.tags());
        assertEquals(List.of("pic"), alice.search(new GallerySearch("", GallerySearch.Tab.ALL, GallerySearch.Sort.NEWEST, "sea")));
    }

    /**
     * Nobody can change a locked painting by accident, and only the owner or a moderator can unlock it
     */
    @Test
    void paintingsCanBeLocked() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Painting painting = new Painting();
        alice.own(1, painting);
        bob.paintings.put(1, painting);
        GalleryEntry entry = addPicture("a", alice, 1, false);

        // 1. Others can not lock it
        bob.say(new Packets.LockPainting(1));
        server.useWand(bob, 1, wand(Wand.Mode.LOCK));
        assertFalse(painting.state.data().locked());
        assertEquals(List.of("not_owner", "not_owner"), bob.errors);
        painting.claimed = true;
        alice.say(new Packets.LockPainting(1));
        assertFalse(painting.state.data().locked());
        painting.claimed = false;
        alice.say(new Packets.LockPainting(1));
        assertTrue(painting.state.data().locked());
        assertEquals(List.of("locked"), alice.messages);

        // 2. Nothing works anymore, also not for its owner or a moderator
        bob.level = 2;
        assertFalse(canEdit(alice, painting));
        assertFalse(canEdit(bob, painting));
        PaintingState before = painting.state;
        alice.errors.clear();
        alice.use(1, entry);
        alice.say(new Packets.EditSlides(1, 1, added(entry), Slideshow.NONE));
        // The menu could still have been open
        alice.say(new Packets.LockPainting(1));
        for (Wand.Mode mode : Wand.Mode.values()) {
            if (mode != Wand.Mode.LOCK && !mode.copies()) {
                server.useWand(alice, 1, wand(mode).withBlock("minecraft:stone"));
            }
        }
        assertEquals(before, painting.state);
        assertEquals(Set.of("locked"), new HashSet<>(alice.errors));
        assertEquals(10, alice.errors.size());

        // 3. Only the wand unlocks it
        time += 10_000_000_000L;
        server.useWand(alice, 1, wand(Wand.Mode.LOCK));
        assertFalse(painting.state.data().locked());
        server.useWand(bob, 1, wand(Wand.Mode.LOCK));
        assertTrue(painting.state.data().locked());
        server.useWand(bob, 1, wand(Wand.Mode.LOCK));
        assertEquals(List.of("locked", "unlocked"), alice.messages);
        assertEquals(List.of("locked", "unlocked"), bob.messages);
        assertTrue(canEdit(alice, painting));
    }

    /**
     * The modes of the wand that are newer than the others
     */
    @Test
    void wandsCopyLooksAndOpenTheMenu() {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Painting source = new Painting();
        Painting target = new Painting();
        alice.own(1, source);
        bob.own(2, target);
        bob.paintings.put(1, source);
        Artwork artwork = new Artwork(Hash.of(new byte[1]), "", 300, 200, false);
        Artwork other = new Artwork(Hash.of(new byte[2]), "", 200, 300, false);
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(3, 2).withColoring(Coloring.DEFAULT.withBrightness(40)).withBackground("minecraft:stone");
        source.state = source.state.withData(source.state.data().withArtwork(artwork).withStyle(style).withLocked(true));
        target.state = target.state.withArtwork(other);

        // 1. Only the look is copied, also from a locked painting of someone else
        Wand wand = server.useWand(bob, 1, wand(Wand.Mode.COPY_STYLE));
        assertTrue(wand.hasCopied());
        server.useWand(bob, 2, wand);
        assertEquals(other, target.state.artwork());
        assertEquals(style.withSize(2, 3), target.state.style());
        // The same wand can copy everything in the other mode
        server.useWand(bob, 2, wand.withMode(Wand.Mode.COPY));
        assertEquals(artwork, target.state.artwork());
        assertEquals(style, target.state.style());

        // 2. Open the menu, but only for paintings that can be changed
        server.useWand(bob, 2, wand(Wand.Mode.EDIT));
        assertEquals(List.of(new Packets.OpenMenu(2)), bob.received);
        bob.received.clear();
        server.useWand(bob, 1, wand(Wand.Mode.EDIT));
        bob.say(new Packets.MenuRequest(1));
        assertEquals(List.of("not_owner", "not_owner"), bob.errors);
        assertEquals(List.of(), bob.received);
        bob.say(new Packets.MenuRequest(2));
        assertEquals(List.of(new Packets.OpenMenu(2)), bob.received);

        // 3. Moving and scaling happen on the client, a click alone changes nothing
        PaintingState before = target.state;
        for (Wand.Mode mode : List.of(Wand.Mode.MOVE, Wand.Mode.SCALE)) {
            assertEquals(wand(mode), server.useWand(bob, 2, wand(mode)));
        }
        assertEquals(before, target.state);

        // 4. The mode is changed by the client, every mode can be reached
        bob.received.clear();
        for (Wand.Mode mode : Wand.Mode.values()) {
            bob.say(new Packets.WandMode(mode.ordinal(), mode));
            assertEquals(mode, bob.wandMode);
            assertEquals(List.of(new Packets.WandModeSet(mode.ordinal())), bob.received);
            bob.received.clear();
        }

        // 5. Without an answer the client knows that it has to try it again
        for (int i = 0; i < 100; i++) {
            bob.say(new Packets.WandMode(i, Wand.Mode.COPY));
        }
        int answers = bob.received.size();
        assertTrue(answers > 0 && answers < 100);
        bob.say(new Packets.WandMode(100, Wand.Mode.LOCK));
        assertEquals(Wand.Mode.COPY, bob.wandMode);
        assertEquals(answers, bob.received.size());
    }

    /**
     * Change paintings in all possible ways with the command
     */
    @Test
    void commandsEditPaintings() {
        Player alice = new Player("Alice");
        Typist console = new Typist("Server", 2, null);
        Painting painting = new Painting();
        alice.own(1, painting);
        GalleryEntry entry = addPicture("a", alice, 1, false);
        addPicture("secret", alice, 2, true);
        String hash = entry.artwork().hash().substring(0, 12);

        // 1. Every option, a lock does not stop it
        painting.state = painting.state.withData(painting.state.data().withUpgrade(PaintingData.Upgrade.GLOWING).withLocked(true));
        assertEquals(List.of("command.edited[1, 1]"), edit(console, "image " + hash, painting));
        assertEquals(entry.artwork(), painting.state.artwork());
        assertEquals(List.of(3, 2), List.of(painting.state.style().width(), painting.state.style().height()));
        assertEquals("a", painting.state.data().imageName());
        for (String text : List.of("size 6", "alignment crop", "size 5 4", "rotation 90", "mirror vertical", "offset 8 -8", "frame gold_block",
                "background minecraft:stone", "glow image", "two_sided true", "filter sharp", "crop 25 75 200", "brightness 40", "tint #123456", "opacity 50")) {
            time += 10_000_000_000L;
            assertEquals(List.of("command.edited[1, 1]"), edit(console, text, painting), text);
            assertEquals(List.of("! error.unchanged[]"), edit(console, text, painting), text);
        }
        PaintingStyle style = painting.state.style();
        assertEquals(List.of(5, 4, 8, -8, 1), List.of(style.width(), style.height(), style.offsetX(), style.offsetY(), style.rotation()));
        assertEquals("minecraft:gold_block", style.frame());
        assertEquals("minecraft:stone", style.background());
        assertEquals(new CropWindow(2500, 7500, 200), style.window());
        assertEquals(new Coloring(40, 0x123456, 50), style.coloring());
        assertEquals(PaintingStyle.Glow.IMAGE, style.glow());
        assertEquals(PaintingStyle.Alignment.CROP, style.alignment());
        for (String text : List.of("flat true", "flat false", "frame none", "background white", "tint red", "tint none", "glow off", "locked false")) {
            assertEquals(List.of("command.edited[1, 1]"), edit(console, text, painting), text);
        }
        assertFalse(painting.state.data().locked() || painting.state.style().hasFrame());
        assertEquals(alice.id, painting.state.data().owner());

        // 2. Invalid values
        PaintingState before = painting.state;
        for (String text : List.of("size 0", "size 1 2 3", "size 99999999999", "alignment left", "rotation 45", "mirror up", "offset 1", "offset 1 99999",
                "frame bedrock", "frame white", "background gold", "glow light", "glow", "flat yes", "two_sided", "filter x", "crop 50", "crop 101 5", "crop 50 50 99",
                "brightness 101", "brightness -1", "tint purpel", "opacity 9", "locked 1", "page 0", "page 17")) {
            assertEquals(List.of("! command.edit_usage." + text.split(" ")[0] + "[]"), edit(console, text, painting), text);
        }
        assertEquals(List.of("! command.edit_unknown[color]"), edit(console, "color red", painting));
        assertEquals(List.of("! command.hash_short[6]"), edit(console, "image abc", painting));
        assertEquals(List.of("! command.edit_none[]"), edit(console, "size 3"));
        assertEquals(before, painting.state);

        // 3. The same rules as in the menu
        Painting normal = new Painting();
        normal.state = normal.state.withArtwork(entry.artwork());
        assertEquals(List.of("! error.glowing_needed[]"), edit(console, "glow image", normal));
        assertEquals(List.of("! error.no_page[]"), edit(console, "page 2", normal));
        normal.addOther(0, 0, 15, 15);
        assertEquals(List.of("command.edited[1, 2]", "! error.no_space[]"), edit(console, "size 9", normal, painting));
        assertEquals(1, normal.state.style().width());

        // 4. Only with the permission
        Typist player = new Typist("Alice", 0, alice);
        assertEquals(List.of(), edit(player, "size 3", painting));
        assertEquals(0, server.commands().editPaintings(player, List.of(painting), "size 3"));
        assertFalse(ServerCommands.canEdit(player));

        // 5. Suggestions, hidden pictures are only suggested to moderators
        assertEquals(18, server.commands().suggestEdit(console, "").size());
        assertEquals(List.of("image"), server.commands().suggestEdit(console, "i"));
        assertEquals(2, server.commands().suggestEdit(console, "image ").size());
        assertEquals(List.of("minecraft:gold_block"), server.commands().suggestEdit(console, "frame minecraft:g"));
        assertEquals(List.of("red"), server.commands().suggestEdit(console, "tint r"));
        assertEquals(List.of(), server.commands().suggestEdit(console, "size "));
        assertEquals(List.of(), server.commands().suggestEdit(console, "nothing "));
    }

    /**
     * Use the command that changes paintings
     * @return the answers
     */
    private List<String> edit(Typist user, String text, Painting... targets) {
        user.answers.clear();
        int changed = server.commands().editPaintings(user, List.of(targets), text);
        // Command blocks only see the number
        String expected = "command.edited[" + changed + ", " + targets.length + "]";
        assertEquals(changed > 0, user.answers.contains(expected));
        return List.copyOf(user.answers);
    }

    /**
     * Show a certain image of a slideshow with the command
     */
    @Test
    void commandsTurnPages() {
        Player alice = new Player("Alice");
        Typist console = new Typist("Server", 2, null);
        List<Slide> slides = List.of(Slide.of(addPicture("a", alice, 1, false)), Slide.of(addPicture("b", alice, 2, false)), Slide.of(addPicture("c", alice, 3, false)));
        Painting painting = new Painting();
        painting.state = painting.state.withData(painting.state.data().withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, Slideshow.of(Slideshow.Mode.STILL, 20)));
        for (int page : new int[]{3, 1, 2}) {
            assertEquals(List.of("command.edited[1, 1]"), edit(console, "page " + page, painting));
            assertEquals(page - 1, painting.state.data().slideAt(painting.slides.position(), 0, 1));
            assertEquals(List.of("! error.unchanged[]"), edit(console, "page " + page, painting));
        }
        assertEquals(List.of("! error.no_page[]"), edit(console, "page 4", painting));

        // A redstone signal would change it right away
        painting.state = painting.state.withData(painting.state.data().withSlides(slides, Slideshow.of(Slideshow.Mode.SIGNAL, 20)));
        assertEquals(List.of("! error.page_signal[]"), edit(console, "page 3", painting));
    }

    /**
     * Find out who needs the space, and where an image hangs
     */
    @Test
    void commandsShowUsage() throws Exception {
        Player alice = new Player("Alice");
        Player bob = new Player("Bob");
        Typist console = new Typist("Server", 4, null);
        GalleryEntry small = bob.upload(Image.of(30, 30, 96), false).entry().orElseThrow();
        GalleryEntry large = alice.upload(Image.of(700, 700, 97), false).entry().orElseThrow();

        // 1. Everyone together, and the players with the most space first
        assertEquals(List.of("command.stats_total[2, 1.4, 10240]", "command.stats_rank[1, Alice, 1, 1.4]", "command.stats_rank[2, Bob, 1, 0.0]"), use(console, "stats"));
        alice.limits.put(QuotaLimit.MEGABYTES, 5);
        assertEquals(List.of("command.stats_player[Alice, 1, 1000, 1.4, 5]"), use(console, "stats alice"));
        players.remove(bob);
        assertEquals(List.of("command.stats_player[Bob, 1, 1000, 0.0, 1024]", "command.stats_offline[]"), use(console, "stats Bob"));
        assertEquals(List.of("! command.player_unknown[Nobody]"), use(console, "stats Nobody"));
        assertEquals(List.of("! command.unknown[stats]"), use(new Typist("Alice", 0, alice), "stats"));

        // 2. Presets are not a player
        addPreset("preset.png", Image.of(50, 50, 98).file);
        loadPresets(3);
        assertEquals("command.stats_presets[1, 0.0]", use(console, "stats").get(1));
        assertEquals(4, use(console, "stats").size());

        // 3. Each image of a slideshow counts, also if it is not in the gallery anymore
        PaintingData data = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW)
                .withSlides(List.of(Slide.of(large), Slide.of(small)), Slideshow.of(Slideshow.Mode.STILL, 20));
        hanging.add(new FoundPainting("minecraft:overworld", new GridPos(1, 2, 3), data.withOwner(alice.id, "Alice")));
        hanging.add(new FoundPainting("minecraft:the_nether", new GridPos(-1, 64, 0), data.withArtwork(Artwork.BLANK)));
        hanging.add(new FoundPainting("minecraft:the_nether", new GridPos(-5, 64, 0), PaintingData.DEFAULT.withPicture(small)));
        server.gallery().remove(small.id());
        String hash = small.artwork().hash().substring(0, 12);
        assertEquals(List.of("command.located[" + hash + ", 2]", "command.located_painting[minecraft:overworld, 1, 2, 3, Alice]",
                "command.located_unowned[minecraft:the_nether, -5, 64, 0]", "command.located_hint[]"), use(console, "locate " + hash));
        assertEquals(List.of("! command.hash_unknown[zzzzzzz]"), use(console, "locate zzzzzzz"));

        // 4. Too many of them would fill the whole chat
        for (int i = 0; i < 100; i++) {
            hanging.add(hanging.get(0));
        }
        List<String> answers = use(console, "locate " + large.artwork().hash());
        assertEquals("command.located[" + large.artwork().hash().substring(0, 12) + ", 101]", answers.get(0));
        assertTrue(answers.size() < 60 && answers.get(answers.size() - 2).startsWith("command.located_more["));
    }

    @Test
    void requestsAreLimited() {
        Player player = new Player("Mallory");
        Painting painting = new Painting();
        player.own(1, painting);
        PaintingState start = painting.state;
        int changes = 0;
        for (int i = 0; i < 1000; i++) {
            painting.state = start;
            player.say(new Packets.EditPainting(5, 1, painting.block, Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
            changes += painting.state == start ? 0 : 1;
        }
        assertEquals(30, changes);
        // Requests over the limit are not answered either
        assertEquals(30, player.received.size());
        player.received.clear();

        // Only the last one of many requests for a page is answered
        for (int i = 0; i < 1000; i++) {
            player.say(new Packets.GalleryRequest(GallerySearch.DEFAULT.withQuery("" + i), 0));
        }
        work();
        assertEquals(1, player.received.size());
        // A slider that is moved for a long time is no problem
        time += 10_000_000_000L;
        for (int i = 0; i < 200; i++) {
            painting.state = start;
            player.say(new Packets.EditPainting(5, 1, painting.block, Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
            assertEquals(2, painting.state.style().width());
            time += 100_000_000;
        }
    }

    @Test
    void invalidPacketsAreIgnored() {
        Player player = new Player("Evil\n[Server] Alice was made an operator");
        for (int i = 0; i < 100; i++) {
            // No number is this long, and there is too much data for the packets without one
            byte[] data = new byte[32];
            Arrays.fill(data, (byte) 0xFF);
            data[0] = (byte) i;
            assertThrows(IOException.class, () -> Protocol.decode(data, true));
            server.receive(player, data);
        }
        assertTrue(player.received.isEmpty());
    }
}
