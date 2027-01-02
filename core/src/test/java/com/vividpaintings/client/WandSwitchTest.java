// `WandSwitchTest.java`: Checks that the client and the server always agree about the mode of the wand
package com.vividpaintings.client;

import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Wand;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WandSwitchTest {
    // One second in nanoseconds
    private static final long SECOND = 1_000_000_000L;

    private final WandSwitch wand = new WandSwitch();

    /**
     * Items with an older mode arrive while the player already turns the wheel further
     */
    @Test
    void olderModesAreIgnored() {
        // 1. Nothing was chosen yet, so the item is right
        assertNull(wand.next(0));
        assertEquals(Wand.Mode.MOVE, wand.correct(Wand.Mode.MOVE));

        // 2. Only the last choice of a tick is sent, and only once
        wand.choose(Wand.Mode.ROTATE);
        wand.choose(Wand.Mode.MIRROR);
        Packets.WandMode first = wand.next(0);
        assertEquals(Wand.Mode.MIRROR, first.mode());
        assertNull(wand.next(SECOND));

        // 3. The player is faster than the answer
        wand.choose(Wand.Mode.FRAME);
        wand.answered(first.id());
        assertEquals(Wand.Mode.FRAME, wand.correct(Wand.Mode.MIRROR));
        Packets.WandMode second = wand.next(SECOND);
        assertEquals(Wand.Mode.FRAME, second.mode());
        wand.answered(first.id());
        assertEquals(Wand.Mode.FRAME, wand.correct(Wand.Mode.MIRROR));
    }

    /**
     * The server can replace the wand for any reason, even right after the player chose a mode
     */
    @Test
    void newerItemsAreAccepted() {
        wand.choose(Wand.Mode.EDIT);
        wand.answered(wand.next(0).id());
        assertEquals(Wand.Mode.SCALE, wand.correct(Wand.Mode.SCALE));

        // The same if the player has something else in the hand
        wand.choose(Wand.Mode.EDIT);
        wand.forget();
        assertNull(wand.next(0));
        assertEquals(Wand.Mode.SCALE, wand.correct(Wand.Mode.SCALE));
    }

    /**
     * The server does not answer if there were too many requests
     */
    @Test
    void modesAreSentAgain() {
        wand.choose(Wand.Mode.LOCK);
        Packets.WandMode first = wand.next(0);
        assertNull(wand.next(SECOND));
        Packets.WandMode second = wand.next(3 * SECOND);
        assertEquals(new Packets.WandMode(first.id() + 1, Wand.Mode.LOCK), second);
        assertEquals(Wand.Mode.LOCK, wand.correct(Wand.Mode.EDIT));

        wand.answered(second.id());
        assertNull(wand.next(10 * SECOND));
    }
}
