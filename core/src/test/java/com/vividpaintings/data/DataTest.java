// `DataTest.java`: Tests that data survives saving and sending, and that forged or damaged data does no harm
package com.vividpaintings.data;

import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageLimits;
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
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Side;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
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

    private static final GridPos BLOCK = new GridPos(-30_000_000, 319, 7);

    private static final PaintingStyle STYLE = new PaintingStyle(7, 3, PaintingStyle.Alignment.CROP, 3, PaintingStyle.Mirroring.VERTICAL, -50, 5,
            "minecraft:gold_block", "minecraft:stone", PaintingStyle.Glow.LIGHT, true, true, PaintingStyle.Filter.SMOOTH,
            new CropWindow(2500, 7500, 340), new Coloring(70, 0x12AB00, 45));

    // Uses as many different values as possible
    private static final PaintingState STATE = new PaintingState(new PaintingData(ARTWORK, new UUID(5, 6), "Alex", "海 \"2\"", STYLE,
            EnumSet.allOf(PaintingData.Upgrade.class), new Slideshow(List.of(new Slide(new Artwork(Hash.of(new byte[3]), "", 30, 40, false), new UUID(7, 8), "Ari", "tree"),
            new Slide(ARTWORK, new UUID(5, 6), "Alex", "")), Slideshow.Mode.PULSE, 7, false, true), new UUID(1, 2), "Steve", true), Side.DOWN, Side.EAST);

    private static final GalleryEntry ENTRY = new GalleryEntry(new UUID(3, 4), ARTWORK, "日落 \"1\"", new UUID(5, 6), "Alex", true, true, 4, 3,
            List.of("landscape", "风景"), 1234567890123L, 5_000_000, 6000, Hash.of(new byte[4]));

    private static final ImageReport REPORT = new ImageReport(new UUID(7, 8), "Steve", "not \"nice\"", 1234567890123L);

    private static final BannedImage BANNED = new BannedImage(ARTWORK.hash(), "日落", new UUID(5, 6), "Alex", "Server", 1234567890123L, "0123456789abcdef");

    private static final List<Packets.Setting> SETTINGS = List.of(new Packets.Setting("maxImageSide", "512"), new Packets.Setting("reviewUploads", "true"));

    // A search where nothing has its default value
    private static final GallerySearch SEARCH = new GallerySearch("query", GallerySearch.Tab.FAVORITES, GallerySearch.Sort.UPLOADER, "风景");

    @Test
    void stateSurvivesSaving() throws Exception {
        assertEquals(STATE, PaintingState.load(STATE.save()));
        // JSON and NBT know fewer types than we do
        assertEquals(STATE, PaintingState.load(Json.read(Json.write(STATE.save()))));
        assertEquals(PaintingState.DEFAULT, PaintingState.load(new Tree()));
        assertEquals(DataFormat.VERSION, DataFormat.versionOf(STATE.save()));
        assertEquals(ENTRY, GalleryEntry.SCHEMA.load(Json.read(Json.write(GalleryEntry.SCHEMA.save(ENTRY)))));
        assertEquals(REPORT, ImageReport.SCHEMA.load(Json.read(Json.write(ImageReport.SCHEMA.save(REPORT)))));
        assertEquals(BANNED, BannedImage.SCHEMA.load(Json.read(Json.write(BannedImage.SCHEMA.save(BANNED)))));
    }

    /**
     * Values that were edited by hand are limited or replaced by their defaults
     */
    @Test
    void wrongValuesAreRepaired() {
        Tree style = new Tree().put("Width", 1000).put("Height", -5L).put("Frame", "no block").put("Glow", 7)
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

    /**
     * The same tag must always look the same, no matter who typed it
     */
    @Test
    void tagsAreCleaned() {
        assertEquals(List.of("风景", "pixel art", "a b"), GalleryEntry.parseTags(" 风景，Pixel Art、#风景;; a b# , \uFF03A B"));
        assertEquals(List.of(), GalleryEntry.parseTags(" ,, "));
        // Too long and too many
        assertEquals(List.of("x".repeat(GalleryEntry.MAX_TAG)), GalleryEntry.parseTags("X".repeat(100)));
        assertEquals(GalleryEntry.MAX_TAGS, GalleryEntry.parseTags("1,2,3,4,5,6,7,8,9,10").size());
        // A save from an earlier version
        Tree old = new Tree();
        GalleryEntry.SCHEMA.save(ENTRY).values().forEach((name, value) -> {
            if (!name.equals("Tags") && !name.equals("Pending") && !name.equals("Similar")) {
                old.put(name, value);
            }
        });
        assertEquals(ENTRY.withInfo("", 4, 3, List.of()).withPending(false).withSimilar(""), GalleryEntry.SCHEMA.load(old));
    }

    private static List<Packet> packetsToServer() {
        return List.of(new Packets.UploadStart(5, ARTWORK, "name", true, 3, 2, ENTRY.tags(), 100000, 500), new Packets.UploadCancel(),
                new Packets.FileRequest(ARTWORK.hash(), true), new Packets.DownloadAck(7), new Packets.GalleryRequest(SEARCH, 3),
                new Packets.GalleryEdit(new UUID(1, -1), Packets.GalleryEdit.Action.DELETE),
                new Packets.GalleryUpdate(new UUID(1, -1), "new name", 16, 1, ENTRY.tags()), new Packets.Favorite(new UUID(1, -1), true),
                new Packets.EditPainting(1, -5, BLOCK, Optional.of(new UUID(8, 9)), STYLE, false), new Packets.EditPainting(2, 5, BLOCK, Optional.empty(), STYLE, true),
                new Packets.AttackPainting(Integer.MAX_VALUE), new Packets.Report(Optional.of(new UUID(1, -1)), 0, "", "reason"),
                new Packets.Report(Optional.empty(), 5, ARTWORK.hash(), "原因"), new Packets.ReviewRequest(Packets.ReviewPage.Tab.REPORTED, 4),
                new Packets.Unban(ARTWORK.hash()), new Packets.ConfigRequest(), new Packets.ConfigChange(SETTINGS),
                new Packets.EditSlides(9, 5, List.of(new Packets.SlideChoice(ARTWORK.hash(), Optional.empty()),
                        new Packets.SlideChoice(ARTWORK.preview(), Optional.of(new UUID(8, 9)))), new Slideshow(Collections.emptyList(), Slideshow.Mode.SIGNAL, 72000, false, true)),
                new Packets.EditTags(Collections.nCopies(Packets.EditTags.MAX_ENTRIES, new UUID(-1, -1)), ENTRY.tags(), List.of("old")),
                new Packets.LockPainting(5), new Packets.MenuRequest(6), new Packets.WandMode(3, Wand.Mode.SCALE));
    }

    private static List<Packet> packetsToClient() {
        return List.of(new Packets.UploadProgress(5, 300), new Packets.UploadResult(5, Optional.of(ENTRY), ""),
                new Packets.UploadResult(5, Optional.empty(), "quota"), new Packets.FileGone(ARTWORK.preview()),
                new Packets.PaintingEdited(7, BLOCK, PaintingData.DEFAULT.withArtwork(ARTWORK).withStyle(STYLE)),
                new Packets.PaintingEdited(8, BLOCK, PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW)
                        .withSlides(Collections.nCopies(Slideshow.MAX_SLIDES, Slide.of(ENTRY)), Slideshow.of(Slideshow.Mode.STILL, 20))),
                new Packets.GalleryPage(List.of(ENTRY, ENTRY), List.of(ENTRY.id()), ENTRY.tags(), 1, 2, true, false, true, 7,
                        new ImageLimits(8192, 50_000_000, 1 << 26), new Quota(3, 5_000_000_000L, 200, 8192)),
                new Packets.OpenMenu(-7), new Packets.FileAvailable(ARTWORK.hash()), new Packets.ReportResult("no_reason"),
                new Packets.ReviewPage(Packets.ReviewPage.Tab.PENDING, 1, 3, 3, 4, true, Optional.of(ENTRY), Optional.of(BANNED), List.of(REPORT, REPORT), List.of()),
                new Packets.ReviewPage(Packets.ReviewPage.Tab.BANNED, 0, 1, 0, 0, false, Optional.empty(), Optional.empty(), List.of(), List.of(BANNED)),
                new Packets.OpenReview(), new Packets.ServerConfig(true, SETTINGS), new Packets.ServerConfig(false, List.of()),
                new Packets.TagsEdited(7, List.of("日落", "full")), new Packets.Rules(2), new Packets.WandModeSet(4));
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
        byte[] forged = Protocol.encode(new Packets.EditPainting(1, 1, BLOCK, Optional.empty(), tooBig, false));
        assertThrows(IOException.class, () -> Protocol.decode(forged, true));
    }

    @Test
    void damagedJsonIsReported() {
        for (String text : new String[]{"", "{", "[1]", "null", "{\"a\": }", "5"}) {
            assertThrows(IOException.class, () -> Json.read(text), text);
        }
    }
}
