// `PaintingDragTest.java`: Tests that a painting follows the crosshair while it is dragged
package com.vividpaintings.client;

import com.vividpaintings.client.render.SlidePlayer;
import com.vividpaintings.image.Hash;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.Obstruction;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import com.vividpaintings.painting.SlidePosition;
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
        public SlidePosition slidePosition() {
            return SlidePosition.START;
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
            PaintingClient.startDrag(painting, eye, look(eye, grabbed), false);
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
     * The closest corner or edge follows the crosshair, the opposite one stays where it is
     */
    @Test
    void edgesFollowTheCrosshair() {
        int[][] grips = {{1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (Side facing : Side.values()) {
            for (int[] grip : grips) {
                // 1. Grab it next to the edge, a blank painting has no shape of its own
                sent.clear();
                PaintingState state = PaintingState.DEFAULT.withDirection(facing, Side.EAST).withStyle(PaintingStyle.DEFAULT.withSize(4, 3).withOffset(2, -1));
                Painting painting = new Painting(state, new GridPos(5, -60, 7));
                Vector3d right = state.right().vector();
                Vector3d top = state.top().vector();
                Vector3d center = PaintingShape.of(state, painting.block).center();
                Vector3d fixed = corner(state, painting.block, -grip[0], -grip[1]);
                Vector3d eye = new Vector3d(center).fma(4, facing.vector());
                Vector3d grabbed = new Vector3d(center).fma(PaintingShape.THICKNESS / 2, facing.vector()).fma(1.8 * grip[0], right).fma(1.3 * grip[1], top);
                PaintingClient.startDrag(painting, eye, look(eye, grabbed), true);
                PaintingClient.drag(eye, look(eye, grabbed));
                assertTrue(sent.isEmpty(), "The size changed although the player did not move");

                // 2. Two blocks to the outside, an edge ignores the other direction
                Vector3d target = new Vector3d(grabbed).fma(grip[0] == 0 ? 2 : 2.1 * grip[0], right).fma(grip[1] == 0 ? 2 : 1.9 * grip[1], top);
                for (int i = 0; i < 5; i++) {
                    PaintingClient.drag(eye, look(eye, target));
                }
                assertEquals(1, sent.size(), "The same size was sent several times");
                PaintingStyle style = sent.get(0).style();
                assertEquals(grip[0] == 0 ? 4 : 6, style.width());
                assertEquals(grip[1] == 0 ? 3 : 5, style.height());
                assertEquals(0, fixed.distance(corner(state.withStyle(style), sent.get(0).block(), -grip[0], -grip[1])), 1e-6);

                // 3. It always stays at least one block large
                target = new Vector3d(grabbed).fma(-30 * grip[0], right).fma(-30 * grip[1], top);
                for (int i = 0; i < 10; i++) {
                    PaintingClient.drag(eye, look(eye, target));
                }
                style = sent.get(sent.size() - 1).style();
                assertEquals(grip[0] == 0 ? 4 : 1, style.width());
                assertEquals(grip[1] == 0 ? 3 : 1, style.height());
                PaintingClient.stopDrag();
            }
        }
    }

    /**
     * Helper to get a corner of a painting, or the middle of an edge
     */
    private static Vector3d corner(PaintingState state, GridPos block, int x, int y) {
        return PaintingShape.of(state, block).center().fma(x * state.style().width() / 2.0, state.right().vector()).fma(y * state.style().height() / 2.0, state.top().vector());
    }

    /**
     * Images keep their shape, also if only one edge is moved
     */
    @Test
    void scaledImagesKeepTheirShape() {
        Artwork artwork = new Artwork(Hash.of(new byte[1]), "", 300, 200, false);
        PaintingState state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH).withArtwork(artwork).withStyle(PaintingStyle.DEFAULT.withSize(3, 2));
        Painting painting = new Painting(state, new GridPos(0, 0, 0));
        // In the middle of the right edge
        Vector3d grabbed = PaintingShape.of(state, painting.block).center().add(1.4, 0, PaintingShape.THICKNESS / 2);
        Vector3d eye = new Vector3d(grabbed).add(0, 0, 4);
        PaintingClient.startDrag(painting, eye, look(eye, grabbed), true);
        PaintingClient.drag(eye, look(eye, new Vector3d(grabbed).add(3, 0, 0)));
        PaintingStyle style = sent.get(0).style();
        assertEquals(6, style.width());
        assertEquals(4, style.height());

        // With another alignment every size is possible
        PaintingClient.stopDrag();
        sent.clear();
        painting = new Painting(state.withStyle(state.style().withAlignment(PaintingStyle.Alignment.CROP)), new GridPos(0, 0, 0));
        PaintingClient.startDrag(painting, eye, look(eye, grabbed), true);
        PaintingClient.drag(eye, look(eye, new Vector3d(grabbed).add(3, 0, 0)));
        assertEquals(6, sent.get(0).style().width());
        assertEquals(2, sent.get(0).style().height());
        PaintingClient.stopDrag();
    }

    /**
     * The server can hang the painting on another block at any time, this must not change where it goes
     */
    @Test
    void answersOfTheServerDoNotMoveIt() throws IOException {
        PaintingState state = PaintingState.DEFAULT.withDirection(Side.SOUTH, Side.NORTH);
        Painting painting = new Painting(state, new GridPos(0, 0, 0));
        Vector3d eye = new Vector3d(0.5, 0.5, 4);
        PaintingClient.startDrag(painting, eye, new Vector3d(0, 0, -1), false);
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
