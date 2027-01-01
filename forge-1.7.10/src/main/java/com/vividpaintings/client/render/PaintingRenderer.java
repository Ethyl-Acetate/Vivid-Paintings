// `PaintingRenderer.java`: Draws the rectangles of a painting directly with OpenGL, as this Minecraft version does it
package com.vividpaintings.client.render;

import com.vividpaintings.client.BlockLook;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

public class PaintingRenderer extends Render {
    // The brightest light level
    private static final float FULL_BRIGHT = 240;

    // The camera, asked from OpenGL once per frame
    private static final FloatBuffer BUFFER = BufferUtils.createFloatBuffer(16);
    private static Viewer.Lens lens = Viewer.Lens.DEFAULT;
    private static Viewer camera;
    private static long cameraFrame = -1;

    /**
     * Get the texture Minecraft would use, we choose our own ones while drawing
     */
    @Override
    protected ResourceLocation getEntityTexture(Entity entity) {
        return TextureMap.locationBlocksTexture;
    }

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        PaintingEntity painting = (PaintingEntity) entity;

        // 1. Describe the camera, its position is relative to the same point as `x`, `y` and `z`
        updateCamera();
        Viewer viewer = new Viewer(new Vector3d(camera.position()).sub(x, y, z), camera.right(), camera.down(), camera.forward(), camera.lens());

        // 2. Prepare OpenGL
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        GL11.glColor4f(1, 1, 1, 1);
        float lightX = OpenGlHelper.lastBrightnessX;
        float lightY = OpenGlHelper.lastBrightnessY;
        if (painting.state().style().glow() != PaintingStyle.Glow.OFF) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, FULL_BRIGHT, FULL_BRIGHT);
        }

        // 3. Draw the painting
        DirectTarget target = new DirectTarget();
        PaintingPainter.draw(painting.state(), viewer, target);
        target.finish();

        // 4. Leave everything as it was
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
        GL11.glPopMatrix();
    }

    private static Matrix4f read(int matrix) {
        BUFFER.clear();
        GL11.glGetFloat(matrix, BUFFER);
        float[] values = new float[16];
        BUFFER.get(values);
        return new Matrix4f().set(values);
    }

    /**
     * A helper function to get the camera from the current matrices of OpenGL
     */
    private static void updateCamera() {
        if (cameraFrame == GameClient.frame()) return;

        cameraFrame = GameClient.frame();
        lens = Viewer.Lens.of(read(GL11.GL_PROJECTION_MATRIX), Minecraft.getMinecraft().displayHeight, lens);
        Matrix4f view = read(GL11.GL_MODELVIEW_MATRIX);
        // The rows of the matrix are the directions of the screen
        Vector3d right = new Vector3d(view.m00(), view.m10(), view.m20()).normalize();
        Vector3d down = new Vector3d(view.m01(), view.m11(), view.m21()).normalize().negate();
        Vector3d forward = new Vector3d(view.m02(), view.m12(), view.m22()).normalize().negate();
        Vector3d position = new Vector3d(view.invertAffine().getTranslation(new Vector3f()));
        camera = new Viewer(position, right, down, forward, lens);
    }

    /**
     * Draws everything right away
     */
    private static final class DirectTarget implements PaintingPainter.Target {
        private final Tessellator tessellator = Tessellator.instance;
        private IIcon icon; // null while drawing an image
        private boolean drawing;

        /**
         * A helper function to draw everything that was collected and to get ready for something else
         * @param transparent Whether the next things can have transparent pixels
         */
        private void start(boolean transparent) {
            finish();
            if (transparent) {
                GL11.glEnable(GL11.GL_BLEND);
                OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
            }
            tessellator.startDrawingQuads();
            drawing = true;
        }

        /**
         * Draw everything that was collected for the last texture
         */
        private void finish() {
            if (!drawing) return;

            tessellator.draw();
            drawing = false;
            // Leave the normal settings
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glColor4f(1, 1, 1, 1);
        }

        @Override
        public void useImage(AtlasTexture texture, boolean transparent, boolean smooth) {
            start(transparent);
            ((PageTexture) texture).bind(smooth);
            icon = null;
        }

        @Override
        public void useBlock(String id, boolean behindImage) {
            // Everything is drawn in the right order anyway, so it does not matter whether something follows
            BlockLook look = BlockLook.of(id);
            start(look.isTranslucent());
            Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
            tessellator.setColorOpaque_I(look.color());
            icon = look.icon();
        }

        @Override
        public void useColor(int color) {
            start(false);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            tessellator.setColorOpaque_I(color);
            icon = null;
        }

        @Override
        public void vertex(double x, double y, double z, double u, double v, Side direction) {
            tessellator.setNormal(direction.x, direction.y, direction.z);
            // The position inside of a block texture goes from 0 to 16 in this version
            tessellator.addVertexWithUV(x, y, z, icon == null ? u : icon.getInterpolatedU(u * 16), icon == null ? v : icon.getInterpolatedV(v * 16));
        }

        /**
         * Shader packs are not supported by the prototype yet
         */
        @Override
        public boolean usesShaderPack() {
            return false;
        }
    }
}
