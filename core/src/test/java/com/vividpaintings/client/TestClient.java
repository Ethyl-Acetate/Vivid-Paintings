// `TestClient.java`: A client without Minecraft that is connected to a real server of this mod, used by several tests
package com.vividpaintings.client;

import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.TestHost;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.server.PaintingServer;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.ServerPlatform;
import com.vividpaintings.server.User;
import com.vividpaintings.server.WorldPainting;

import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;

public final class TestClient implements ClientPlatform {
    private final UUID id = new UUID(1, 2);
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final Path directory;
    private final PaintingServer server;
    private final TestHost host;
    private final Set<Permission> forbidden = EnumSet.noneOf(Permission.class);
    private final Queue<byte[]> lateResults = new ConcurrentLinkedQueue<>(); // Results of uploads that are still on their way
    private boolean delayed;
    private int level; // The permission level of the player
    private Connection connection = Connection.CONNECTED;
    private Menu menu;
    private long time;

    /**
     * A painting that shows nothing yet
     */
    public record Painting(PaintingState state) implements ClientPainting {
        /**
         * Constructor
         * <br>Hangs up a painting with the given image
         */
        public Painting(Artwork artwork) {
            this(PaintingState.DEFAULT.withArtwork(artwork));
        }

        /**
         * All tests only use one painting
         */
        @Override
        public int entityId() {
            return 1;
        }

        /**
         * The painting never disappears
         */
        @Override
        public boolean isGone() {
            return false;
        }

        /**
         * The position does not matter
         */
        @Override
        public GridPos block() {
            return new GridPos(0, 0, 0);
        }

        /**
         * There are no blocks in front of it
         */
        @Override
        public Obstruction obstruction() {
            return Obstruction.NONE;
        }
    }

    /**
     * Constructor
     * <br>Starts the server and connects to it
     * @param directory The folder for everything that is saved
     * @param width     The size of the screen in units of the menu
     */
    public TestClient(Path directory, int width, int height) {
        this.directory = directory;
        this.host = new TestHost(this, width, height);
        this.server = new PaintingServer(new ServerPlatform() {
            /**
             * Get the temporary folder of the server
             */
            @Override
            public Path directory() {
                return directory.resolve("server");
            }

            /**
             * Run a task of the server together with the tasks of the client
             */
            @Override
            public void execute(Runnable task) {
                tasks.add(task);
            }

            /**
             * Get the only player
             */
            @Override
            public Collection<? extends User> users() {
                return Collections.singletonList(user);
            }

            /**
             * Get the time, the tests can change it
             */
            @Override
            public long nanoTime() {
                return time;
            }
        });
        PaintingClient.start(this);
    }

    // The player on the server side
    private final User user = new User() {
        /**
         * Get the ID of the player
         */
        @Override
        public UUID id() {
            return id;
        }

        /**
         * Get the name of the player
         */
        @Override
        public String name() {
            return "Alice";
        }

        /**
         * The player is no operator at first, and a test can forbid even more
         */
        @Override
        public boolean hasPermission(Permission permission) {
            return permission.level() <= level && !forbidden.contains(permission);
        }

        /**
         * The player is a guest on the server, so all limits apply
         */
        @Override
        public boolean isLocal() {
            return false;
        }

        /**
         * Send a packet from the server to the client
         */
        @Override
        public void send(byte[] packet) {
            if (delayed && isResult(packet)) {
                lateResults.add(packet);
                return;
            }
            // Answer later, like over a real network
            tasks.add(() -> PaintingClient.receive(packet));
        }

        /**
         * Nothing happens, the tests only check what the client shows
         */
        @Override
        public void showError(String error, Object... arguments) {
        }

        /**
         * Nothing happens, the tests only check what the client shows
         */
        @Override
        public void showMessage(String message, Object... arguments) {
        }

        /**
         * The player sees all images
         */
        @Override
        public boolean sees(String file) {
            return true;
        }

        /**
         * There are no paintings in the world
         */
        @Override
        public WorldPainting findPainting(int entity) {
            return null;
        }
    };

