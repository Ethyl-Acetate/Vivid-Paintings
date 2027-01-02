// `ClientPlatform.java`: What the shared code needs from the Minecraft client
package com.vividpaintings.client;

import com.vividpaintings.client.gui.Menu;
import com.vividpaintings.client.gui.Text;
import com.vividpaintings.client.tile.AtlasTexture;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * All methods of the client side are called on the main thread, unless something else is mentioned
 */
public interface ClientPlatform {
    enum Connection {
        NONE, // The player is not in a world
        UNSUPPORTED, // The server does not have this mod, or another version of it
        CONNECTED
    }

    /**
     * Get the folder of the game
     */
    Path gameDirectory();

    /**
     * Get something that is different for each server and for each singleplayer world, such as an address or a path
     */
    String serverAddress();

    UUID playerId();

    /**
     * Run something on the main thread, can be called from any thread
     */
    void execute(Runnable task);

    /**
     * Run something once after the current frame is finished
     */
    void afterFrame(Runnable task);

    void send(byte[] packet);

    /**
     * Find out whether there is a server that understands our packets
     */
    Connection connection();

    /**
     * Create an empty texture with a second level that has half the size
     * @param index A number that is different for each texture
     * @param size  The side length in pixels
     */
    AtlasTexture createTexture(int index, int size);

    /**
     * Search for a painting in the world the player is in
     * @param entity The ID of the entity
     * @return       the painting, null if it does not exist
     */
    ClientPainting findPainting(int entity);

    /**
     * Show a menu
     * @param menu The menu, null to go back to the game
     */
    void open(Menu menu);

    /**
     * Get the open menu
     * @return the menu, null if something else or nothing is open
     */
    Menu menu();

    /**
     * Get the IDs of all blocks that a painting can be made of, including the ones of other mods
     */
    List<String> blocks();

    Text blockName(String id);

    /**
     * Translate a text to the current language
     */
    String translate(Text text);
}
