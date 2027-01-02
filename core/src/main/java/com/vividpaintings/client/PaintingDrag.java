// `PaintingDrag.java`: Moves or scales a painting with the crosshair while the player holds it with a wand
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

    // The middle of the painting belongs to no edge, this is the part of the distance between the center and the edge
    private static final double MIDDLE = 1 / 3.0;

    private final ClientPainting painting;
    private final StyleEditor editor;
    private final Vector3d surface; // A point on the surface of the painting, which never leaves this plane
    private final Vector3d grabbed; // From the place the player grabbed to the center, null if they did not look at the painting
    private Vector3d last; // The last center that was sent to the server

    // Only used while scaling
    private final boolean scales;
    private final Vector3d start; // The center at the beginning
    private final int startWidth;
    private final int startHeight;
    private int lastWidth; // The last size that was sent to the server
    private int lastHeight;
    private int edgeX; // 1 if the right edge is moved, -1 for the left one, 0 for none of them
    private int edgeY; // 1 if the upper edge is moved, -1 for the lower one, 0 for none of them

    /**
     * Constructor
     * @param eye    Position of the eyes
     * @param look   The direction the player looks to
     * @param scales Whether to only move the closest edges, which changes the size
     */
    PaintingDrag(ClientPainting painting, Vector3d eye, Vector3d look, boolean scales) {
        this.painting = painting;
        this.editor = new StyleEditor(painting);
        PaintingState state = painting.state();
        this.last = PaintingShape.of(state, painting.block()).center();
        this.surface = new Vector3d(last).fma(PaintingShape.THICKNESS / 2, state.facing().vector());
        Vector3d hit = hit(eye, look);
        this.grabbed = hit == null ? null : new Vector3d(last).sub(hit);

        this.scales = scales;
        this.start = last;
        this.startWidth = state.style().width();
        this.startHeight = state.style().height();
        this.lastWidth = startWidth;
        this.lastHeight = startHeight;
        if (scales && hit != null) {
            chooseEdges(state);
        }
    }

    /**
     * A helper function to find out which edges the player wants to move, a corner moves two of them
     */
    private void chooseEdges(PaintingState state) {
        double x = -2 * grabbed.dot(state.right().vector()) / startWidth;
        double y = -2 * grabbed.dot(state.top().vector()) / startHeight;
        edgeX = Math.abs(x) < MIDDLE ? 0 : x > 0 ? 1 : -1;
        edgeY = Math.abs(y) < MIDDLE ? 0 : y > 0 ? 1 : -1;
        // In the middle there is no closest edge, so take the corner that grows to where most players expect it
        if (edgeX == 0 && edgeY == 0) {
            edgeX = x < 0 ? -1 : 1;
            edgeY = y < 0 ? -1 : 1;
        }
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
     * Move the painting or its edges to the crosshair, has to be called 20 times per second
     */
    void update(Vector3d eye, Vector3d look) {
        editor.tick();
        Vector3d hit = hit(eye, look);
        if (grabbed == null || hit == null || painting.isGone()) return;
        if (scales) {
            scale(hit);
            return;
        }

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
     * A helper function to change the size, so the grabbed edges follow the crosshair and the opposite ones stay where they are
     * @param hit The place the player looks at
     */
    private void scale(Vector3d hit) {
        // 1. Get the size the player wants, always in whole blocks
        PaintingState state = painting.state();
        Vector3d right = state.right().vector();
        Vector3d top = state.top().vector();
        Vector3d moved = hit.add(grabbed).sub(start);
        PaintingStyle style = editor.style();
        double wantedWidth = startWidth + edgeX * moved.dot(right);
        double wantedHeight = startHeight + edgeY * moved.dot(top);
        PaintingStyle scaled = style.alignment() == PaintingStyle.Alignment.FIT && !state.artwork().isBlank() ?
                fitted(state, style, wantedWidth, wantedHeight) : style.withSize(toBlocks(wantedWidth), toBlocks(wantedHeight));
        // Only send changes. If the server refused this size, asking again makes no difference
        if (scaled.width() == lastWidth && scaled.height() == lastHeight) return;
        lastWidth = scaled.width();
        lastHeight = scaled.height();

        // 2. Move the center, so the opposite edges stay where they are
        Vector3d center = new Vector3d(start).fma(edgeX * (scaled.width() - startWidth) / 2.0, right)
                .fma(edgeY * (scaled.height() - startHeight) / 2.0, top);
        Vector3d distance = center.sub(PaintingShape.of(state.withStyle(scaled.withOffset(0, 0)), editor.block()).center());
        editor.scaleTo(scaled.width(), scaled.height(), (int) Math.round(distance.dot(right) * PaintingStyle.STEPS),
                (int) Math.round(distance.dot(top) * PaintingStyle.STEPS));
    }

    private static int toBlocks(double size) {
        return Math.clamp(Math.round(size), 1, PaintingStyle.MAX_SIZE);
    }

    /**
     * A helper function to find the closest size that has the shape of the image
     */
    private PaintingStyle fitted(PaintingState state, PaintingStyle style, double wantedWidth, double wantedHeight) {
        PaintingStyle best = style;
        double bestError = Double.MAX_VALUE;
        for (int side = 1; side <= PaintingStyle.MAX_SIZE; side++) {
            PaintingStyle other = style.fittedTo(state.artwork(), side);
            // The other edges have to follow, so only the grabbed ones count
            double error = (edgeX == 0 ? 0 : Math.abs(other.width() - wantedWidth)) + (edgeY == 0 ? 0 : Math.abs(other.height() - wantedHeight));
            if (error < bestError) {
                bestError = error;
                best = other;
            }
        }
        return best;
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