    public PaintingServer server() {
        return server;
    }

    public TestHost host() {
        return host;
    }

    /**
     * Helper to check whether a packet contains the result of an upload
     */
    private static boolean isResult(byte[] packet) {
        try {
            return Protocol.decode(packet, false) instanceof Packets.UploadResult;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Simulate a slow network for the results of uploads
     * @param value true to keep them back, false to let all of them arrive
     */
    public void delayResults(boolean value) {
        delayed = value;
        while (!value && !lateResults.isEmpty()) {
            byte[] packet = lateResults.remove();
            tasks.add(() -> PaintingClient.receive(packet));
        }
    }

    /**
     * Take a permission away from the player
     */
    public void forbid(Permission permission) {
        forbidden.add(permission);
    }

    /**
     * Make the player an operator, or a normal player again
     */
    public void setLevel(int value) {
        level = value;
    }

    /**
     * Pretend to be somewhere else, packets still arrive
     */
    public void setConnection(Connection value) {
        connection = value;
    }

    /**
     * Get the kind of server the player is on, a test can change it
     */
    @Override
    public Connection connection() {
        return connection;
    }

    /**
     * Leave the world and stop the server
     */
    public void close() {
        PaintingClient.disconnected();
        work();
        server.close();
        PaintingClient.start(null);
    }

    /**
     * Let everything work until something happens
     */
    public void waitFor(BooleanSupplier condition) {
        long end = System.nanoTime() + 30_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("Nothing happened");
            work();
        }
    }

    /**
     * Simulate a single tick of client and server
     */
    public void work() {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
        time += 50_000_000;
        server.tick();
        if (menu != null) {
            menu.tick();
        }
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Get the temporary folder of the client
     */
    @Override
    public Path gameDirectory() {
        return directory.resolve("game");
    }

    /**
     * Get the name of the folder for cached images
     */
    @Override
    public String serverAddress() {
        return "test";
    }

    /**
     * Get the ID of the player
     */
    @Override
    public UUID playerId() {
        return id;
    }

    /**
     * Run a task later, as the game would do it
     */
    @Override
    public void execute(Runnable task) {
        tasks.add(task);
    }

    /**
     * A frame ends with the next tick
     */
    @Override
    public void afterFrame(Runnable task) {
        tasks.add(task);
    }

    /**
     * Send a packet from the client to the server
     */
    @Override
    public void send(byte[] packet) {
        byte[] copy = packet.clone();
        tasks.add(() -> server.receive(user, copy));
    }

    /**
     * There is no graphics card in a test, so all pixels are ignored
     */
    @Override
    public AtlasTexture createTexture(int index, int size) {
        return new AtlasTexture() {
            /**
             * Nothing happens
             */
            @Override
            public void upload(int textureLevel, int x, int y, int width, int height, IntBuffer pixels) {
            }

            /**
             * Nothing happens
             */
            @Override
            public void delete() {
            }
        };
    }

    /**
     * There are no paintings in the world
     */
    @Override
    public ClientPainting findPainting(int entity) {
        return null;
    }

    /**
     * Show a menu on the screen of the test
     */
    @Override
    public void open(Menu newMenu) {
        Menu previous = menu;
        menu = newMenu;
        if (previous != null) {
            previous.closed();
        }
        host.rebuild();
    }

    /**
     * Get the open menu
     */
    @Override
    public Menu menu() {
        return menu;
    }

    /**
     * There are no blocks to choose from
     */
    @Override
    public List<String> blocks() {
        return Collections.emptyList();
    }

    /**
     * Use the ID as the name
     */
    @Override
    public Text blockName(String block) {
        return Text.literal(block);
    }

    /**
     * Texts are not translated, so the tests can search for their keys
     */
    @Override
    public String translate(Text text) {
        return text.value();
    }
}
