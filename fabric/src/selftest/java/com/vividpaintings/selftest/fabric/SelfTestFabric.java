// `SelfTestFabric.java`: Starts the automatic in-game check on Fabric
package com.vividpaintings.selftest.fabric;

import com.vividpaintings.selftest.SelfTest;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;

public final class SelfTestFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        SelfTest test = new SelfTest();
        WorldRenderEvents.END.register(context -> test.onFrame());
        test.start();
    }
}
