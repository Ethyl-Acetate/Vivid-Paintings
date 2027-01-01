// `Proxy.java`: Everything that is different on a dedicated server, which has no classes of the client
package com.vividpaintings.forge;

public class Proxy {
    /**
     * Register everything that only exists on clients
     */
    public void registerClient() {
        // Nothing to do on a dedicated server
    }
}
