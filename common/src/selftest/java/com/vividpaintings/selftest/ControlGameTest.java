// `ControlGameTest.java`: Tests everything that controls paintings without a menu, like clicks, comparators and commands
package com.vividpaintings.selftest;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.image.Hash;
import com.vividpaintings.network.Packets;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.SlidePosition;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.QuotaLimit;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public final class ControlGameTest {
    // The longest time a test can take, in ticks
    private static final int TIMEOUT = 600;

    // Enough time for a comparator to notice a change, and until another image can be shown, in ticks
    private static final int WAIT = 10;

    // A comparator needs two ticks, and it can take two more until a slideshow looks at its redstone signal
    private static final int MAX_DELAY = 4;

    // The half width of the area with comparators, the painting between them covers one block to each side
    private static final int SIDE = 2;

    /**
     * Get all tests, called by the game
     */
    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return List.of(
                new TestFunction("vividpaintings_comparators", "vividpaintings.comparators", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ControlGameTest::comparators),
                new TestFunction("vividpaintings_clicks", "vividpaintings.clicks", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ControlGameTest::clicks),
                new TestFunction("vividpaintings_locks", "vividpaintings.locks", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ControlGameTest::locks),
                new TestFunction("vividpaintings_visible", "vividpaintings.visible", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ControlGameTest::visible),
                new TestFunction("vividpaintings_commands", "vividpaintings.commands", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ControlGameTest::commands));
    }

    /**
     * Read the number of the visible image in all modes, and after the painting was moved, unloaded and broken
     */
    private static void comparators(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.CREATIVE);
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        BlockPos other = pos.east(8);
        // The world only updates the area of the test, and the other place can be in the next chunk
        ChunkPos chunk = new ChunkPos(other);
        level.setChunkForced(chunk.x, chunk.z, true);
        buildComparators(level, pos);
        buildComparators(level, other);
        PaintingEntity painting = ServerGameTest.hangUp(helper, pos, player);
        painting.setState(painting.state().withData(ServerGameTest.slideshow(5, Slideshow.Mode.STILL)));
        player.moveTo(pos.getX(), pos.getY(), pos.getZ() + 3);
        // While this is true, the comparators have to follow the timer
        boolean[] timer = new boolean[1];
        int[] late = new int[1];
        helper.onEachTick(() -> {
            late[0] = !timer[0] || output(level, pos) == painting.page() ? 0 : late[0] + 1;
            helper.assertTrue(late[0] <= MAX_DELAY, "The comparator does not follow the timer");
        });

        // 1. Turn the pages
        GameTestSequence sequence = helper.startSequence();
        sequence.thenExecuteAfter(WAIT, () -> expectOutputs(helper, pos, 0, "on the first page"));
        for (int i = 1; i <= 5; i++) {
            int expected = i % 5;
            sequence.thenExecute(() -> player.interactOn(painting, InteractionHand.MAIN_HAND))
                    .thenExecuteAfter(WAIT, () -> expectOutputs(helper, pos, expected, "after turning the page"));
        }

        // 2. Both redstone modes. The signal in the wall itself must not be read
        sequence.thenExecute(() -> {
            painting.setState(painting.state().withData(ServerGameTest.slideshow(5, Slideshow.Mode.SIGNAL)));
            level.setBlockAndUpdate(pos.north().above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, pos, 4, "with a strong signal");
            level.removeBlock(pos.north().above(), false);
        }).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, pos, 0, "without a signal");
            painting.setState(painting.state().withData(ServerGameTest.slideshow(5, Slideshow.Mode.PULSE)));
        }).thenExecuteAfter(WAIT, () -> level.setBlockAndUpdate(pos.north().above(), Blocks.REDSTONE_BLOCK.defaultBlockState())).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, pos, 1, "after a pulse");
            level.removeBlock(pos.north().above(), false);

            // 3. The timer, which sends nothing to the clients
            painting.setState(painting.state().withData(ServerGameTest.slideshow(5, Slideshow.Mode.TIMER)));
        }).thenExecuteAfter(WAIT, () -> timer[0] = true).thenExecuteAfter(110, () -> {
            timer[0] = false;
            helper.assertTrue(painting.slidePosition().equals(SlidePosition.START), "The server sends the images of a timer");

            // 4. Move it, the old comparators have to notice this as well
            painting.setState(painting.state().withData(ServerGameTest.slideshow(5, Slideshow.Mode.STILL)));
        }).thenExecuteAfter(WAIT, () -> painting.showPage(3)).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, pos, 3, "before moving the painting");
            painting.place(new GridPos(other.getX(), other.getY(), other.getZ()), painting.state());
        }).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, pos, 0, "at the old place");
            expectOutputs(helper, other, 3, "at the new place");

            // 5. The chunk is unloaded, and something lets the comparators look for the painting too early after it was loaded again
            CompoundTag tag = painting.saveWithoutId(new CompoundTag());
            painting.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            helper.assertTrue(output(level, other) == 3, "The comparator forgets its signal");
            updateComparators(level, other);
            PaintingEntity loaded = new PaintingEntity(level, BlockPos.ZERO, Direction.NORTH, Direction.UP);
            loaded.load(tag);
            helper.runAfterDelay(WAIT, () -> {
                expectOutputs(helper, other, 0, "without the painting");
                helper.assertTrue(level.addFreshEntity(loaded), "The painting can not be loaded again");
            });
        }).thenExecuteAfter(3 * WAIT, () -> {
            expectOutputs(helper, other, 3, "after loading the painting again");

            // 6. Break it
            PaintingEntity loaded = (PaintingEntity) level.getEntity(painting.getUUID());
            player.attack(loaded);
            helper.assertTrue(loaded.isRemoved(), "The painting can not be broken");
        }).thenExecuteAfter(WAIT, () -> {
            expectOutputs(helper, other, 0, "after breaking the painting");

            // 7. Item frames still work like before
            ItemFrame frame = new ItemFrame(level, other, Direction.SOUTH);
            level.addFreshEntity(frame);
            frame.setItem(new ItemStack(Items.STONE));
            frame.setRotation(3);
        }).thenExecuteAfter(WAIT, () -> {
            helper.assertTrue(output(level, other) == 4, "The comparator can not read an item frame anymore");
            level.getEntitiesOfClass(ItemFrame.class, helper.getBounds().inflate(60)).forEach(Entity::discard);
            clear(level, pos);
            clear(level, other);
            level.setChunkForced(chunk.x, chunk.z, false);
            ServerGameTest.leave(player);
        }).thenSucceed();
    }

    /**
     * Helper to build a wall and a row of comparators behind it
     * @param pos Where the center of the painting is going to be
     */
    private static void buildComparators(ServerLevel level, BlockPos pos) {
        BlockState comparator = Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.SOUTH);
        for (int x = -SIDE; x <= SIDE; x++) {
            level.setBlockAndUpdate(pos.north().east(x), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.north(2).east(x).below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.north(2).east(x), comparator);
        }
    }

    /**
     * Helper to remove everything that `buildComparators` has built
     */
    private static void clear(ServerLevel level, BlockPos pos) {
        for (int x = -SIDE; x <= SIDE; x++) {
            level.removeBlock(pos.north(2).east(x), false);
            level.removeBlock(pos.north(2).east(x).below(), false);
            level.removeBlock(pos.north().east(x), false);
        }
    }

    /**
     * Helper to let all comparators check their signal, like a change of a block next to them
     */
    private static void updateComparators(ServerLevel level, BlockPos pos) {
        for (int x = -SIDE; x <= SIDE; x++) {
            level.neighborChanged(pos.north(2).east(x), Blocks.STONE, pos.north().east(x));
        }
    }

    /**
     * Helper to read the signal of the comparator behind a position
     */
    private static int output(ServerLevel level, BlockPos pos) {
        return ((ComparatorBlockEntity) level.getBlockEntity(pos.north(2))).getOutputSignal();
    }

    /**
     * Helper to check a whole row of comparators, only the three in the middle are behind the painting
     */
    private static void expectOutputs(GameTestHelper helper, BlockPos pos, int expected, String situation) {
        for (int x = -SIDE; x <= SIDE; x++) {
            int signal = output(helper.getLevel(), pos.east(x));
            int wanted = Math.abs(x) <= 1 ? expected : 0;
            helper.assertTrue(signal == wanted, "Signal " + signal + " instead of " + wanted + " at comparator " + x + " " + situation);
        }
    }

    /**
     * Turn the pages of a slideshow with an empty hand, also as a player who may not do anything else
     */
    private static void clicks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        guest.setGameMode(GameType.ADVENTURE);
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity painting = ServerGameTest.hangUp(helper, pos, owner);
        guest.moveTo(pos.getX(), pos.getY(), pos.getZ() + 3);
        change(painting, Slideshow.of(Slideshow.Mode.STILL, 20));

        helper.startSequence().thenExecuteAfter(WAIT, () -> {
            // 1. The next page, but not faster than the setting allows
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            expectPage(helper, painting, 1, "after two fast clicks");
        }).thenExecuteAfter(WAIT, () -> {
            // 2. Everything that is no click with an empty main hand
            guest.interactOn(painting, InteractionHand.OFF_HAND);
            guest.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            guest.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            guest.setShiftKeyDown(true);
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            guest.setShiftKeyDown(false);
            expectPage(helper, painting, 1, "without a click with an empty hand");

            // 3. Locked slideshows can still be used
            painting.setState(painting.state().withData(painting.state().data().withLocked(true)));
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            expectPage(helper, painting, 2, "after a click on a locked painting");

            // 4. The page is saved
            PaintingEntity loaded = new PaintingEntity(level, BlockPos.ZERO, Direction.NORTH, Direction.UP);
            loaded.load(painting.saveWithoutId(new CompoundTag()));
            helper.assertTrue(loaded.page() == 2 && loaded.state().equals(painting.state()), "The page is different after loading");
        }).thenExecuteAfter(WAIT, () -> {
            // 5. It can be forbidden, and redstone always decides on its own
            change(painting, Slideshow.of(Slideshow.Mode.STILL, 20).withClickable(false));
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            expectPage(helper, painting, 2, "although clicks are forbidden");
            change(painting, Slideshow.of(Slideshow.Mode.PULSE, 20));
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            expectPage(helper, painting, 2, "although redstone decides");

            // 6. A single image has no other page
            PaintingData data = painting.state().data();
            painting.setState(painting.state().withData(data.withSlides(data.slides().subList(0, 1), Slideshow.of(Slideshow.Mode.STILL, 20))));
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            expectPage(helper, painting, 0, "with a single image");
            painting.setState(painting.state().withData(ServerGameTest.slideshow(4, Slideshow.Mode.TIMER)));
        }).thenIdle(WAIT).thenWaitUntil(() -> {
            // Right after the timer changed the page a click would be too early
            helper.assertTrue(level.getGameTime() % 20 == 10, "It is not the middle of the interval");
        }).thenExecute(() -> {
            // 7. A timer starts again with the new page
            int before = painting.page();
            guest.interactOn(painting, InteractionHand.MAIN_HAND);
            long now = level.getGameTime();
            helper.assertTrue(painting.slidePosition().since() == now, "The clients do not know when the page was turned");
            expectPage(helper, painting, (before + 1) % 4, "after a click on a timer");
            helper.runAfterDelay(19, () -> expectPage(helper, painting, (before + 1) % 4, "just before the end of the interval"));
            helper.runAfterDelay(20, () -> expectPage(helper, painting, (before + 2) % 4, "after the interval"));
            // Loading it must not change anything either
            helper.runAfterDelay(25, () -> {
                PaintingEntity loaded = new PaintingEntity(level, BlockPos.ZERO, Direction.NORTH, Direction.UP);
                loaded.load(painting.saveWithoutId(new CompoundTag()));
                helper.assertTrue(loaded.page() == painting.page() && loaded.slidePosition().equals(painting.slidePosition()), "The timer is different after loading");
            });
        }).thenExecuteAfter(3 * WAIT, () -> {
            painting.discard();
            ServerGameTest.leave(owner);
            ServerGameTest.leave(guest);
        }).thenSucceed();
    }

    /**
     * Helper to show four images with certain settings
     */
    private static void change(PaintingEntity painting, Slideshow settings) {
        List<Slide> slides = ServerGameTest.slideshow(4, settings.mode()).slides();
        painting.setState(painting.state().withData(painting.state().data().withUpgrade(PaintingData.Upgrade.SLIDESHOW).withSlides(slides, settings)));
    }

    /**
     * Helper to check which image is visible
     */
    private static void expectPage(GameTestHelper helper, PaintingEntity painting, int expected, String situation) {
        helper.assertTrue(painting.page() == expected, "Page " + painting.page() + " instead of " + expected + " is visible " + situation);
    }

    /**
     * Lock a painting, then only the wand of its owner can unlock it, but it can still be broken
     */
    private static void locks(GameTestHelper helper) {
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity painting = ServerGameTest.hangUp(helper, pos, owner);
        for (ServerPlayer player : List.of(owner, guest)) {
            player.moveTo(pos.getX(), pos.getY(), pos.getZ() + 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.wandItem()));
            ServerGameTest.send(player, new Packets.WandMode(1, Wand.Mode.LOCK));
        }

        // 1. Only the owner can change the lock
        guest.interactOn(painting, InteractionHand.MAIN_HAND);
        helper.assertTrue(!painting.state().data().locked(), "Everyone can lock the painting");
        owner.interactOn(painting, InteractionHand.MAIN_HAND);
        helper.assertTrue(painting.state().data().locked(), "The painting can not be locked");
        guest.interactOn(painting, InteractionHand.MAIN_HAND);
        ServerGameTest.send(owner, new Packets.EditPainting(1, painting.getId(), painting.block(), Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
        helper.assertTrue(painting.state().data().locked() && painting.state().style().width() == 1, "The lock does not work");

        // 2. Dragging does not even start
        ServerGameTest.send(owner, new Packets.WandMode(1, Wand.Mode.SCALE));
        owner.interactOn(painting, InteractionHand.MAIN_HAND);
        helper.assertTrue(!owner.isUsingItem(), "A locked painting can be dragged");
        ServerGameTest.send(owner, new Packets.WandMode(1, Wand.Mode.LOCK));
        owner.interactOn(painting, InteractionHand.MAIN_HAND);
        helper.assertTrue(!painting.state().data().locked(), "The painting can not be unlocked");
        ServerGameTest.send(owner, new Packets.WandMode(1, Wand.Mode.SCALE));
        owner.interactOn(painting, InteractionHand.MAIN_HAND);
        helper.assertTrue(owner.isUsingItem(), "The painting can not be scaled");
        owner.stopUsingItem();

        // 3. A lock does not protect it from being broken, and the item forgets it
        painting.setState(painting.state().withData(painting.state().data().withLocked(true)));
        helper.assertTrue(!PaintingItem.dataOf(painting.getPickResult()).locked(), "The item is locked");
        guest.attack(painting);
        helper.assertTrue(painting.isRemoved(), "A locked painting can not be broken");
        ServerGameTest.leave(owner);
        ServerGameTest.leave(guest);
        helper.succeed();
    }

    /**
     * Players can download the images of items they can see, as they are shown in the tooltip
     */
    private static void visible(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        GameUser user = new GameUser(player);
        Artwork artwork = new Artwork(Hash.of(new byte[]{1, 2}), Hash.of(new byte[]{1, 3}), 3000, 2000, false);
        ItemStack stack = PaintingItem.stackOf(PaintingData.DEFAULT.withArtwork(artwork));
        List<String> files = artwork.files();
        helper.assertTrue(files.size() == 2 && files.stream().noneMatch(user::sees), "The image is visible although it does not exist");

        // 1. In the inventory
        player.getInventory().setItem(20, stack.copy());
        helper.assertTrue(files.stream().allMatch(user::sees), "An item in the inventory is not visible");
        helper.assertTrue(!user.sees(Hash.of(new byte[]{1, 4})), "Another image is visible as well");
        player.getInventory().clearContent();

        // 2. In a chest, but only while it is open
        SimpleContainer chest = new SimpleContainer(27);
        chest.setItem(5, stack.copy());
        helper.assertTrue(files.stream().noneMatch(user::sees), "An item in a closed chest is visible");
        player.containerMenu = ChestMenu.threeRows(1, player.getInventory(), chest);
        helper.assertTrue(files.stream().allMatch(user::sees), "An item in an open chest is not visible");

        // 3. At the mouse
        chest.clearContent();
        player.containerMenu.setCarried(stack.copy());
        helper.assertTrue(files.stream().allMatch(user::sees), "An item at the mouse is not visible");
        player.containerMenu = player.inventoryMenu;
        helper.assertTrue(files.stream().noneMatch(user::sees), "The image is still visible");
        ServerGameTest.leave(player);
        helper.succeed();
    }

    /**
     * Change paintings with a command, also with a command block whose result is read by a comparator
     */
    private static void commands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity first = ServerGameTest.hangUp(helper, pos, owner);
        PaintingEntity second = ServerGameTest.hangUp(helper, pos.east(8), owner);
        CommandSourceStack console = level.getServer().createCommandSourceStack();
        String near = "@e[type=vividpaintings:painting,x=" + pos.getX() + ",y=" + pos.getY() + ",z=" + pos.getZ() + ",distance=..20]";

        // 1. A single painting, which can also be locked
        first.setState(first.state().withData(first.state().data().withLocked(true)));
        List<String> answers = ServerGameTest.run(console, "edit " + first.getUUID() + " size 3 2");
        helper.assertTrue(first.state().style().width() == 3 && first.state().style().height() == 2 && answers.size() == 1, "Wrong size after the command: " + answers);
        helper.assertTrue(first.getBoundingBox().getXsize() == 3, "The size of the entity is wrong");
        ServerGameTest.run(console, "edit " + first.getUUID() + " frame gold_block");
        helper.assertTrue(first.state().style().frame().equals("minecraft:gold_block"), "The frame is wrong");

        // 2. Limits, upgrades and the space are the same as in the menu
        PaintingStyle before = first.state().style();
        for (String text : List.of("size 9999", "glow image", "frame minecraft:air", "background minecraft:water", "page 2", "image 0123456789")) {
            answers = ServerGameTest.run(console, "edit " + first.getUUID() + " " + text);
            helper.assertTrue(first.state().style().equals(before) && answers.size() == 1 && !answers.getFirst().contains("vividpaintings."), "Wrong answer for " + text + ": " + answers);
        }
        ServerGameTest.run(owner.createCommandSourceStack(), "edit " + second.getUUID() + " size 2 2");
        helper.assertTrue(second.state().style().width() == 1, "Everyone can use the command");

        // 3. Other commands can use the number of changed paintings
        ResourceLocation storage = Content.id("selftest");
        String edit = "execute store result storage " + storage + " changed int 1 run " + VividPaintings.MOD_ID + " edit " + near;
        for (int expected : new int[]{2, 0}) {
            level.getServer().getCommands().performPrefixedCommand(console, edit + " tint red");
            int changed = level.getServer().getCommandStorage().get(storage).getInt("changed");
            helper.assertTrue(changed == expected, "The command returned " + changed + " instead of " + expected);
        }
        helper.assertTrue(second.state().style().coloring().tint() != Coloring.NO_TINT, "The second painting was not changed");

        // 4. Turn to a certain page
        second.setState(second.state().withData(ServerGameTest.slideshow(4, Slideshow.Mode.STILL)));
        ServerGameTest.run(console, "edit " + second.getUUID() + " page 3");
        expectPage(helper, second, 2, "after the command");

        // 5. Without a mod for permissions nobody has an own limit
        for (QuotaLimit limit : QuotaLimit.values()) {
            helper.assertTrue(new GameUser(owner).findLimit(limit).isEmpty(), "There is a limit for " + limit);
        }

        // 6. A command block, and a comparator that reads its result
        BlockPos block = pos.offset(3, 3, 4);
        BlockPos reader = block.west();
        level.setBlockAndUpdate(reader.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(reader, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.EAST));
        level.setBlockAndUpdate(block, Blocks.COMMAND_BLOCK.defaultBlockState());
        ((CommandBlockEntity) level.getBlockEntity(block)).getCommandBlock().setCommand(VividPaintings.MOD_ID + " edit " + near + " opacity 50");
        level.setBlockAndUpdate(block.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        helper.startSequence().thenExecuteAfter(WAIT, () -> {
            for (PaintingEntity painting : List.of(first, second)) {
                helper.assertTrue(painting.state().style().coloring().opacity() == 50, "The command block did not change a painting");
            }
            int signal = ((ComparatorBlockEntity) level.getBlockEntity(reader)).getOutputSignal();
            helper.assertTrue(signal == 2, "The comparator shows " + signal + " instead of 2 changed paintings");
            for (BlockPos placed : List.of(block.above(), reader, reader.below(), block)) {
                level.removeBlock(placed, false);
            }
            first.discard();
            second.discard();
            ServerGameTest.leave(owner);
        }).thenSucceed();
    }
}
