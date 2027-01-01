// `Payload.java`: The content of a packet
package com.vividpaintings.network;

import net.minecraft.network.PacketBuffer;

public interface Payload {
    void write(PacketBuffer buf);
}
