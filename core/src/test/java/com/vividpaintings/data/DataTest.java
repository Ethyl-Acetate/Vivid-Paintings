// `DataTest.java`: Tests that data survives saving and sending, and that forged or damaged data does no harm
package com.vividpaintings.data;

import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataTest {
    private static final Artwork ARTWORK = new Artwork(Hash.of(new byte[1]), Hash.of(new byte[2]), 4000, 3000, true);

    private static final PaintingStyle STYLE = new PaintingStyle(7, 3, PaintingStyle.Alignment.CROP, 3, PaintingStyle.Mirroring.VERTICAL, -200, 5,
            "minecraft:gold_block", "minecraft:stone", PaintingStyle.Glow.LIGHT, true, true, PaintingStyle.Filter.SMOOTH);

    private static final PaintingState STATE = new PaintingState(new PaintingData(ARTWORK, STYLE,
            EnumSet.of(PaintingData.Upgrade.STURDY, PaintingData.Upgrade.SLIDESHOW), new UUID(1, 2), "Steve"), Side.DOWN, Side.EAST);

    private static final GalleryEntry ENTRY = new GalleryEntry(new UUID(3, 4), ARTWORK, "日落 \"1\"", new UUID(5, 6), "Alex", true, 4, 3,
            1234567890123L, 5_000_000, 6000);

    @Test
    void stateSurvivesSaving() throws Exception {
        assertEquals(STATE, PaintingState.load(STATE.save()));
        // JSON and NBT know fewer types than we do
        assertEquals(STATE, PaintingState.load(Json.read(Json.write(STATE.save()))));
        assertEquals(PaintingState.DEFAULT, PaintingState.load(new Tree()));
        assertEquals(DataFormat.VERSION, DataFormat.versionOf(STATE.save()));
        assertEquals(ENTRY, GalleryEntry.SCHEMA.load(Json.read(Json.write(GalleryEntry.SCHEMA.save(ENTRY)))));
    }

    /**
     * Values that were edited by hand are limited or replaced by their defaults
     */
    @Test
    void wrongValuesAreRepaired() {
        Tree style = new Tree().put("Width", 1000).put("Height", -5L).put("Frame", "minecraft:tnt").put("Glow", 7)
                .put("Background", "a b").put("Flat", (byte) 1).put("Filter", "SHARP").put("OffsetX", "5");
        PaintingStyle loaded = PaintingStyle.SCHEMA.load(style);
        assertEquals(PaintingStyle.DEFAULT.withSize(PaintingStyle.MAX_SIZE, 1).withFrame("").withFlat(true), loaded);

        // Without a preview a big image can not be shown, a hash must never be something else
        assertEquals(Artwork.BLANK, Artwork.SCHEMA.load(new Tree().put("Hash", ARTWORK.hash()).put("Width", 4000).put("Height", 10)));
        assertEquals(Artwork.BLANK, Artwork.SCHEMA.load(new Tree().put("Hash", "../../secret").put("Width", 10).put("Height", 10)));
        assertNull(GalleryEntry.SCHEMA.load(new Tree().put("Name", "no ID")));
        assertEquals(PaintingState.DEFAULT, PaintingState.load(new Tree().put("Data", List.of(1)).put("Facing", "sideways").put("Top", "up")));
    }

    @Test
    void namesAreCleaned() {
        assertEquals("a[Server] fake", Names.clean("a\n[Server] fake\r\u0000\u0085\u2028", 100));
        assertEquals("red", Names.clean("\u00A7cred".replace("c", ""), 100));
        assertEquals("txt.exe", Names.clean(" txt\u202E.exe ", 100));
        assertEquals("日", Names.clean("日本", 1));
        // Never leave half a character
        assertEquals("a", Names.clean("a\uD83D\uDE00", 2));
        assertEquals("\uD83D\uDE00", Names.clean("\uD83D\uDE00", 2));
    }

    private static List<Packet> packetsToServer() {
        return List.of(new Packets.UploadStart(5, ARTWORK, "name", true, 3, 2, 100000, 500), new Packets.UploadCancel(),
                new Packets.FileRequest(ARTWORK.hash(), true), new Packets.DownloadAck(7), new Packets.GalleryRequest("query", true, 3),
                new Packets.GalleryEdit(new UUID(1, -1), Packets.GalleryEdit.Action.DELETE),
                new Packets.EditPainting(-5, Optional.of(new UUID(8, 9)), STYLE), new Packets.EditPainting(5, Optional.empty(), STYLE),
                new Packets.AttackPainting(Integer.MAX_VALUE));
    }

    private static List<Packet> packetsToClient() {
        return List.of(new Packets.UploadProgress(5, 300), new Packets.UploadResult(5, Optional.of(ENTRY), ""),
                new Packets.UploadResult(5, Optional.empty(), "quota"), new Packets.FileGone(ARTWORK.preview()),
                new Packets.GalleryPage(List.of(ENTRY, ENTRY), 1, 2, true, false, new ImageLimits(8192, 50_000_000, 1 << 26)));
    }

    @Test
    void packetsSurviveSending() throws Exception {
        for (Packet packet : packetsToServer()) {
            assertEquals(packet, Protocol.decode(Protocol.encode(packet), true));
        }
        for (Packet packet : packetsToClient()) {
            assertEquals(packet, Protocol.decode(Protocol.encode(packet), false));
        }

        // Packets to the server must not be larger than 32 KB
        byte[] chunk = Protocol.encode(new Packets.UploadChunk(new byte[Packets.CHUNK]));
        assertTrue(chunk.length < 32767);
        assertArrayEquals(new byte[Packets.CHUNK], ((Packets.UploadChunk) Protocol.decode(chunk, true)).data());
    }

    /**
     * Forged packets must lead to an `IOException` and nothing else, otherwise they could crash the server
     */
    @Test
    void forgedPacketsAreRejected() throws Exception {
        Random random = new Random(3);
        for (Packet packet : packetsToServer()) {
            byte[] valid = Protocol.encode(packet);
            assertThrows(IOException.class, () -> Protocol.decode(Arrays.copyOf(valid, valid.length + 1), true));
            for (int i = 0; i < 2000; i++) {
                byte[] forged = Arrays.copyOf(valid, random.nextInt(valid.length + 1));
                for (int j = 0; j < 3 && forged.length > 0; j++) {
                    forged[random.nextInt(forged.length)] = (byte) random.nextInt();
                }
                try {
                    Protocol.decode(forged, true);
                } catch (IOException e) {
                    // This is fine
                }
            }
        }
        assertThrows(IOException.class, () -> Protocol.decode(new byte[0], true));
        // Claims to have 2 GB of data
        assertThrows(IOException.class, () -> Protocol.decode(new byte[]{1, -1, -1, -1, -1, 7}, true));
        PaintingStyle tooBig = STYLE.withSize(1000, 1);
        byte[] forged = Protocol.encode(new Packets.EditPainting(1, Optional.empty(), tooBig));
        assertThrows(IOException.class, () -> Protocol.decode(forged, true));
    }

    @Test
    void damagedJsonIsReported() {
        for (String text : new String[]{"", "{", "[1]", "null", "{\"a\": }", "5"}) {
            assertThrows(IOException.class, () -> Json.read(text), text);
        }
    }

    /**
     * The same numbers that Minecraft used before this was moved to our own code
     */
    @Test
    void shapeIsCorrect() {
        // Two blocks wide and three high, on the north side of a block, so the right side is in the west
        PaintingState wall = PaintingState.DEFAULT.withStyle(PaintingStyle.DEFAULT.withSize(2, 3));
        assertEquals(Side.WEST, wall.right());
        PaintingShape shape = PaintingShape.of(wall, 10, 64, -5);
        assertEquals(9, shape.minX(), 1e-9);
        assertEquals(11, shape.maxX(), 1e-9);
        assertEquals(63, shape.minY(), 1e-9);
        assertEquals(66, shape.maxY(), 1e-9);
        assertEquals(-4, shape.maxZ(), 1e-9);
        assertEquals(-4 - PaintingShape.THICKNESS, shape.minZ(), 1e-9);
        assertTrue(shape.isInReach(10, 65, -8, 5));

        // On the floor with its top pointing to the east
        PaintingShape floor = PaintingShape.of(wall.withDirection(Side.UP, Side.EAST), 0, 0, 0);
        assertEquals(0, floor.minY(), 1e-9);
        assertEquals(3, floor.maxX() - floor.minX(), 1e-9);
        assertEquals(2, floor.maxZ() - floor.minZ(), 1e-9);
    }
}
