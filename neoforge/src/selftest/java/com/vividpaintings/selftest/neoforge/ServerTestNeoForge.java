// `ServerTestNeoForge.java`: Registers the test for dedicated servers on NeoForge
package com.vividpaintings.selftest.neoforge;

import com.vividpaintings.selftest.ControlGameTest;
import com.vividpaintings.selftest.ServerGameTest;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@Mod("vividpaintings_selftest")
public final class ServerTestNeoForge {
    /**
     * Constructor
     * <br>The event is only sent if the game was started to run tests
     */
    public ServerTestNeoForge(IEventBus modBus) {
        modBus.addListener(RegisterGameTestsEvent.class, event -> {
            event.register(ServerGameTest.class);
            event.register(ControlGameTest.class);
        });
    }
}
