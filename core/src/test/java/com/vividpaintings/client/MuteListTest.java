// `MuteListTest.java`: Tests which images are hidden, and that the list survives a restart
package com.vividpaintings.client;

import com.vividpaintings.image.Hash;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.PaintingData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MuteListTest {
    // Two different images
    private static final Artwork FIRST = new Artwork(Hash.of(new byte[1]), "", 300, 200, false);

    // The other image
    private static final Artwork SECOND = new Artwork(Hash.of(new byte[2]), "", 300, 200, false);

    // The player of this client
    private static final UUID ME = new UUID(1, 2);

    // Somebody else
    private static final UUID BOB = new UUID(3, 4);

    // Another player
    private static final UUID CAROL = new UUID(5, 6);

    @TempDir
    Path directory;

    /**
     * Use a platform that only knows who the player is
     */
    @BeforeEach
    void start() {
        PaintingClient.start((ClientPlatform) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ClientPlatform.class},
                (proxy, method, arguments) -> method.getName().equals("playerId") ? ME : null));
    }

    /**
     * Forget the platform after each test
     */
    @AfterEach
    void stop() {
        PaintingClient.start(null);
    }

    /**
     * Single images and uploaders can be muted, and the list survives a restart
     */
    @Test
    void imagesAndUploadersAreMuted() {
        Path path = directory.resolve("config").resolve("muted.json");
        MuteList list = new MuteList(path);
        assertFalse(list.isMuted(FIRST, BOB));

        // 1. A single image, no matter who uploaded it
        list.setImage(FIRST.hash(), "first", true);
        assertTrue(list.isMuted(FIRST, BOB));
        assertTrue(list.isMuted(FIRST, ME));
        assertFalse(list.isMuted(SECOND, BOB));

        // 2. Everything from one player
        list.setUploader(BOB, "Bob", true);
        assertTrue(list.isMuted(SECOND, BOB));
        assertFalse(list.isMuted(SECOND, CAROL));

        // 3. Still there after a restart
        list = new MuteList(path);
        assertEquals(List.of(new MuteList.Image(FIRST.hash(), "first")), list.images());
        assertEquals(List.of(new MuteList.Uploader(BOB, "Bob")), list.uploaders());
        list.setImage(FIRST.hash(), "", false);
        list.setUploader(BOB, "", false);
        assertFalse(new MuteList(path).isMuted(FIRST, BOB));
    }

    /**
     * The modes mute more than the list, but own images stay visible unless everything is muted
     */
    @Test
    void modesMuteMore() {
        MuteList list = new MuteList(null);
        list.setMode(MuteList.Mode.OTHERS);
        assertTrue(list.isMuted(FIRST, BOB));
        // Nobody knows who uploaded it, it could be anyone
        assertTrue(list.isMuted(FIRST, PaintingData.NOBODY));
        assertFalse(list.isMuted(FIRST, ME));
        list.setImage(FIRST.hash(), "", true);
        assertTrue(list.isMuted(FIRST, ME));

        list.setMode(MuteList.Mode.ALL);
        assertTrue(list.isMuted(SECOND, ME));
        // There is nothing to hide on a blank painting
        assertFalse(list.isMuted(Artwork.BLANK, PaintingData.NOBODY));
    }

    /**
     * A damaged file must not be overwritten
     */
    @Test
    void damagedListsAreKept() throws Exception {
        Path path = directory.resolve("muted.json");
        Files.write(path, "{\"Format\": 1, \"Mode\": \"all\", \"Images\": [{\"Image\": \"no hash\"}, 5]}".getBytes());
        MuteList list = new MuteList(path);
        assertEquals(MuteList.Mode.ALL, list.mode());
        assertTrue(list.images().isEmpty());

        Files.write(path, new byte[]{'{'});
        assertEquals(MuteList.Mode.LISTED, new MuteList(path).mode());
        assertTrue(Files.exists(directory.resolve("muted.json.damaged")));
    }
}
