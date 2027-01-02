// `PaintingDragTest.java`: Tests that a painting follows the crosshair while it is dragged
package com.vividpaintings.client;

import com.vividpaintings.client.render.SlidePlayer;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintingDragTest {
    private final List<Packets.EditPainting> sent = new ArrayList<>();

    private record Painting(PaintingState state, GridPos block) implements ClientPainting {
        @Override
        public int entityId() {
            return 1;
        }

        @Override
        public boolean isGone() {
            return false;
        }

        @Override
        public Obstruction obstruction() {
            return Obstruction.NONE;
        }

        @Override
        public SlidePlayer slides() {
            return new SlidePlayer();
        }

        @Override
        public int slide() {
            return 0;
        }

        @Override
        public int fastestSlides() {
            return 1;
        }

        @Override
        public long worldTime() {
            return 0;
        }
    }

    /**
     * Use a platform that can only send packets
     */
    @BeforeEach
    void start() {
        PaintingClient.start((ClientPlatform) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ClientPlatform.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("send")) {
                sent.add((Packets.EditPainting) Protocol.decode((byte[]) arguments[0], true));
            }
            return null;
        }));
    }

    @AfterEach
    void stop() {
        PaintingClient.start(null);
    }

    @Test
    void paintingFollowsTheCrosshair() {
        for (Side facing : Side.values()) {
            // 1. Grab it somewhere, but not at the center
            sent.clear();
            PaintingState state = PaintingState.DEFAULT.withDirection(facing, Side.EAST).withStyle(PaintingStyle.DEFAULT.withSize(3, 2).withOffset(2, -1));
            Painting painting = new Painting(state, new GridPos(5, -60, 7));
            Vector3d center = PaintingShape.of(state, painting.block).center();
            Vector3d right = state.right().vector();
            Vector3d top = state.top().vector();
            Vector3d eye = new Vector3d(center).fma(3, facing.vector()).fma(0.7, right);
            Vector3d grabbed = new Vector3d(center).fma(PaintingShape.THICKNESS / 2, facing.vector()).fma(0.4, right).fma(-0.3, top);
            PaintingClient.startDrag(painting, eye, look(eye, grabbed));
            PaintingClient.drag(eye, look(eye, grabbed));
            assertTrue(sent.isEmpty(), "It moved although the player did not");

            // 2. Look at another place, 1.5 blocks to the right and a bit more than 3 steps down
            Vector3d target = new Vector3d(grabbed).fma(1.5, right).fma(-3.2 / 16, top);
            for (int i = 0; i < 10; i++) {
                PaintingClient.drag(eye, look(eye, target));
            }
            assertEquals(1, sent.size(), "The same position was sent several times");
            PaintingStyle style = sent.get(0).style();
            assertEquals(2 + 24, style.offsetX());
            assertEquals(-1 - 3, style.offsetY());
            assertEquals(painting.block, sent.get(0).block());

            // 3. Looking away from the wall or far along it must do nothing strange
            PaintingClient.drag(eye, facing.vector());
            PaintingClient.drag(eye, right);
            assertEquals(1, sent.size());
            for (int i = 0; i < 10; i++) {
                PaintingClient.drag(eye, new Vector3d(right).fma(-0.02, facing.vector()));
            }
            assertEquals(2, sent.size());
            assertEquals(PaintingStyle.MAX_OFFSET, sent.get(1).style().offsetX());
            PaintingClient.stopDrag();
            PaintingClient.drag(eye, look(eye, grabbed));
            assertEquals(2, sent.size());
        }
    }

    /**
     * The server can hang the painting on another block at any time, this must not change where it goes
     */
    @Test
    void answersOfTheServerDoNotMoveIt() throws IOException {
        PaintingState state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
        Painting painting = new Painting(state, new GridPos(0, 0, 0));
        Vector3d eye = new Vector3d(0.5, 0.5, 4);
        PaintingClient.startDrag(painting, eye, new Vector3d(0, 0, -1));
        for (int step = 1; step <= 60; step++) {
            double x = 0.5 + step / 16.0;
            sent.clear();
            for (int i = 0; i < 3; i++) {
                PaintingClient.drag(eye, look(eye, new Vector3d(x, 0.5, PaintingShape.THICKNESS)));
            }
            Packets.EditPainting edit = sent.get(0);
            assertEquals(1, sent.size());
            assertEquals(step, edit.block().x() * PaintingStyle.STEPS + edit.style().offsetX());

            // The answer contains the closest block
            int block = Math.round(step / 16F);
            PaintingStyle result = edit.style().withOffset(step - block * PaintingStyle.STEPS, 0);
            PaintingClient.receive(Protocol.encode(new Packets.PaintingEdited(edit.id(), new GridPos(block, 0, 0), state.data().withStyle(result))));
        }
        PaintingClient.stopDrag();
    }

    /**
     * Helper to get the direction from the eye to a target
     */
    private static Vector3d look(Vector3d eye, Vector3d target) {
        return new Vector3d(target).sub(eye).normalize();
    }
}
