// `ServerGameTest.java`: Uploads an image and hangs it up on a server without any client classes
package com.vividpaintings.selftest;

import com.vividpaintings.entity.BigPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

public final class ServerGameTest {
    // The side length of the image in pixels, small enough that it needs no preview
    private static final int SIZE = 64;

    // The longest time the test can take, in ticks
    private static final int TIMEOUT = 400;

    /**
     * Get all tests, called by the game
     * <br>Unlike with the normal annotation, the name of the structure is the same for all loaders
     */
    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        // Each test is in its own batch, so they never run at the same time
        return List.of(
                new TestFunction("vividpaintings", "vividpaintings.server", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::play),
                new TestFunction("vividpaintings_big", "vividpaintings.big", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::big),
                new TestFunction("vividpaintings_move", "vividpaintings.move", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::move));
    }

    private static void play(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PaintingServer server = PaintingServer.get();
        Path folder = new GameServer(player.server).directory();
        byte[] file = image();
        Artwork artwork = new Artwork(Hash.of(file), "", SIZE, SIZE, false);
        AtomicReference<PaintingEntity> painting = new AtomicReference<>();

        helper.startSequence().thenExecute(() -> {
            // 1. Hang up a painting
            BlockPos wall = helper.absolutePos(new BlockPos(2, 2, 1));
            helper.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            PaintingEntity created = new PaintingEntity(helper.getLevel(), wall.south(), Direction.SOUTH, Direction.UP);
            helper.assertTrue(created.survives() && helper.getLevel().addFreshEntity(created), "The painting can not be placed");
            painting.set(created);
            player.moveTo(wall.getX() + 0.5, wall.getY() - 1, wall.getZ() + 3);

            // 2. Upload an image
            send(player, new Packets.UploadStart(1, artwork, "game test", false, 1, 1, file.length, 0));
        }).thenExecuteAfter(20, () -> send(player, new Packets.UploadChunk(file))).thenWaitUntil(() -> {
            helper.assertTrue(find(player) != null, "The image is not in the gallery");
        }).thenExecute(() -> {
            // 3. Show it on the painting
            PaintingStyle style = PaintingStyle.DEFAULT.withSize(2, 2);
            send(player, new Packets.EditPainting(1, painting.get().getId(), painting.get().block(), Optional.of(find(player).id()), style, false));
            helper.assertTrue(painting.get().state().artwork().equals(artwork), "The painting does not show the image");
            helper.assertTrue(painting.get().state().style().equals(style), "The painting has the wrong size");

            // 4. Save and load it
            CompoundTag tag = painting.get().saveWithoutId(new CompoundTag());
            PaintingEntity loaded = new PaintingEntity(helper.getLevel(), BlockPos.ZERO, Direction.NORTH, Direction.UP);
            loaded.load(tag);
            helper.assertTrue(loaded.state().equals(painting.get().state()), "The painting is different after loading");
            helper.assertTrue(loaded.getBoundingBox().equals(painting.get().getBoundingBox()), "The painting is somewhere else after loading");

            // 5. Delete the image, and break the painting
            send(player, new Packets.GalleryEdit(find(player).id(), Packets.GalleryEdit.Action.DELETE));
            player.attack(painting.get());
            helper.assertTrue(painting.get().isRemoved(), "The painting can not be broken");
        }).thenWaitUntil(() -> {
            helper.assertTrue(find(player) == null, "The image is still in the gallery");
            helper.assertTrue(!exists(folder, artwork.hash()), "The file of the image is still there");
        }).thenExecute(() -> server.playerLeft(player.getUUID())).thenSucceed();
    }

    /**
     * Check that big paintings are found everywhere, also in sections of the world that are far away from their center
     */
    private static void big(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // High enough that nothing else is there, and that it crosses sections in both directions
        BlockPos center = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity big = hangUp(helper, center);
        player.moveTo(center.getX(), center.getY(), center.getZ() + 3);
        AABB small = big.getBoundingBox();
        helper.assertTrue(BigPaintings.of(level).isEmpty(), "A small painting is treated like a big one");

        // 1. Make it as big as possible
        PaintingStyle style = PaintingStyle.DEFAULT.withSize(PaintingStyle.MAX_SIZE, PaintingStyle.MAX_SIZE);
        send(player, new Packets.EditPainting(1, big.getId(), big.block(), Optional.empty(), style, false));
        AABB box = big.getBoundingBox();
        helper.assertTrue(box.getXsize() == PaintingStyle.MAX_SIZE && box.getYsize() == PaintingStyle.MAX_SIZE, "The painting has the wrong size");

        // 2. Search for it at every block, it has to be found exactly once
        for (double x = box.minX + 0.5; x < box.maxX; x++) {
            for (double y = box.minY + 0.5; y < box.maxY; y++) {
                AABB area = AABB.ofSize(new Vec3(x, y, box.minZ), 0.1, 0.1, 0.1);
                String position = " at " + (x - box.minX) + ", " + (y - box.minY);
                helper.assertTrue(level.getEntities((Entity) null, area).equals(List.of(big)), "Not found exactly once" + position);
                helper.assertTrue(level.getEntitiesOfClass(PaintingEntity.class, area).equals(List.of(big)), "Not found by its class" + position);
                helper.assertTrue(level.getEntitiesOfClass(Entity.class, area).equals(List.of(big)), "Not found by another class" + position);
            }
        }

        // 3. Everything that the caller does not want must still be left out
        AABB corner = AABB.ofSize(new Vec3(box.minX + 0.5, box.minY + 0.5, box.minZ), 0.1, 0.1, 0.1);
        helper.assertTrue(level.getEntities(big, corner).isEmpty(), "Found although it is excluded");
        helper.assertTrue(level.getEntities((Entity) null, corner, entity -> false).isEmpty(), "Found although the filter forbids it");
        helper.assertTrue(level.getEntitiesOfClass(Player.class, corner).isEmpty(), "Found although the type is wrong");
        helper.assertTrue(level.getEntities((Entity) null, corner.move(-1, 0, 0)).isEmpty(), "Found outside of the painting");

        // 4. Nothing else can be hung up on it, but directly next to it
        int edge = (int) Math.floor(box.minX);
        BlockPos covered = new BlockPos(edge, (int) Math.floor(box.minY), center.getZ());
        helper.assertTrue(!create(helper, covered).survives(), "A painting can cover a big one");
        PaintingEntity neighbor = hangUp(helper, covered.west());

        // Both of them are in this area, but the caller can ask for only one
        for (int max = 1; max <= 2; max++) {
            List<Entity> limited = new ArrayList<>();
            level.getEntities(EntityTypeTest.forClass(Entity.class), corner.inflate(1, 0, 0), entity -> true, limited, max);
            helper.assertTrue(limited.size() == max, "Wrong number of results");
        }

        // 5. The neighbor has to grow away from the big one. There are enough blocks allowed by default to do that
        player.moveTo(edge, covered.getY(), center.getZ() + 3);
        send(player, new Packets.EditPainting(2, neighbor.getId(), neighbor.block(), Optional.empty(), PaintingStyle.DEFAULT.withSize(3, 1), false));
        helper.assertTrue(neighbor.state().style().width() == 3, "The neighbor did not become bigger");
        helper.assertTrue(neighbor.getBoundingBox().maxX == edge, "The neighbor is not directly next to the big painting");
        // Too big to go anywhere
        send(player, new Packets.EditPainting(3, neighbor.getId(), neighbor.block(), Optional.empty(), PaintingStyle.DEFAULT.withSize(12, 1), false));
        helper.assertTrue(neighbor.state().style().width() == 3, "The neighbor covers the big painting");

        // 6. The list has to follow every change
        player.moveTo(center.getX(), center.getY(), center.getZ() + 3);
        send(player, new Packets.EditPainting(4, big.getId(), big.block(), Optional.empty(), PaintingStyle.DEFAULT, false));
        helper.assertTrue(big.getBoundingBox().equals(small) && BigPaintings.of(level).isEmpty(), "The painting is still treated like a big one");
        send(player, new Packets.EditPainting(5, big.getId(), big.block(), Optional.empty(), style, false));
        helper.assertTrue(!BigPaintings.of(level).isEmpty(), "The painting is not treated like a big one again");
        big.discard();
        neighbor.discard();
        helper.assertTrue(BigPaintings.of(level).isEmpty(), "The painting is still in the list after removing it");
        PaintingServer.get().playerLeft(player.getUUID());
        helper.succeed();
    }

    /**
     * Check that a painting hangs on another block after moving it, and only depends on this one
     */
    private static void move(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // 1. Hang it up at a wall that is 4 blocks wide
        BlockPos start = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity painting = hangUp(helper, start);
        for (int i = 1; i <= 3; i++) {
            level.setBlockAndUpdate(start.north().east(i), Blocks.STONE.defaultBlockState());
        }
        player.moveTo(start.getX() + 2, start.getY(), start.getZ() + 3);

        // 2. Move it by 2.25 blocks
        double x = painting.getX();
        send(player, new Packets.EditPainting(1, painting.getId(), painting.block(), Optional.empty(), PaintingStyle.DEFAULT.withOffset(36, 0), true));
        helper.assertTrue(painting.getX() == x + 2.25, "The painting is at the wrong place");
        helper.assertTrue(painting.getPos().equals(start.east(2)) && painting.state().style().offsetX() == 4, "The painting hangs on the wrong block");

        // 3. Saving keeps the new block
        PaintingEntity loaded = new PaintingEntity(level, BlockPos.ZERO, Direction.NORTH, Direction.UP);
        loaded.load(painting.saveWithoutId(new CompoundTag()));
        helper.assertTrue(loaded.getPos().equals(painting.getPos()) && loaded.getBoundingBox().equals(painting.getBoundingBox()), "It is somewhere else after loading");

        // 4. The end of the wall
        send(player, new Packets.EditPainting(2, painting.getId(), painting.block(), Optional.empty(), PaintingStyle.DEFAULT.withOffset(32, 0), true));
        helper.assertTrue(painting.getX() == x + 2.25, "The painting hangs in the air");

        // 5. Only the block it hangs on is important
        level.removeBlock(start.north(), false);
        level.removeBlock(start.north().east(3), false);
        helper.assertTrue(painting.survives(), "The painting needs a block it does not hang on");
        level.removeBlock(start.north().east(2), false);
        helper.assertTrue(!painting.survives(), "The painting does not need the block it hangs on");
        painting.discard();
        PaintingServer.get().playerLeft(player.getUUID());
        helper.succeed();
    }

    /**
     * Helper to create a painting and the block behind it, without adding it to the world
     */
    private static PaintingEntity create(GameTestHelper helper, BlockPos pos) {
        helper.getLevel().setBlockAndUpdate(pos.north(), Blocks.STONE.defaultBlockState());
        return new PaintingEntity(helper.getLevel(), pos, Direction.SOUTH, Direction.UP);
    }

    private static PaintingEntity hangUp(GameTestHelper helper, BlockPos pos) {
        PaintingEntity painting = create(helper, pos);
        helper.assertTrue(painting.survives() && helper.getLevel().addFreshEntity(painting), "The painting can not be placed at " + pos);
        return painting;
    }

    /**
     * Let the server handle a packet as if the player sent it
     */
    private static void send(ServerPlayer player, Packet packet) {
        PaintingServer.get().receive(new GameUser(player), Protocol.encode(packet));
    }

    /**
     * Helper to search for the uploaded image
     * @return the entry if found, null if not
     */
    private static GalleryEntry find(ServerPlayer player) {
        return PaintingServer.get().gallery().search(player.getUUID(), true, false, "game test").stream().findFirst().orElse(null);
    }

    private static byte[] image() {
        int[] pixels = new int[SIZE * SIZE];
        Arrays.setAll(pixels, i -> 0xFF000000 | i * 999);
        try {
            return ImageCodec.encodePng(new PixelBuffer(SIZE, SIZE, pixels));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean exists(Path folder, String hash) {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.anyMatch(path -> path.getFileName().toString().startsWith(hash));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
