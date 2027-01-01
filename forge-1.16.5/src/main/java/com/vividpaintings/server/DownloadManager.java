// `DownloadManager.java`: Sends images to players without blocking the server or using up its bandwidth
package com.vividpaintings.server;

import com.vividpaintings.Artwork;
import com.vividpaintings.Config;
import com.vividpaintings.Platform;
import com.vividpaintings.network.Payloads;
import net.minecraft.entity.player.ServerPlayerEntity;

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

    // Bytes read from the disk at once
    private static final int BLOCK = 16 * Payloads.CHUNK;

    // The player of a singleplayer world has no network in between, so allow much more
    private static final int LOCAL_WINDOW = 16 * Payloads.WINDOW;

    private static final int TICKS_PER_SECOND = 20;

    private final PaintingServer owner;
    private final Map<UUID, Connection> connections = new HashMap<>();

    /**
     * Everything that is sent to one player
     */
    private static final class Connection {
        private final ServerPlayerEntity player;
        private final Deque<Transfer> previews = new ArrayDeque<>();
        private final Deque<Transfer> originals = new ArrayDeque<>();
        private int unconfirmed; // Bytes on their way
        private double budget; // Bytes that may be sent now

        private Connection(ServerPlayerEntity player) {
            this.player = player;
        }
    }

    /**
     * One file that is sent
     */
    private static final class Transfer {
        private final String hash;
        private final boolean full;
        private CompletableFuture<Long> size;
        private CompletableFuture<byte[]> block; // The part that is being sent
        private CompletableFuture<byte[]> next; // The part behind it, already read to avoid waiting for the disk
        private int blockStart;
        private int sent;

        private Transfer(String hash, boolean full) {
            this.hash = hash;
            this.full = full;
        }
    }

    public DownloadManager(PaintingServer owner) {
        this.owner = owner;
    }

    /**
     * Handle the request for an image
     */
    public void request(ServerPlayerEntity player, Payloads.ImageRequest request) {
        if (!Artwork.isHash(request.hash())) return;

        if (request.cached()) {
            // The player only wants to know whether the image was deleted
            owner.store().size(request.hash(), true).thenAccept(size -> owner.server().execute(() -> {
                if (size < 0 && !player.hasDisconnected()) {
                    Platform.get().sendToPlayer(player, new Payloads.ImageGone(request.hash()));
                }
            }));
            return;
        }

        Connection connection = connections.computeIfAbsent(player.getUUID(), id -> new Connection(player));
        Deque<Transfer> queue = request.full() ? connection.originals : connection.previews;
        // Ignore repeated requests
        if (queue.size() >= MAX_WAITING || queue.stream().anyMatch(transfer -> transfer.hash.equals(request.hash()))) return;
        queue.add(new Transfer(request.hash(), request.full()));
    }

    /**
     * Handle the confirmation that data arrived
     */
    public void acknowledge(ServerPlayerEntity player, int bytes) {
        Connection connection = connections.get(player.getUUID());
        if (connection != null && bytes > 0) {
            connection.unconfirmed = Math.max(0, connection.unconfirmed - bytes);
        }
    }

    public void cancel(ServerPlayerEntity player) {
        connections.remove(player.getUUID());
    }

    /**
     * Send as much as allowed to every player
     */
    public void tick() {
        if (connections.isEmpty()) return;

        double perPlayer = Config.server().megabytesPerSecondPerPlayer * 1024 * 1024 / TICKS_PER_SECOND;
        double total = Config.server().megabytesPerSecondTotal * 1024 * 1024 / TICKS_PER_SECOND;

        // Start with a different player each time, so nobody is always last when the total limit is reached
        List<Connection> order = new ArrayList<>(connections.values());
        Collections.shuffle(order);
        for (Connection connection : order) {
            boolean local = owner.server().isSingleplayerOwner(connection.player.getGameProfile());
            // Unused budget is kept for a moment, so slow limits below one packet per tick work too
            connection.budget = local ? LOCAL_WINDOW : Math.min(connection.budget + perPlayer, perPlayer + Payloads.CHUNK);
            int window = local ? LOCAL_WINDOW : Payloads.WINDOW;

            while (connection.budget >= Payloads.CHUNK && connection.unconfirmed < window && (local || total > 0)) {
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
     * A helper function to send one packet, previews go first as they are small and shown immediately
     * @return the number of bytes sent, 0 if nothing is ready
     */
    private int sendNext(Connection connection) {
        while (true) {
            Deque<Transfer> queue = connection.previews.isEmpty() ? connection.originals : connection.previews;
            Transfer transfer = queue.peek();
            if (transfer == null) return 0;

            // 1. Find out the size
            if (transfer.size == null) {
                transfer.size = owner.store().size(transfer.hash, transfer.full);
            }
            if (!transfer.size.isDone()) return 0;

            long size = transfer.size.join();
            if (size <= 0) {
                queue.remove();
                Platform.get().sendToPlayer(connection.player, new Payloads.ImageGone(transfer.hash));
                continue;
            }

            // 2. Read the current part, and the next one ahead of time
            int total = (int) size;
            if (transfer.block == null) {
                transfer.block = read(transfer, 0, total);
            }
            if (transfer.next == null && transfer.blockStart + BLOCK < total) {
                transfer.next = read(transfer, transfer.blockStart + BLOCK, total);
            }
            if (!transfer.block.isDone()) return 0;

            byte[] block = transfer.block.join();
            if (block == null) {
                // The file was deleted while it was being sent
                queue.remove();
                Platform.get().sendToPlayer(connection.player, new Payloads.ImageGone(transfer.hash));
                continue;
            }

            // 3. Send the next packet
            int offset = transfer.sent - transfer.blockStart;
            byte[] data = Arrays.copyOfRange(block, offset, Math.min(offset + Payloads.CHUNK, block.length));
            Platform.get().sendToPlayer(connection.player, new Payloads.ImageChunk(transfer.hash, transfer.full, total, transfer.sent, data));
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

    private CompletableFuture<byte[]> read(Transfer transfer, int position, int total) {
        return owner.store().read(transfer.hash, transfer.full, position, Math.min(BLOCK, total - position));
    }
}
