// `PaintingRenderer.java`: Draws paintings, the image is put together from tiles that match the current view
package com.vividpaintings.client.render;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.vertex.IVertexBuilder;
import com.vividpaintings.Artwork;
import com.vividpaintings.client.tile.ClientImage;
import com.vividpaintings.client.tile.ClientImages;
import com.vividpaintings.client.tile.Tile;
import com.vividpaintings.client.tile.TileSelector;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingStyle;
import com.vividpaintings.image.Pyramid;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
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
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.math.vector.Vector3f;
import net.minecraft.util.registry.Registry;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class PaintingRenderer extends EntityRenderer<PaintingEntity> {
    // How far things lie behind the image, in blocks
    private static final double RECESS = 0.004;

    // How far the frame stands out in front of the image
    private static final double FRAME_DEPTH = 1 / 32.0;

    // Loading order, tiles that cover a big area go first so there is always something to show
    private static final double PRIORITY_ROOT = -1000;
    private static final double PRIORITY_PARENT = 1000;

    private static final int FULL_BRIGHT = LightTexture.pack(15, 15);

    // The field of view, calculated once per frame
    private static final FloatBuffer PROJECTION = BufferUtils.createFloatBuffer(16);
    private static long projectionFrame;
    private static double pixelsAtOne;
    private static double halfWidth;
    private static double halfHeight;

    /**
     * A part of the image and the tile it is drawn with
     */
    private record Part(Tile tile, int level, int tx, int ty) {
    }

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

        PaintingStyle style = painting.getStyle();
        Artwork artwork = painting.getArtwork();
        PaintingLayout layout = PaintingLayout.of(artwork, style);
        Drawer drawer = new Drawer(poses.last(), painting, style.glowing() ? FULL_BRIGHT : light);

        double back = -PaintingEntity.THICKNESS / 2;
        double front = PaintingEntity.THICKNESS / 2;
        if (style.flat()) {
            // Stay in front of the wall, the depth buffer gets less precise in the distance
            front = back + Math.max(0.003, entityRenderDispatcher.distanceToSqr(painting) / 200000);
        }

        // 1. Get the visible parts of the image
        List<Part> parts = new ArrayList<>();
        ClientImage image = artwork.isBlank() ? null : ClientImages.get().use(artwork);
        if (image != null && image.finestLevel() >= 0) {
            collectParts(painting, image, layout, front, partialTick, parts);
        }

        // 2. Draw the image
        double left = -layout.width() / 2;
        double top = layout.height() / 2;
        double blocksPerPixel = layout.width() / artwork.width();
        for (Part part : parts) {
            RenderType type = artwork.alpha() ? RenderType.entityTranslucent(part.tile.texture()) : RenderType.entitySolid(part.tile.texture());
            drawer.start(buffers.getBuffer(type));
            drawPart(drawer, part, artwork, left, top, blocksPerPixel, front);
        }
        if (style.flat()) return;

        // 3. Draw the canvas behind it
        double halfWidth = layout.width() / 2;
        double halfHeight = layout.height() / 2;
        boolean covered = !parts.isEmpty() && !artwork.alpha();
        drawer.start(buffers.getBuffer(Atlases.solidBlockSheet()));
        TextureAtlasSprite canvas = sprite(Blocks.WHITE_WOOL);
        drawer.box(canvas, -halfWidth, -halfHeight, back, halfWidth, halfHeight, parts.isEmpty() ? front : front - RECESS, !covered);

        // Where tiles of different sizes meet, tiny gaps can appear. Put the coarsest version of the image behind them
        if (covered && parts.size() > 1) {
            int root = Pyramid.topLevel(artwork.width(), artwork.height());
            Tile tile = ClientImages.get().tiles().want(image, root, 0, 0, PRIORITY_ROOT, ClientImages.get().frame());
            if (tile.isReady()) {
                drawer.start(buffers.getBuffer(RenderType.entitySolid(tile.texture())));
                drawPart(drawer, new Part(tile, root, 0, 0), artwork, left, top, blocksPerPixel, front - RECESS);
            }
        }

        // 4. Draw the frame around it
        if (style.hasFrame()) {
            drawer.start(buffers.getBuffer(Atlases.solidBlockSheet()));
            TextureAtlasSprite wood = sprite(Registry.BLOCK.get(new ResourceLocation(style.frame())));
            double w = PaintingStyle.FRAME_WIDTH;
            double depth = front + FRAME_DEPTH;
            drawer.box(wood, -halfWidth - w, halfHeight, back, halfWidth + w, halfHeight + w, depth, true);
            drawer.box(wood, -halfWidth - w, -halfHeight - w, back, halfWidth + w, -halfHeight, depth, true);
            drawer.box(wood, -halfWidth - w, -halfHeight, back, -halfWidth, halfHeight, depth, true);
            drawer.box(wood, halfWidth, -halfHeight, back, halfWidth + w, halfHeight, depth, true);
        }
    }

    /**
     * Get the texture of a block
     */
    public static TextureAtlasSprite sprite(Block block) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(block.defaultBlockState());
    }

    /**
     * A helper function to find the tiles that are needed for the current view
     */
    private void collectParts(PaintingEntity painting, ClientImage image, PaintingLayout layout, double front, float partialTick, List<Part> parts) {
        ClientImages images = ClientImages.get();
        Artwork artwork = image.artwork();
        TileSelector.View view = createView(painting, layout, front, partialTick);
        double blocksPerPixel = layout.width() / artwork.width();

        // The coarsest tile is always kept, as it can stand in for every other tile
        images.tiles().want(image, Pyramid.topLevel(artwork.width(), artwork.height()), 0, 0, PRIORITY_ROOT, images.frame());

        boolean sharp = TileSelector.select(artwork.width(), artwork.height(), layout.width(), image.finestLevel(), view, (level, tx, ty) -> {
            double size = ((long) Pyramid.TILE << level) * blocksPerPixel;
            double distance = Math.sqrt(square((tx + 0.5) * size - view.position().x) + square((ty + 0.5) * size - view.position().y) + square(view.position().z));

            Tile tile = images.tiles().get(image, level, tx, ty, distance, images.frame());
            if (tile != null) {
                parts.add(new Part(tile, level, tx, ty));
            }
            // Also load the next coarser tile, so nothing gets blurry for a moment when walking away
            if (level < Pyramid.topLevel(artwork.width(), artwork.height())) {
                images.tiles().want(image, level + 1, tx >> 1, ty >> 1, PRIORITY_PARENT + distance, images.frame());
            }
        });
        if (!sharp) {
            images.needOriginal(image, view.position().z);
        }

        // Switching between textures is expensive, so draw everything of one texture at once
        parts.sort(Comparator.comparing(part -> part.tile.texture()));
    }

    private static double square(double value) {
        return value * value;
    }

    /**
     * Helper to describe the camera as seen from the image
     */
    private TileSelector.View createView(PaintingEntity painting, PaintingLayout layout, double front, float partialTick) {
        ActiveRenderInfo camera = entityRenderDispatcher.camera;
        updateProjection(camera, partialTick);

        Vector3d position = camera.getPosition().subtract(painting.position());
        Vector3d right = Vector3d.atLowerCornerOf(painting.getRight().getNormal());
        Vector3d up = Vector3d.atLowerCornerOf(painting.getTop().getNormal());
        Vector3d normal = Vector3d.atLowerCornerOf(painting.getFacing().getNormal());
        org.joml.Vector3d eye = toImage(position, right, up, normal).add(layout.width() / 2, layout.height() / 2, -front);

        // The camera does not tell its left side, but it is the cross product of the other two
        Vector3d cameraUp = new Vector3d(camera.getUpVector());
        Vector3d cameraForward = new Vector3d(camera.getLookVector());
        Vector3d cameraLeft = cameraUp.cross(cameraForward);
        return new TileSelector.View(eye, toImage(cameraLeft, right, up, normal).negate(), toImage(cameraUp, right, up, normal).negate(),
                toImage(cameraForward, right, up, normal), halfWidth, halfHeight, pixelsAtOne * ClientImages.get().tiles().detail());
    }

    /**
     * A helper function to get the field of view of the main camera
     * <br>The current matrix is only known to OpenGL, so calculate it again like the game does at the start of the frame.
     * This also gives the right result while shader packs draw from the view of the sun
     */
    private static void updateProjection(ActiveRenderInfo camera, float partialTick) {
        long frame = ClientImages.get().frame();
        if (frame == projectionFrame) return;

        projectionFrame = frame;
        Minecraft client = Minecraft.getInstance();
        client.gameRenderer.getProjectionMatrix(camera, partialTick, true).store(PROJECTION);
        // The first two values on the diagonal
        double scaleX = PROJECTION.get(0);
        double scaleY = PROJECTION.get(5);
        pixelsAtOne = scaleY * client.getWindow().getHeight() / 2.0;
        halfWidth = Math.atan(1 / scaleX);
        halfHeight = Math.atan(1 / scaleY);
    }

    /**
     * Helper to convert a direction in the world to the directions of the image
     */
    private static org.joml.Vector3d toImage(Vector3d vector, Vector3d right, Vector3d up, Vector3d normal) {
        return new org.joml.Vector3d(vector.dot(right), -vector.dot(up), vector.dot(normal));
    }

    /**
     * A helper function to draw a part of the image, the tile can also be a coarser one that covers more than this part
     */
    private static void drawPart(Drawer drawer, Part part, Artwork artwork, double left, double top, double blocksPerPixel, double depth) {
        long span = (long) Pyramid.TILE << part.level;
        double x0 = part.tx * span;
        double y0 = part.ty * span;
        double x1 = Math.min(artwork.width(), x0 + span);
        double y1 = Math.min(artwork.height(), y0 + span);
        drawer.image(left + x0 * blocksPerPixel, top - y1 * blocksPerPixel, left + x1 * blocksPerPixel, top - y0 * blocksPerPixel, depth,
                part.tile.u(x0), part.tile.v(y0), part.tile.u(x1), part.tile.v(y1));
    }

    /**
     * Draws rectangles in the coordinates of a painting, `a` goes to the right, `b` up and `c` away from the wall
     */
    private static final class Drawer {
        private final MatrixStack.Entry pose;
        private final Vector3d right;
        private final Vector3d up;
        private final Vector3d normal;
        private final int light;
        private final Vector3f imageNormal;
        private IVertexBuilder consumer;

        private Drawer(MatrixStack.Entry pose, PaintingEntity painting, int light) {
            this.pose = pose;
            this.right = Vector3d.atLowerCornerOf(painting.getRight().getNormal());
            this.up = Vector3d.atLowerCornerOf(painting.getTop().getNormal());
            this.normal = Vector3d.atLowerCornerOf(painting.getFacing().getNormal());
            this.light = light;
            // Minecraft darkens surfaces depending on their direction, which would change the colors of the image.
            // Only surfaces that point up keep their colors, but shader packs need the real direction
            this.imageNormal = ShaderPacks.inUse() ? new Vector3f(normal) : new Vector3f(0, 1, 0);
        }

        private void start(IVertexBuilder consumer) {
            this.consumer = consumer;
        }

        /**
         * Draw a part of the image
         */
        private void image(double a0, double b0, double a1, double b1, double c, float u0, float v0, float u1, float v1) {
            vertex(a0, b0, c, u0, v1, imageNormal);
            vertex(a1, b0, c, u1, v1, imageNormal);
            vertex(a1, b1, c, u1, v0, imageNormal);
            vertex(a0, b1, c, u0, v0, imageNormal);
        }

        /**
         * Draw a box with the texture of a block, which repeats after each block
         * @param front Whether to draw the front side
         */
        private void box(TextureAtlasSprite sprite, double a0, double b0, double c0, double a1, double b1, double c1, boolean front) {
            Vector3f forward = new Vector3f(normal);
            Vector3f toRight = new Vector3f(right);
            Vector3f toTop = new Vector3f(up);
            Vector3f backward = new Vector3f(normal.reverse());
            Vector3f toLeft = new Vector3f(right.reverse());
            Vector3f toBottom = new Vector3f(up.reverse());

            for (double a = a0; a < a1; a++) {
                double endA = Math.min(a + 1, a1);
                float width = (float) (endA - a);
                for (double b = b0; b < b1; b++) {
                    double endB = Math.min(b + 1, b1);
                    float height = (float) (endB - b);
                    if (front) {
                        quad(sprite, width, height, forward, a, b, c1, endA, b, c1, endA, endB, c1, a, endB, c1);
                    }
                    quad(sprite, width, height, backward, endA, b, c0, a, b, c0, a, endB, c0, endA, endB, c0);
                }
            }

            float depth = (float) (c1 - c0);
            for (double a = a0; a < a1; a++) {
                double endA = Math.min(a + 1, a1);
                float width = (float) (endA - a);
                quad(sprite, width, depth, toTop, a, b1, c1, endA, b1, c1, endA, b1, c0, a, b1, c0);
                quad(sprite, width, depth, toBottom, a, b0, c0, endA, b0, c0, endA, b0, c1, a, b0, c1);
            }
            for (double b = b0; b < b1; b++) {
                double endB = Math.min(b + 1, b1);
                float height = (float) (endB - b);
                quad(sprite, depth, height, toRight, a1, b, c1, a1, b, c0, a1, endB, c0, a1, endB, c1);
                quad(sprite, depth, height, toLeft, a0, b, c0, a0, b, c1, a0, endB, c1, a0, endB, c0);
            }
        }

        /**
         * Helper to draw a rectangle, starts at the bottom left and goes counterclockwise
         */
        private void quad(TextureAtlasSprite sprite, float width, float height, Vector3f direction,
                          double a0, double b0, double c0, double a1, double b1, double c1,
                          double a2, double b2, double c2, double a3, double b3, double c3) {
            float u0 = sprite.getU(0);
            float v0 = sprite.getV(0);
            // The position inside of a texture goes from 0 to 16 in this version
            float u1 = sprite.getU(width * 16);
            float v1 = sprite.getV(height * 16);
            vertex(a0, b0, c0, u0, v1, direction);
            vertex(a1, b1, c1, u1, v1, direction);
            vertex(a2, b2, c2, u1, v0, direction);
            vertex(a3, b3, c3, u0, v0, direction);
        }

        private void vertex(double a, double b, double c, float u, float v, Vector3f direction) {
            float x = (float) (right.x * a + up.x * b + normal.x * c);
            float y = (float) (right.y * a + up.y * b + normal.y * c);
            float z = (float) (right.z * a + up.z * b + normal.z * c);
            consumer.vertex(pose.pose(), x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light).normal(pose.normal(), direction.x(), direction.y(), direction.z()).endVertex();
        }
    }
}
