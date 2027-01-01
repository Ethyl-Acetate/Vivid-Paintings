// `ServerGameTest.java`: Uploads an image and hangs it up on a server without any client classes
package com.vividpaintings.selftest;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        return List.of(new TestFunction("vividpaintings", "vividpaintings.server", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::play));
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
            send(player, new Packets.EditPainting(painting.get().getId(), Optional.of(find(player).id()), style));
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
