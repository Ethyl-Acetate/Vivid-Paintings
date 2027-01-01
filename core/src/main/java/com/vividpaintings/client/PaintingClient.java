// `PaintingClient.java`: The entry point of the client side, handles packets and everything else that comes from outside
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;

import java.io.IOException;

public final class PaintingClient {
    private static ClientPlatform platform;

    private PaintingClient() {
    }

    /**
     * Has to be called once when the game starts
     */
    public static void start(ClientPlatform newPlatform) {
        platform = newPlatform;
    }

    public static ClientPlatform platform() {
        return platform;
    }

    public static void send(Packet packet) {
        platform.send(Protocol.encode(packet));
    }

    /**
     * Handle a packet from the server
     */
    public static void receive(byte[] data) {
        Packet packet;
        try {
            packet = Protocol.decode(data, false);
        } catch (IOException e) {
            VividPaintings.LOGGER.warn("Ignoring an invalid packet from the server: {}", e.getMessage());
            return;
        }

        if (packet instanceof Packets.FileChunk p) {
            ClientImages.get().receive(p);
        } else if (packet instanceof Packets.FileGone p) {
            ClientImages.get().gone(p.file());
        } else if (packet instanceof Packets.UploadProgress p) {
            Uploader.onProgress(p);
        } else if (packet instanceof Packets.UploadResult p) {
            Uploader.onResult(p);
        } else if (packet instanceof Packets.GalleryPage p && platform.menu() instanceof GalleryMenu menu) {
            menu.show(p);
        } else if (packet instanceof Packets.PaintingEdited p && platform.menu() != null) {
            platform.menu().edited(p);
        }
    }

    /**
     * Open the menu of a painting
     */
    public static void openMenu(ClientPainting painting) {
        platform.open(new GalleryMenu(painting));
    }

    /**
     * Has to be called when leaving a world, can be called from any thread
     */
    public static void disconnected() {
        platform.execute(() -> {
            Uploader.reset();
            ClientImages.get().clear();
        });
    }
}
