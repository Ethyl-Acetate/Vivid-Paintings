// `PaintingClient.java`: The entry point of the client side, handles packets and everything else that comes from outside
package com.vividpaintings.client;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.ConfigMenu;
import com.vividpaintings.client.gui.GalleryMenu;
import com.vividpaintings.client.gui.MuteMenu;
import com.vividpaintings.client.gui.ReportMenu;
import com.vividpaintings.client.gui.ReviewMenu;
import com.vividpaintings.client.gui.StyleEditor;
import com.vividpaintings.client.gui.StyleMenu;
import com.vividpaintings.client.gui.TagEditMenu;
import com.vividpaintings.client.gui.WandMenu;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Wand;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.function.Consumer;

public final class PaintingClient {
    private static ClientPlatform platform;

    // The painting that the player moves or scales with a wand, null if there is none
    private static PaintingDrag drag;

    // Decides which mode the wand in the hand of the player has
    private static final WandSwitch WAND_SWITCH = new WandSwitch();

    // The settings of the server, null if they were never requested
    private static Packets.ServerConfig serverConfig;

    // How far the server moves a painting to find enough space, in blocks
    private static int maxAvoidBlocks = new Config.Server().maxAvoidBlocks;

    private PaintingClient() {
    }

    /**
     * Has to be called once when the game starts
     */
    public static void start(ClientPlatform newPlatform) {
        platform = newPlatform;
        // Commands of a singleplayer world change the settings on the thread of its server
        Config.onChange(() -> {
            if (platform != null) {
                platform.execute(() -> ClientImages.get().configChanged());
            }
        });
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
        } else if (packet instanceof Packets.FileAvailable p) {
            ClientImages.get().available(p.file());
        } else if (packet instanceof Packets.UploadProgress p) {
            Uploader.onProgress(p);
        } else if (packet instanceof Packets.UploadResult p) {
            Uploader.onResult(p);
        } else if (packet instanceof Packets.GalleryPage p && platform.menu() instanceof GalleryMenu menu) {
            menu.show(p);
        } else if (packet instanceof Packets.TagsEdited p && platform.menu() instanceof TagEditMenu menu) {
            menu.show(p);
        } else if (packet instanceof Packets.Rules p) {
            maxAvoidBlocks = p.maxAvoidBlocks();
        } else if (packet instanceof Packets.WandModeSet p) {
            WAND_SWITCH.answered(p.id());
        } else if (packet instanceof Packets.ReportResult p && platform.menu() instanceof ReportMenu menu) {
            menu.show(p);
        } else if (packet instanceof Packets.ReviewPage p && platform.menu() instanceof ReviewMenu menu) {
            menu.show(p);
        } else if (packet instanceof Packets.OpenReview) {
            platform.open(new ReviewMenu(null));
        } else if (packet instanceof Packets.ServerConfig p) {
            serverConfig = p;
            if (platform.menu() instanceof ConfigMenu menu) {
                menu.refresh();
            }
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
     * Ask the server for its settings. From then on it also tells us about every change
     */
    public static void requestServerConfig() {
        if (platform.connection() == ClientPlatform.Connection.CONNECTED) {
            send(new Packets.ConfigRequest());
        }
    }

    /**
     * Get the settings of the server, they have to be requested first
     * @return the settings, null if they did not arrive yet
     */
    public static Packets.ServerConfig serverConfig() {
        return serverConfig;
    }

    /**
     * Get how far the server moves a painting to find enough space, in blocks
     */
    public static int maxAvoidBlocks() {
        return maxAvoidBlocks;
    }

    /**
     * Get the value of a setting of the server
     * @return the value, or the default if the server did not tell us a valid one
     */
    public static Object serverValue(ConfigOption option) {
        if (serverConfig != null) {
            for (Packets.Setting setting : serverConfig.values()) {
                Object value = setting.name().equals(option.name()) ? option.parse(setting.value()) : null;
                if (value != null) return value;
            }
        }
        return option.fallback();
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
     * Open the menu with everything a wand can do
     * @param choose Changes the mode of the wand in the hand of the player
     */
    public static void openWandMenu(Wand.Mode current, Consumer<Wand.Mode> choose) {
        platform.open(new WandMenu(current, choose));
    }

    public static WandSwitch wandSwitch() {
        return WAND_SWITCH;
    }

    /**
     * Grab a painting to move it, the place the player looks at stays below the crosshair
     * @param eye    Position of the eyes
     * @param look   The direction the player looks to
     * @param scales Whether to only move the closest edges, which changes the size
     */
    public static void startDrag(ClientPainting painting, Vector3d eye, Vector3d look, boolean scales) {
        drag = new PaintingDrag(painting, eye, look, scales);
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
            WAND_SWITCH.forget();
            serverConfig = null;
            maxAvoidBlocks = new Config.Server().maxAvoidBlocks;
            GalleryMenu.reset();
            ClientImages.get().clear();
        });
    }
}
