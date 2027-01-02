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
import net.minecraft.util.FastColor;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public class PaintingRenderer extends EntityRenderer<PaintingEntity> {
    // A texture of Minecraft that is completely white
    private static final ResourceLocation WHITE_TEXTURE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    // The opacity of everything that is really there
    static final int OPAQUE = 255;

    // Colors contain the opacity in the highest byte
    private static final int SOLID = 0xFF000000;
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

        // Something translucent behind the painting has to be drawn first
        Camera camera = entityRenderDispatcher.camera;
        int brightness = painting.state().style().glow() != PaintingStyle.Glow.OFF ? LightTexture.FULL_BRIGHT : light;
        if (!TranslucentPaintings.add(painting, camera.getPosition(), brightness)) {
            draw(painting, camera, poses.last(), buffers, brightness, OPAQUE);
        }
    }

    /**
     * Draw a painting at its place in the world, see the other method
     * @param poses An empty one, as Minecraft already knows the direction of the camera
     */
    static void draw(PaintingEntity painting, Camera camera, PoseStack poses, MultiBufferSource buffers, int light, int opacity) {
        Vec3 offset = painting.position().subtract(camera.getPosition());
        poses.translate(offset.x, offset.y, offset.z);
        draw(painting, camera, poses.last(), buffers, light, opacity);
    }

    /**
     * Draw a painting
     * @param pose    Starts at the center of the painting
     * @param opacity How visible it is, from 0 to 255
     */
    private static void draw(PaintingEntity painting, Camera camera, PoseStack.Pose pose, MultiBufferSource buffers, int light, int opacity) {
        // 1. Describe the camera
        lens = Viewer.Lens.of(RenderSystem.getProjectionMatrix(), Minecraft.getInstance().getWindow().getHeight(), lens);
        Vec3 position = camera.getPosition().subtract(painting.position());
        Viewer viewer = new Viewer(new Vector3d(position.x, position.y, position.z), new Vector3d(camera.getLeftVector()).negate(),
                new Vector3d(camera.getUpVector()).negate(), new Vector3d(camera.getLookVector()), lens);

        // 2. Draw the painting
        PaintingPainter.draw(painting, viewer, new BufferTarget(pose, buffers, light, opacity));
    }

    /**
     * Collects the rectangles in the buffers of Minecraft
     */
    private static final class BufferTarget implements PaintingPainter.Target {
        private final PoseStack.Pose pose;
        private final MultiBufferSource buffers;
        private final int light;
        private final int opacity;
        private VertexConsumer consumer;
        private TextureAtlasSprite sprite; // null if the texture coordinates are already final
        private int color = WHITE;

        private BufferTarget(PoseStack.Pose pose, MultiBufferSource buffers, int light, int opacity) {
            this.pose = pose;
            this.buffers = buffers;
            this.light = light;
            this.opacity = opacity;
        }

        /**
         * Helper to get the type for everything where something behind it is visible
         */
        private static RenderType translucent(ResourceLocation texture) {
            // The best graphics setting has its own layer for entities, which it sorts together with the translucent blocks
            return Minecraft.useShaderTransparency() ? RenderType.itemEntityTranslucentCull(texture) : RenderType.entityTranslucent(texture);
        }

        /**
         * Helper to use a color for everything that follows
         * @param argb The color as `0xAARRGGBB`
         */
        private void setColor(int argb) {
            color = FastColor.ARGB32.color(FastColor.ARGB32.alpha(argb) * opacity / OPAQUE, argb);
        }

        @Override
        public void useImage(AtlasTexture texture, boolean transparent, boolean smooth, int color) {
            ResourceLocation location = ((PageTexture) texture).location(smooth);
            consumer = buffers.getBuffer(transparent || opacity < OPAQUE ? translucent(location) : RenderType.entitySolid(location));
            sprite = null;
            setColor(color);
        }

        /**
         * Minecraft draws the sheets for blocks at the end, after all types it does not know in advance.
         * Something behind a transparent image has to be drawn earlier, so it needs another type
         */
        @Override
        public void useBlock(String id, boolean behindImage) {
            BlockLook look = BlockLook.of(id);
            consumer = buffers.getBuffer(opacity < OPAQUE ? translucent(InventoryMenu.BLOCK_ATLAS) : switch (look.layer()) {
                case SOLID -> behindImage ? RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS) : Sheets.solidBlockSheet();
                case CUTOUT -> behindImage ? RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS) : Sheets.cutoutBlockSheet();
                case TRANSLUCENT -> behindImage ? translucent(InventoryMenu.BLOCK_ATLAS) : Sheets.translucentCullBlockSheet();
            });
            sprite = look.sprite();
            setColor(SOLID | look.color());
        }

        @Override
        public void useColor(int newColor) {
            consumer = buffers.getBuffer(opacity < OPAQUE ? translucent(WHITE_TEXTURE) : RenderType.entitySolid(WHITE_TEXTURE));
            sprite = null;
            setColor(SOLID | newColor);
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
