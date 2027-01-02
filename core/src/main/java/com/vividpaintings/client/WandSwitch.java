// `WandSwitch.java`: Keeps the mode that the player chose for the wand until the server knows it
package com.vividpaintings.client;

import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Wand;

/**
 * The item in the hand gets the new mode right away, as the next turn of the mouse wheel starts from there.
 * But the server sends the item back after each change, and it still contains an older mode if the player was faster.
 * <br>The server answers after it has sent the item, so everything that arrives later is newer than the choice of the player
 */
public final class WandSwitch {
    // How long to wait for the answer before sending the mode again, in nanoseconds
    private static final long RETRY_TIME = 2_000_000_000L;

    private Wand.Mode chosen; // null if the server already knows it
    private boolean sent; // Whether `chosen` was sent
    private long sentAt;
    private int lastId; // The ID of the last request

    /**
     * Has to be called after the player chose a mode
     */
    public void choose(Wand.Mode mode) {
        chosen = mode;
        sent = false;
    }

    /**
     * Get what has to be sent to the server now, the wheel can be turned very fast, so this should be called once per tick
     * @param time The current time in nanoseconds
     * @return     the packet, null if there is nothing to send
     */
    public Packets.WandMode next(long time) {
        // The server ignores requests if there are too many, so it is necessary to try it again
        if (chosen == null || sent && time - sentAt < RETRY_TIME) return null;

        sent = true;
        sentAt = time;
        lastId++;
        return new Packets.WandMode(lastId, chosen);
    }

    /**
     * Handle the answer of the server
     */
    void answered(int id) {
        // The answers to older requests do not matter, and the player could have chosen another mode in the meantime
        if (sent && id == lastId) {
            chosen = null;
        }
    }

    /**
     * Has to be called if the player has something else in the hand now
     */
    public void forget() {
        chosen = null;
    }

    /**
     * Find out which mode the wand in the hand of the player should have
     * @param mode The one it has right now
     */
    public Wand.Mode correct(Wand.Mode mode) {
        return chosen == null ? mode : chosen;
    }
}
