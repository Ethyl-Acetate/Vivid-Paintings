// `ClientNetwork.java`: Handles packets from the server and everything else that enters the client side
package com.vividpaintings.client;

import com.vividpaintings.client.gui.GalleryScreen;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.network.Payloads;
import net.minecraft.client.Minecraft;

public final class ClientNetwork {
    private ClientNetwork() {
    }

    /**
     * Open the menu of a painting
     */
    public static void openGallery(PaintingEntity painting) {
        Minecraft.getInstance().setScreen(new GalleryScreen(painting));
    }

    public static void uploadProgress(Payloads.UploadProgress payload) {
        Uploader.onProgress(payload.received());
    }

    public static void uploadResult(Payloads.UploadResult payload) {
        Uploader.onResult(payload);
    }

    public static void imageChunk(Payloads.ImageChunk payload) {
        ClientImages.get().receive(payload);
    }

    public static void imageGone(Payloads.ImageGone payload) {
        ClientImages.get().gone(payload.hash());
    }

    public static void galleryPage(Payloads.GalleryPage payload) {
        if (Minecraft.getInstance().screen instanceof GalleryScreen screen) {
            screen.show(payload);
        }
    }

    /**
     * Has to be called when leaving a world
     */
    public static void disconnected() {
        // This can be called on the network thread
        Minecraft.getInstance().execute(() -> {
            Uploader.reset();
            ClientImages.get().clear();
        });
    }
}
