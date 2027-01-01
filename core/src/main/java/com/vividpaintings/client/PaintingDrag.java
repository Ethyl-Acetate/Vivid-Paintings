// `PaintingDrag.java`: Moves a painting with the crosshair while the player holds it with a wand
package com.vividpaintings.client;

import com.vividpaintings.client.gui.StyleEditor;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.PaintingShape;
import com.vividpaintings.painting.PaintingState;
import com.vividpaintings.painting.PaintingStyle;
import org.joml.Vector3d;

final class PaintingDrag {
    // If the player looks almost parallel to the wall, the place they look at is too far away
    private static final double MIN_ANGLE = 0.01;

    private final ClientPainting painting;
    private final StyleEditor editor;
    private final Vector3d surface; // A point on the surface of the painting, which never leaves this plane
    private final Vector3d grabbed; // From the place the player grabbed to the center, null if they did not look at the painting
    private Vector3d last; // The last center that was sent to the server

    /**
     * Constructor
     * @param eye  Position of the eyes
     * @param look The direction the player looks to
     */
    PaintingDrag(ClientPainting painting, Vector3d eye, Vector3d look) {
        this.painting = painting;
        this.editor = new StyleEditor(painting);
        PaintingState state = painting.state();
        this.last = PaintingShape.of(state, painting.block()).center();
        this.surface = new Vector3d(last).fma(PaintingShape.THICKNESS / 2, state.facing().vector());
        Vector3d hit = hit(eye, look);
        this.grabbed = hit == null ? null : new Vector3d(last).sub(hit);
    }

    /**
     * A helper function to find the place on the wall the player looks at
     * @return the place, null if they look somewhere else
     */
    private Vector3d hit(Vector3d eye, Vector3d look) {
        Vector3d normal = painting.state().facing().vector();
        double speed = look.dot(normal);
        if (Math.abs(speed) < MIN_ANGLE * look.length()) return null;

        double distance = new Vector3d(surface).sub(eye).dot(normal) / speed;
        return distance < 0 ? null : new Vector3d(eye).fma(distance, look);
    }

    /**
     * Move the painting to the crosshair, has to be called 20 times per second
     */
    void update(Vector3d eye, Vector3d look) {
        editor.tick();
        Vector3d hit = hit(eye, look);
        if (grabbed == null || hit == null || painting.isGone()) return;

        // 1. Get the distance from the place where the painting would hang without any offset
        PaintingState state = painting.state().withStyle(editor.style().withOffset(0, 0));
        Vector3d start = PaintingShape.of(state, editor.block()).center();
        Vector3d distance = hit.add(grabbed).sub(start);
        int x = (int) Math.round(distance.dot(state.right().vector()) * PaintingStyle.STEPS);
        int y = (int) Math.round(distance.dot(state.top().vector()) * PaintingStyle.STEPS);

        // 2. Only send changes. If the server refused this place, asking again makes no difference
        Vector3d center = start.fma((double) x / PaintingStyle.STEPS, state.right().vector()).fma((double) y / PaintingStyle.STEPS, state.top().vector());
        if (center.distance(last) < PaintingShape.TOLERANCE) return;
        last = center;
        editor.dragTo(x, y);
    }

    /**
     * Handle the answer of the server
     */
    void receive(Packets.PaintingEdited result) {
        editor.receive(result);
    }

    /**
     * Has to be called at the end, so the last change does not get lost
     */
    void finish() {
        editor.finish();
    }
}
