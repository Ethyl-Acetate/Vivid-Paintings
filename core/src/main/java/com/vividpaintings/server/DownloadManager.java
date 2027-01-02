// `DownloadManager.java`: Sends images to players without blocking the server or using up its bandwidth
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.GalleryEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class DownloadManager {
    // Number of requests a player can have waiting, honest clients never get close to it
    private static final int MAX_WAITING = 256;

    // Requests of a player that are looked at per tick, as searching for paintings in the world takes time
    private static final int MAX_STARTS = 10;

    // Bytes read from the disk at once
    private static final int BLOCK = 16 * Packets.CHUNK;

    // The player of a singleplayer world has no network in between, so allow much more
    private static final int LOCAL_WINDOW = 16 * Packets.WINDOW;

    private static final int TICKS_PER_SECOND = 20;

    private final PaintingServer owner;
    private final ImageStore store;
    private final Gallery gallery;
    private final Map<UUID, Connection> connections = new HashMap<>();

    /**
     * Everything that is sent to one player
     */
    private static final class Connection {
        private User user;
        private final Deque<Transfer> previews = new ArrayDeque<>();
        private final Deque<Transfer> originals = new ArrayDeque<>();
        private int unconfirmed; // Bytes on their way
        private double budget; // Bytes that may be sent now
        private int starts; // Requests that were looked at in this tick
    }

    /**
     * One file that is sent
     */
    private static final class Transfer {
        private final String file;
        private int total; // The size of the file, 0 until it was checked that the player may see it
        private CompletableFuture<byte[]> block; // The part that is being sent
        private CompletableFuture<byte[]> next; // The part behind it, already read to avoid waiting for the disk
        private int blockStart;
        private int sent;

        private Transfer(String file) {
            this.file = file;
        }
    }

    DownloadManager(PaintingServer owner, ImageStore store, Gallery gallery) {
        this.owner = owner;
        this.store = store;
        this.gallery = gallery;
    }

    /**
     * Handle the request for a file
     */
    void request(User user, String file) {
        Connection connection = connections.computeIfAbsent(user.id(), id -> new Connection());
        connection.user = user;

        // Previews go first, as they are small and shown immediately
        List<GalleryEntry> entries = gallery.usersOf(file);
        boolean big = !entries.isEmpty() && entries.get(0).artwork().hasPreview() && entries.get(0).artwork().hash().equals(file);
        Deque<Transfer> queue = big ? connection.originals : connection.previews;
        // Ignore repeated requests
        if (queue.size() >= MAX_WAITING || queue.stream().anyMatch(transfer -> transfer.file.equals(file))) return;
        queue.add(new Transfer(file));
    }

    /**
     * Handle the confirmation that data arrived
     */
    void acknowledge(User user, int bytes) {
        Connection connection = connections.get(user.id());
        if (connection != null) {
            connection.unconfirmed = Math.max(0, connection.unconfirmed - bytes);
        }
    }

    void cancel(UUID user) {
        connections.remove(user);
    }

    /**
     * Stop sending a file to a player, as they are not allowed to see it anymore
     */
    void cancel(UUID user, String file) {
        Connection connection = connections.get(user);
        if (connection != null) {
            connection.previews.removeIf(transfer -> transfer.file.equals(file));
            connection.originals.removeIf(transfer -> transfer.file.equals(file));
        }
    }

    /**
     * Send as much as allowed to every player
     */
    void tick() {
        if (connections.isEmpty()) return;

        double perPlayer = Config.server().megabytesPerSecondPerPlayer * 1024 * 1024 / TICKS_PER_SECOND;
        double total = Config.server().megabytesPerSecondTotal * 1024 * 1024 / TICKS_PER_SECOND;

        // Start with a different player each time, so nobody is always last when the total limit is reached
        List<Connection> order = new ArrayList<>(connections.values());
        Collections.shuffle(order);
        for (Connection connection : order) {
            boolean local = connection.user.isLocal();
            // Unused budget is kept for a moment, so slow limits below one packet per tick work too
            connection.budget = local ? LOCAL_WINDOW : Math.min(connection.budget + perPlayer, perPlayer + Packets.CHUNK);
            connection.starts = 0;
            int window = local ? LOCAL_WINDOW : Packets.WINDOW;

            while (connection.budget >= Packets.CHUNK && connection.unconfirmed < window && (local || total > 0)) {
                int bytes = sendNext(connection);
                if (bytes == 0) break;
                connection.budget -= bytes;
                connection.unconfirmed += bytes;
                if (!local) {
                    total -= bytes;
                }
            }
        }
    }

    /**
     * A helper function to send one packet
     * @return the number of bytes sent, 0 if nothing is ready
     */
    private int sendNext(Connection connection) {
        while (true) {
            Deque<Transfer> queue = connection.previews.isEmpty() ? connection.originals : connection.previews;
            Transfer transfer = queue.peek();
            if (transfer == null) return 0;

            // 1. Check whether the player may see it
            if (transfer.total == 0) {
                if (connection.starts >= MAX_STARTS) return 0;
                connection.starts++;
                if (owner.canSee(connection.user, transfer.file)) {
                    transfer.total = gallery.usersOf(transfer.file).get(0).sizeOf(transfer.file);
                }
            }
            if (transfer.total == 0) {
                queue.remove();
                sendGone(connection.user, transfer.file);
                continue;
            }

            // 2. Read the current part, and the next one ahead of time
            int total = transfer.total;
            if (transfer.block == null) {
                transfer.block = read(transfer, 0);
            }
            if (transfer.next == null && transfer.blockStart + BLOCK < total) {
                transfer.next = read(transfer, transfer.blockStart + BLOCK);
            }
            if (!transfer.block.isDone()) return 0;

            byte[] block = transfer.block.join();
            if (block == null) {
                // The file was deleted while it was being sent
                queue.remove();
                sendGone(connection.user, transfer.file);
                continue;
            }

            // 3. Send the next packet
            int offset = transfer.sent - transfer.blockStart;
            byte[] data = Arrays.copyOfRange(block, offset, Math.min(offset + Packets.CHUNK, block.length));
            connection.user.send(Protocol.encode(new Packets.FileChunk(transfer.file, total, transfer.sent, data)));
            transfer.sent += data.length;

            // 4. Move forward
            if (transfer.sent == total) {
                queue.remove();
            } else if (transfer.sent == transfer.blockStart + block.length) {
                transfer.blockStart = transfer.sent;
                transfer.block = transfer.next;
                transfer.next = null;
            }
            return data.length;
        }
    }

    private CompletableFuture<byte[]> read(Transfer transfer, int position) {
        return store.read(transfer.file, position, Math.min(BLOCK, transfer.total - position));
    }

    static void sendGone(User user, String file) {
        user.send(Protocol.encode(new Packets.FileGone(file)));
    }
}
