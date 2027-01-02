// `PaintingClient.java`: The entry point of the client side, handles packets and everything else that comes from outside
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.MuteMenu;
import com.vividpaintings.client.gui.StyleEditor;
import com.vividpaintings.client.gui.StyleMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import org.joml.Vector3d;

import java.io.IOException;

public final class PaintingClient {
    private static ClientPlatform platform;

    // The painting that the player moves with a wand, null if there is none
    private static PaintingDrag drag;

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
        } else if (packet instanceof Packets.PaintingEdited p) {
            if (platform.menu() != null) {
                platform.menu().edited(p);
            } else if (drag != null) {
                drag.receive(p);
            }
        } else if (packet instanceof Packets.OpenMenu p) {
            ClientPainting painting = platform.findPainting(p.entity());
            // It could have been removed in the meantime
            if (painting != null) {
                openMenu(painting);
            }
        }
    }

    /**
     * Open the menu of a painting
     * <br>It starts with the look, as choosing a picture can replace the size. Blank paintings need a picture first
     */
    public static void openMenu(ClientPainting painting) {
        boolean blank = painting.state().artwork().isBlank();
        platform.open(blank ? new GalleryMenu(painting) : new StyleMenu(new StyleEditor(painting)));
    }

    /**
     * Open the list of everything this player does not want to see
     * @param painting The painting the player looks at, null if there is none
     */
    public static void openMuteMenu(ClientPainting painting) {
        platform.open(new MuteMenu(painting, false));
    }

    /**
     * Grab a painting to move it, the place the player looks at stays below the crosshair
     * @param eye  Position of the eyes
     * @param look The direction the player looks to
     */
    public static void startDrag(ClientPainting painting, Vector3d eye, Vector3d look) {
        drag = new PaintingDrag(painting, eye, look);
    }

    /**
     * Has to be called 20 times per second while the painting is held, see `startDrag` for the parameters
     */
    public static void drag(Vector3d eye, Vector3d look) {
        if (drag != null) {
            drag.update(eye, look);
        }
    }

    /**
     * Has to be called when the player lets go of the painting
     */
    public static void stopDrag() {
        if (drag != null) {
            drag.finish();
            drag = null;
        }
    }

    /**
     * Has to be called when leaving a world, can be called from any thread
     */
    public static void disconnected() {
        platform.execute(() -> {
            UploadBatch.reset();
            Uploader.reset();
            drag = null;
            GalleryMenu.reset();
            ClientImages.get().clear();
        });
    }
}
