// `PaintingDataTest.java`: Tests owners, upgrades and everything that happens when a painting becomes an item or is copied
package com.vividpaintings.painting;

import com.vividpaintings.data.ByteReader;
import com.vividpaintings.data.ByteWriter;
import com.vividpaintings.data.Tree;
import com.vividpaintings.image.Hash;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintingDataTest {
    private static final Artwork IMAGE = new Artwork(Hash.of(new byte[1]), "", 300, 200, false);

    private static final PaintingStyle STYLE = PaintingStyle.DEFAULT.withSize(3, 2).withOffset(5, -3).withGlow(PaintingStyle.Glow.IMAGE);

    private static final PaintingData PLACED = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.GLOWING)
            .withPicture(new GalleryEntry(new UUID(7, 8), IMAGE, "name", new UUID(5, 6), "Carol", false, false, 1, 1, Collections.emptyList(), 0, 1, 0, ""))
            .withStyle(STYLE).withOwner(new UUID(1, 2), "Alice\n");

    /**
     * There must be no way to let a painting glow without the upgrade
     */
    @Test
    void glowingNeedsTheUpgrade() {
        for (PaintingStyle.Glow glow : PaintingStyle.Glow.values()) {
            assertEquals(PaintingStyle.Glow.OFF, PaintingData.DEFAULT.withStyle(STYLE.withGlow(glow)).style().glow());
        }
        assertEquals(PaintingStyle.Glow.IMAGE, PLACED.style().glow());
        // Copying to a painting with another upgrade
        PaintingData sturdy = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.STURDY);
        assertEquals(PaintingStyle.Glow.OFF, sturdy.withContentOf(PLACED).style().glow());
        // A save that was changed by hand
        Tree forged = new Tree();
        PLACED.save().values().forEach((name, value) -> {
            if (!name.equals("Upgrades")) {
                forged.put(name, value);
            }
        });
        assertEquals(PaintingStyle.Glow.OFF, PaintingData.load(forged).style().glow());
        assertEquals(IMAGE, PaintingData.load(forged).artwork());
    }

    @Test
    void itemsForgetOwnerAndPosition() {
        PaintingData full = PLACED.asItem(true);
        assertEquals(PaintingData.NOBODY, full.owner());
        assertEquals("", full.ownerName());
        assertEquals(IMAGE, full.artwork());
        assertEquals(STYLE.withOffset(0, 0), full.style());
        assertEquals(PLACED.upgrades(), full.upgrades());
        // Otherwise the image could not be muted after it was broken and placed again
        assertEquals(new UUID(5, 6), full.uploader());
        assertEquals("Carol", full.uploaderName());

        PaintingData broken = PLACED.asItem(false);
        assertEquals(PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.GLOWING), broken);
        // Items can only be stacked if they are equal
        PaintingData blank = PaintingData.DEFAULT.withOwner(new UUID(1, 2), "Alice").asItem(true);
        assertEquals(PaintingData.DEFAULT, blank);
        assertEquals(PaintingData.DEFAULT, PaintingData.load(blank.save()));
        assertEquals(PaintingData.DEFAULT.hashCode(), PaintingData.load(blank.save()).hashCode());
    }

    @Test
    void copiesKeepTheirOwnUpgradesAndPosition() {
        PaintingData target = PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.STURDY).withUpgrade(PaintingData.Upgrade.GLOWING)
                .withStyle(PaintingStyle.DEFAULT.withOffset(1, 2)).withOwner(new UUID(3, 4), "Bob");
        PaintingData copy = target.withContentOf(PLACED);
        assertEquals(IMAGE, copy.artwork());
        assertEquals(STYLE.withOffset(1, 2), copy.style());
        assertEquals(target.upgrades(), copy.upgrades());
        assertEquals("Bob", copy.ownerName());
        assertEquals("Carol", copy.uploaderName());
        // Nobody knows who uploaded an image that was set without the gallery
        assertEquals(PaintingData.NOBODY, copy.withArtwork(Artwork.BLANK).uploader());
        assertEquals("Alice", PLACED.ownerName());
    }

    /**
     * Only the look is copied, and it has to fit to the own image
     */
    @Test
    void looksCanBeCopiedAlone() {
        PaintingStyle look = STYLE.withSize(6, 4).withRotation(2).withBackground("minecraft:stone").withColoring(Coloring.DEFAULT.withTint(0xFF0000));
        PaintingData source = PLACED.withStyle(look).withLocked(true);
        PaintingData target = PaintingData.DEFAULT.withStyle(PaintingStyle.DEFAULT.withOffset(1, 2)).withOwner(new UUID(3, 4), "Bob");

        // 1. An image with the same shape gets the same size
        Artwork larger = new Artwork(Hash.of(new byte[2]), "", 600, 400, false);
        PaintingData copy = target.withArtwork(larger).withStyleOf(source);
        assertEquals(larger, copy.artwork());
        assertEquals(look.withOffset(1, 2).withGlow(PaintingStyle.Glow.OFF), copy.style());
        assertEquals("Bob", copy.ownerName());
        assertFalse(copy.locked());

        // 2. Otherwise only the longer side is the same
        Artwork high = new Artwork(Hash.of(new byte[3]), "", 100, 300, false);
        copy = target.withArtwork(high).withStyleOf(source);
        assertEquals(2, copy.style().width());
        assertEquals(6, copy.style().height());
        assertEquals(look.coloring(), copy.style().coloring());

        // 3. The shape does not matter for other alignments and for blank paintings
        PaintingData stretched = source.withStyle(look.withAlignment(PaintingStyle.Alignment.STRETCH));
        assertEquals(6, target.withArtwork(high).withStyleOf(stretched).style().width());
        assertEquals(4, target.withStyleOf(source).style().height());
    }

    /**
     * A lock belongs to the painting on the wall, items and copies do not have it
     */
    @Test
    void locksStayOnTheWall() {
        PaintingData locked = PLACED.withLocked(true);
        assertFalse(PLACED.locked());
        assertTrue(locked.withStyle(PaintingStyle.DEFAULT).locked());
        assertTrue(locked.withUpgrade(PaintingData.Upgrade.STURDY).withOwner(new UUID(3, 4), "Bob").locked());
        assertTrue(locked.withContentOf(PaintingData.DEFAULT).locked());
        assertFalse(PaintingData.DEFAULT.withContentOf(locked).locked());
        assertFalse(locked.asItem(true).locked());
        assertFalse(locked.asItem(false).locked());
        assertEquals(PLACED.asItem(true), locked.asItem(true));
    }

    @Test
    void upgradesCanBeCombined() {
        PaintingData data = PaintingData.DEFAULT;
        for (PaintingData.Upgrade upgrade : PaintingData.Upgrade.values()) {
            assertFalse(data.has(upgrade));
            data = data.withUpgrade(upgrade).withUpgrade(upgrade);
            assertTrue(data.has(upgrade));
        }
        assertEquals(EnumSet.allOf(PaintingData.Upgrade.class), data.upgrades());
    }

    @Test
    void wandsGoThroughAllModes() throws Exception {
        // 1. All modes, then it starts again
        Set<Wand.Mode> modes = new HashSet<>();
        Wand wand = Wand.DEFAULT;
        for (int i = 0; i < Wand.Mode.values().length; i++) {
            modes.add(wand.mode());
            // Blocks are only chosen where they are needed
            assertEquals(wand.mode().needsBlock(), wand.withBlock("minecraft:stone") != wand);
            // And back again
            assertEquals(wand.mode(), wand.mode().next(1).next(-1));
            wand = wand.withMode(wand.mode().next(1));
        }
        assertEquals(10, modes.size());
        assertEquals(Wand.Mode.values().length, modes.size());
        assertEquals(Wand.DEFAULT, wand);

        // 2. Forget the painting
        Wand copied = wand.withCopied(PLACED.asItem(true));
        assertTrue(copied.hasCopied());
        assertEquals(wand, copied.usedInAir());
        assertSame(wand, wand.usedInAir());

        // 3. Everything is saved
        Wand full = copied;
        while (full.mode() != Wand.Mode.BACKGROUND) {
            full = full.withMode(full.mode().next(1)).withBlock("mod:some_block");
        }
        assertEquals("mod:some_block", full.frame());
        assertEquals("mod:some_block", full.background());
        assertEquals(full, Wand.load(full.save()));
        ByteWriter out = new ByteWriter();
        Wand.SCHEMA.write(out, full);
        ByteReader in = new ByteReader(out.toBytes());
        assertEquals(full, Wand.SCHEMA.read(in));
        in.finish();

        // 4. The backgrounds that are no blocks
        for (String expected : new String[]{PaintingStyle.TRANSPARENT, PaintingStyle.WHITE, PaintingStyle.BLACK, PaintingStyle.TRANSPARENT}) {
            full = full.usedInAir();
            assertEquals(expected, full.background());
        }
        assertSame(full, full.withBlock("not a block"));
    }
}
