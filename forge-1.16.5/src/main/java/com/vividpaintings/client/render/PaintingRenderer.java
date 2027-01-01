// `PaintingRenderer.java`: Passes the rectangles of a painting on to the renderer of this Minecraft version
package com.vividpaintings.client.render;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.vertex.IVertexBuilder;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.Atlases;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererManager;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.inventory.container.PlayerContainer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.vector.Vector3f;
import org.joml.Vector3d;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;

public class PaintingRenderer extends EntityRenderer<PaintingEntity> {
    private static final int FULL_BRIGHT = LightTexture.pack(15, 15);

    // The field of view, calculated once per frame
    private static final FloatBuffer PROJECTION = BufferUtils.createFloatBuffer(16);
    private static Viewer.Lens lens = Viewer.Lens.DEFAULT;
    private static long lensFrame = -1;

    public PaintingRenderer(EntityRendererManager manager) {
        super(manager);
    }

    @Override
    public ResourceLocation getTextureLocation(PaintingEntity painting) {
        return PlayerContainer.BLOCK_ATLAS;
    }

    @Override
    public void render(PaintingEntity painting, float yaw, float partialTick, MatrixStack poses, IRenderTypeBuffer buffers, int light) {
        super.render(painting, yaw, partialTick, poses, buffers, light);

        // 1. Describe the camera
        ActiveRenderInfo camera = entityRenderDispatcher.camera;
        Vector3d position = toJoml(new Vector3f(camera.getPosition().subtract(painting.position())));
        Vector3d up = toJoml(camera.getUpVector());
        Vector3d forward = toJoml(camera.getLookVector());
        // The camera does not tell its right side, but it is the cross product of the other two
        Viewer viewer = new Viewer(position, forward.cross(up, new Vector3d()), up.negate(new Vector3d()), forward, lens(camera, partialTick));

        // 2. Draw the painting
        boolean glowing = painting.state().style().glow() != PaintingStyle.Glow.OFF;
        PaintingPainter.draw(painting.state(), viewer, new BufferTarget(poses.last(), buffers, glowing ? FULL_BRIGHT : light));
    }

    private static Vector3d toJoml(Vector3f vector) {
        return new Vector3d(vector.x(), vector.y(), vector.z());
    }

    /**
     * A helper function to get the field of view of the main camera
     * <br>The current matrix is only known to OpenGL, so calculate it again like the game does at the start of the frame.
     * This also gives the right result while shader packs draw from the view of the sun
     */
    private static Viewer.Lens lens(ActiveRenderInfo camera, float partialTick) {
        long frame = ClientImages.get().frame();
        if (frame != lensFrame) {
            lensFrame = frame;
            Minecraft client = Minecraft.getInstance();
            client.gameRenderer.getProjectionMatrix(camera, partialTick, true).store(PROJECTION);
            // The first two values on the diagonal
            lens = Viewer.Lens.of(PROJECTION.get(0), PROJECTION.get(5), client.getWindow().getHeight());
        }
        return lens;
    }

    /**
     * Collects the rectangles in the buffers of Minecraft
     */
    private static final class BufferTarget implements PaintingPainter.Target {
        private final MatrixStack.Entry pose;
        private final IRenderTypeBuffer buffers;
        private final int light;
        private IVertexBuilder consumer;
        private TextureAtlasSprite sprite; // null while drawing an image

        private BufferTarget(MatrixStack.Entry pose, IRenderTypeBuffer buffers, int light) {
            this.pose = pose;
            this.buffers = buffers;
            this.light = light;
        }

        @Override
        public void useImage(AtlasTexture texture, boolean transparent) {
            ResourceLocation location = ((PageTexture) texture).location();
            consumer = buffers.getBuffer(transparent ? RenderType.entityTranslucent(location) : RenderType.entitySolid(location));
            sprite = null;
        }

        @Override
        public void useBlock(String id) {
            consumer = buffers.getBuffer(Atlases.solidBlockSheet());
            sprite = GameClient.sprite(id);
        }

        @Override
        public void vertex(double x, double y, double z, double u, double v, Side direction) {
            // The position inside of a block texture goes from 0 to 16 in this version
            float textureU = sprite == null ? (float) u : sprite.getU(u * 16);
            float textureV = sprite == null ? (float) v : sprite.getV(v * 16);
            consumer.vertex(pose.pose(), (float) x, (float) y, (float) z).color(255, 255, 255, 255).uv(textureU, textureV)
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(), direction.x, direction.y, direction.z).endVertex();
        }

        @Override
        public boolean usesShaderPack() {
            return ShaderPacks.inUse();
        }
    }
}
