// `PaintingRenderer.java`: Passes the rectangles of a painting on to the renderer of this Minecraft version
package com.vividpaintings.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.vividpaintings.client.BlockLook;
import com.vividpaintings.client.tile.AtlasTexture;
import com.vividpaintings.client.tile.PageTexture;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Side;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public class PaintingRenderer extends EntityRenderer<PaintingEntity> {
    // A texture of Minecraft that is completely white
    private static final ResourceLocation WHITE_TEXTURE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // Colors contain the opacity in the highest byte
    private static final int OPAQUE = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;

    // The last known values of the main camera
    private static Viewer.Lens lens = Viewer.Lens.DEFAULT;

    public PaintingRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(PaintingEntity painting) {
        return InventoryMenu.BLOCK_ATLAS;
    }

    @Override
    public void render(PaintingEntity painting, float yaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        super.render(painting, yaw, partialTick, poses, buffers, light);

        // 1. Describe the camera
        lens = Viewer.Lens.of(RenderSystem.getProjectionMatrix(), Minecraft.getInstance().getWindow().getHeight(), lens);
        Camera camera = entityRenderDispatcher.camera;
        Vec3 position = camera.getPosition().subtract(painting.position());
        Viewer viewer = new Viewer(new Vector3d(position.x, position.y, position.z), new Vector3d(camera.getLeftVector()).negate(),
                new Vector3d(camera.getUpVector()).negate(), new Vector3d(camera.getLookVector()), lens);

        // 2. Draw the painting
        boolean glowing = painting.state().style().glow() != PaintingStyle.Glow.OFF;
        PaintingPainter.draw(painting.state(), viewer, new BufferTarget(poses.last(), buffers, glowing ? LightTexture.FULL_BRIGHT : light));
    }

    /**
     * Collects the rectangles in the buffers of Minecraft
     */
    private static final class BufferTarget implements PaintingPainter.Target {
        private final PoseStack.Pose pose;
        private final MultiBufferSource buffers;
        private final int light;
        private VertexConsumer consumer;
        private TextureAtlasSprite sprite; // null if the texture coordinates are already final
        private int color = WHITE;

        private BufferTarget(PoseStack.Pose pose, MultiBufferSource buffers, int light) {
            this.pose = pose;
            this.buffers = buffers;
            this.light = light;
        }

        @Override
        public void useImage(AtlasTexture texture, boolean transparent, boolean smooth) {
            ResourceLocation location = ((PageTexture) texture).location(smooth);
            consumer = buffers.getBuffer(transparent ? RenderType.entityTranslucent(location) : RenderType.entitySolid(location));
            sprite = null;
            color = WHITE;
        }

        /**
         * Minecraft draws the sheets for blocks at the end, after all types it does not know in advance.
         * Something behind a transparent image has to be drawn earlier, so it needs another type
         */
        @Override
        public void useBlock(String id, boolean behindImage) {
            BlockLook look = BlockLook.of(id);
            consumer = buffers.getBuffer(switch (look.layer()) {
                case SOLID -> behindImage ? RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS) : Sheets.solidBlockSheet();
                case CUTOUT -> behindImage ? RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS) : Sheets.cutoutBlockSheet();
                case TRANSLUCENT -> behindImage ? RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS) : Sheets.translucentCullBlockSheet();
            });
            sprite = look.sprite();
            color = OPAQUE | look.color();
        }

        @Override
        public void useColor(int newColor) {
            consumer = buffers.getBuffer(RenderType.entitySolid(WHITE_TEXTURE));
            sprite = null;
            color = OPAQUE | newColor;
        }

        @Override
        public void vertex(double x, double y, double z, double u, double v, Side direction) {
            float textureU = sprite == null ? (float) u : sprite.getU((float) u);
            float textureV = sprite == null ? (float) v : sprite.getV((float) v);
            consumer.addVertex(pose, (float) x, (float) y, (float) z).setColor(color).setUv(textureU, textureV)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, direction.x, direction.y, direction.z);
        }

        @Override
        public boolean usesShaderPack() {
            return ShaderPacks.inUse();
        }
    }
}
