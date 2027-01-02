// `ServerGameTest.java`: Uploads an image and hangs it up on a server without any client classes
package com.vividpaintings.selftest;

import com.vividpaintings.Config;
import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.entity.BigPaintings;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.entity.PaintingItem;
import com.vividpaintings.entity.WandItem;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.network.Packet;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.Artwork;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slide;
import com.vividpaintings.painting.Slideshow;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import com.vividpaintings.server.ServerCommands;
import com.vividpaintings.server.SlideSwitch;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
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
    private static final int TIMEOUT = 600;

    // Enough time for a slideshow to notice a signal and to switch to another image, in ticks
    private static final int WAIT = 10;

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
                new TestFunction("vividpaintings_move", "vividpaintings.move", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::move),
                new TestFunction("vividpaintings_items", "vividpaintings.items", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::items),
                new TestFunction("vividpaintings_crafting", "vividpaintings.crafting", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::crafting),
                new TestFunction("vividpaintings_sturdy", "vividpaintings.sturdy", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::sturdy),
                new TestFunction("vividpaintings_wand", "vividpaintings.wand", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::wand),
                new TestFunction("vividpaintings_moderation", "vividpaintings.moderation", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::moderation),
                new TestFunction("vividpaintings_slides", "vividpaintings.slides", "vividpaintings_selftest:empty", TIMEOUT, 0, true, ServerGameTest::slides));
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
            own(created, player);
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
        PaintingEntity big = hangUp(helper, center, player);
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
        PaintingEntity neighbor = hangUp(helper, covered.west(), player);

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
        PaintingEntity painting = hangUp(helper, start, player);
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
     * Check what is left of a painting after hanging it up and breaking it in different ways
     */
    private static void items(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        player.moveTo(pos.getX(), pos.getY(), pos.getZ() + 3);
        for (int x = -3; x <= 3; x++) {
            for (int y = -3; y <= 3; y++) {
                level.setBlockAndUpdate(pos.offset(x, y, -1), Blocks.STONE.defaultBlockState());
            }
        }

        for (boolean sneaking : new boolean[]{false, true}) {
            // 1. Hang up one of two paintings
            ItemStack stack = PaintingItem.stackOf(content());
            stack.setCount(2);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            player.setShiftKeyDown(false);
            clickBlock(player, pos.north());
            List<PaintingEntity> found = level.getEntitiesOfClass(PaintingEntity.class, new AABB(pos).inflate(8));
            helper.assertTrue(found.size() == 1 && player.getMainHandItem().getCount() == 1, "The painting was not hung up");
            PaintingEntity painting = found.getFirst();
            helper.assertTrue(painting.state().data().equals(content().withOwner(player.getUUID(), player.getGameProfile().getName())), "The painting has another content");

            // 2. There is no space for the second one. It is too big to avoid the first one
            player.setItemInHand(InteractionHand.MAIN_HAND, PaintingItem.stackOf(content().withStyle(content().style().withSize(7, 7))));
            clickBlock(player, pos.north().east());
            helper.assertTrue(player.getMainHandItem().getCount() == 1, "The item got lost although there is no space");
            helper.assertTrue(level.getEntitiesOfClass(PaintingEntity.class, new AABB(pos).inflate(8)).size() == 1, "The second painting covers the first one");

            // 3. Creative mode always gets everything
            helper.assertTrue(ItemStack.matches(painting.getPickResult(), PaintingItem.stackOf(content())), "The picked item is different");

            // 4. Break it
            player.setShiftKeyDown(sneaking);
            player.attack(painting);
            ItemStack expected = PaintingItem.stackOf(sneaking ? content() : content().asItem(false));
            ItemStack dropped = takeDrop(helper, pos);
            helper.assertTrue(painting.isRemoved() && ItemStack.matches(dropped, expected), "Wrong item after breaking it, sneaking: " + sneaking);

            // 5. The item can be saved
            ItemStack loaded = ItemStack.parseOptional(level.registryAccess(), (CompoundTag) dropped.save(level.registryAccess()));
            helper.assertTrue(ItemStack.matches(dropped, loaded), "The item is different after loading");
        }

        // 6. A painting without anything special is the same as a new one
        PaintingEntity blank = hangUp(helper, pos, player);
        player.attack(blank);
        helper.assertTrue(ItemStack.matches(takeDrop(helper, pos), new ItemStack(Content.paintingItem())), "Blank paintings can not be stacked");
        leave(player);
        helper.succeed();
    }

    /**
     * Craft everything at a real crafting table, nothing may be created or lost
     */
    private static void crafting(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack blank = new ItemStack(Content.paintingItem());
        ItemStack full = PaintingItem.stackOf(content());
        PaintingData.Upgrade sturdy = PaintingData.Upgrade.STURDY;
        PaintingData.Upgrade glowing = PaintingData.Upgrade.GLOWING;

        // 1. Upgrades keep the content, and can be combined
        PaintingData plain = PaintingData.DEFAULT.withContentOf(content());
        ItemStack once = craft(helper, player, List.of(PaintingItem.stackOf(plain), new ItemStack(Items.IRON_INGOT)), List.of());
        helper.assertTrue(PaintingItem.dataOf(once).equals(plain.withUpgrade(sturdy)), "Wrong result with an iron ingot");
        ItemStack twice = craft(helper, player, List.of(new ItemStack(Items.GLOWSTONE_DUST), once), List.of());
        helper.assertTrue(PaintingItem.dataOf(twice).equals(plain.withUpgrade(sturdy).withUpgrade(glowing)), "Wrong result with glowstone dust");
        // The same upgrade again would waste the material
        helper.assertTrue(craft(helper, player, List.of(twice, new ItemStack(Items.IRON_INGOT)), null).isEmpty(), "An upgrade can be added twice");

        // 2. Copy the content, the original stays there. Without the upgrade the copy does not glow
        ItemStack copy = craft(helper, player, List.of(full, blank), List.of(full));
        helper.assertTrue(PaintingItem.dataOf(copy).equals(plain), "Wrong copy");
        helper.assertTrue(PaintingItem.dataOf(copy).style().glow() == PaintingStyle.Glow.OFF, "The copy glows without the upgrade");
        ItemStack upgraded = craft(helper, player, List.of(PaintingItem.stackOf(PaintingData.DEFAULT.withUpgrade(glowing)), full), List.of(full));
        helper.assertTrue(PaintingItem.dataOf(upgraded).equals(PaintingData.DEFAULT.withUpgrade(glowing).withContentOf(content())), "Wrong copy with an upgrade");
        // The original can also be a stack
        craft(helper, player, List.of(full.copyWithCount(5), blank), List.of(full.copyWithCount(5)));

        // 3. Everything else that looks similar
        for (List<ItemStack> wrong : List.of(List.of(blank, blank), List.of(full, full), List.of(full, blank, blank), List.of(full), List.of(full, blank, new ItemStack(Items.STICK)))) {
            helper.assertTrue(craft(helper, player, wrong, null).isEmpty(), "There is a result for " + wrong);
        }

        // 4. A slideshow can only be copied to a painting with the same upgrade
        PaintingData slideshow = slideshow(Slideshow.MAX_SLIDES, Slideshow.Mode.SIGNAL);
        ItemStack original = PaintingItem.stackOf(slideshow);
        ItemStack first = craft(helper, player, List.of(new ItemStack(Items.QUARTZ), blank, new ItemStack(Items.REDSTONE_TORCH)), List.of());
        helper.assertTrue(PaintingItem.dataOf(first).equals(PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW)), "Wrong result with a redstone torch");
        helper.assertTrue(craft(helper, player, List.of(original, blank), null).isEmpty(), "A slideshow can be copied without the upgrade");
        ItemStack copied = craft(helper, player, List.of(original, first), List.of(original));
        helper.assertTrue(ItemStack.matches(copied, original), "Wrong copy of a slideshow");

        // 5. The wand
        helper.assertTrue(craft(helper, player, List.of(new ItemStack(Items.STICK), blank), List.of()).is(Content.wandItem()), "The wand can not be crafted");
        leave(player);
        helper.succeed();
    }

    /**
     * Craft something
     * @param items    What is put into the grid
     * @param expected What has to be left in the grid, null if it must not be possible at all
     * @return         the result, an empty stack if there is none
     */
    private static ItemStack craft(GameTestHelper helper, ServerPlayer player, List<ItemStack> items, List<ItemStack> expected) {
        CraftingMenu menu = new CraftingMenu(1, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(), player.blockPosition()));
        for (int i = 0; i < items.size(); i++) {
            // Not in the same order as in the recipe, and with a gap
            menu.getSlot(1 + i * 2).set(items.get(i).copy());
        }
        ItemStack shown = menu.getSlot(0).getItem().copy();
        if (expected == null) return shown;

        menu.clicked(0, 0, ClickType.PICKUP, player);
        ItemStack result = menu.getCarried().copy();
        helper.assertTrue(result.getCount() == 1 && ItemStack.matches(shown, result), "The result is not what was shown for " + items);
        List<ItemStack> left = menu.slots.subList(1, 10).stream().map(slot -> slot.getItem().copy()).filter(stack -> !stack.isEmpty()).toList();
        helper.assertTrue(ItemStack.listMatches(left, expected), "Wrong items are left in the grid: " + left);
        return result;
    }

    /**
     * Check what happens to paintings with and without the upgrade when something hits them
     */
    private static void sturdy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        // 1. An arrow and an explosion that leaves all blocks intact
        for (boolean upgraded : new boolean[]{false, true}) {
            for (boolean arrow : new boolean[]{false, true}) {
                PaintingEntity painting = hangUp(helper, pos, player);
                if (upgraded) {
                    painting.setState(painting.state().withData(painting.state().data().withUpgrade(PaintingData.Upgrade.STURDY)));
                }
                if (arrow) {
                    Arrow projectile = new Arrow(EntityType.ARROW, level);
                    painting.hurt(level.damageSources().arrow(projectile, null), 2);
                } else {
                    level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 1.5, 3, Level.ExplosionInteraction.NONE);
                }
                helper.assertTrue(painting.isRemoved() != upgraded, "Wrong effect of " + (arrow ? "an arrow" : "an explosion") + ", upgraded: " + upgraded);
                painting.discard();
                takeDrop(helper, pos);
            }
        }

        // 2. Players can still break it, and it needs its wall
        PaintingEntity first = hangUp(helper, pos, player);
        first.setState(first.state().withData(content()));
        player.attack(first);
        helper.assertTrue(first.isRemoved(), "Players can not break a sturdy painting");
        takeDrop(helper, pos);
        PaintingEntity second = hangUp(helper, pos, player);
        second.setState(second.state().withData(content()));
        level.removeBlock(pos.north(), false);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(second.isRemoved(), "The painting hangs in the air")).thenExecute(() -> {
            helper.assertTrue(ItemStack.matches(takeDrop(helper, pos), PaintingItem.stackOf(content().asItem(false))), "Wrong item after the wall is gone");
            leave(player);
        }).thenSucceed();
    }

    /**
     * Use all modes of the wand with real clicks, with and without permission
     */
    private static void wand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity source = hangUp(helper, pos, owner);
        PaintingEntity target = hangUp(helper, pos.east(6), owner);
        source.setState(source.state().withData(content().withOwner(owner.getUUID(), "owner")));
        PaintingData before = target.state().data();
        for (ServerPlayer player : List.of(owner, guest)) {
            player.moveTo(pos.getX() + 3, pos.getY(), pos.getZ() + 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.wandItem()));
        }

        // 1. The guest can copy it, but not change anything
        guest.interactOn(source, InteractionHand.MAIN_HAND);
        helper.assertTrue(wandOf(guest).hasCopied(), "The painting was not copied");
        guest.interactOn(target, InteractionHand.MAIN_HAND);
        for (Wand.Mode mode : Wand.Mode.values()) {
            switchTo(helper, guest, mode);
            clickBlock(guest, pos.north());
            guest.interactOn(target, InteractionHand.MAIN_HAND);
            guest.stopUsingItem();
        }
        send(guest, new Packets.EditPainting(1, target.getId(), target.block(), Optional.empty(), PaintingStyle.DEFAULT.withSize(2, 2), false));
        helper.assertTrue(target.state().data().equals(before), "Someone else can change the painting");

        // 2. Moderators can
        guest.server.getPlayerList().getOps().add(new ServerOpListEntry(guest.getGameProfile(), 2, false));
        switchTo(helper, guest, Wand.Mode.COPY);
        guest.interactOn(target, InteractionHand.MAIN_HAND);
        guest.server.getPlayerList().getOps().remove(guest.getGameProfile());
        helper.assertTrue(target.state().artwork().equals(content().artwork()), "Moderators can not change the painting");
        helper.assertTrue(target.state().data().owner().equals(owner.getUUID()) && target.state().data().upgrades().isEmpty(), "More than the content was copied");

        // 3. Everything else as the owner
        switchTo(helper, owner, Wand.Mode.ROTATE);
        owner.interactOn(target, InteractionHand.MAIN_HAND);
        switchTo(helper, owner, Wand.Mode.MIRROR);
        owner.interactOn(target, InteractionHand.MAIN_HAND);
        switchTo(helper, owner, Wand.Mode.FRAME);
        clickBlock(owner, pos.north());
        owner.interactOn(target, InteractionHand.MAIN_HAND);
        switchTo(helper, owner, Wand.Mode.BACKGROUND);
        clickAir(owner);
        owner.interactOn(target, InteractionHand.MAIN_HAND);
        PaintingStyle style = target.state().style();
        helper.assertTrue(style.rotation() == 1 && style.mirror() == PaintingStyle.Mirroring.HORIZONTAL && style.frame().equals("minecraft:stone") &&
                          style.background().equals(PaintingStyle.TRANSPARENT), "The wand made wrong changes: " + style);
        switchTo(helper, owner, Wand.Mode.MOVE);
        owner.interactOn(target, InteractionHand.MAIN_HAND);
        helper.assertTrue(owner.isUsingItem(), "The painting can not be dragged");
        owner.stopUsingItem();

        // 4. The wand remembers everything when it is saved
        ItemStack stack = owner.getMainHandItem();
        ItemStack loaded = ItemStack.parseOptional(level.registryAccess(), (CompoundTag) stack.save(level.registryAccess()));
        helper.assertTrue(ItemStack.matches(stack, loaded), "The wand is different after loading");
        source.discard();
        target.discard();
        leave(owner);
        leave(guest);
        helper.succeed();
    }

    /**
     * Review, report, delete and ban an image, and change settings while the server is running
     */
    private static void moderation(GameTestHelper helper) {
        ServerPlayer uploader = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        ServerPlayer admin = helper.makeMockServerPlayerInLevel();
        admin.server.getPlayerList().getOps().add(new ServerOpListEntry(admin.getGameProfile(), 2, false));
        PaintingServer server = PaintingServer.get();
        Path folder = new GameServer(admin.server).directory();
        byte[] file = image();
        Artwork artwork = new Artwork(Hash.of(file), "", SIZE, SIZE, false);
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        PaintingEntity painting = hangUp(helper, pos, guest);
        for (ServerPlayer player : List.of(uploader, guest, admin)) {
            player.moveTo(pos.getX(), pos.getY(), pos.getZ() + 3);
        }

        helper.startSequence().thenExecute(() -> {
            // 1. Only moderators have the command, and the console shows real texts
            helper.assertTrue(!hasCommand(guest) && hasCommand(admin), "The wrong players can use the command");
            List<String> answers = run(admin.server.createCommandSourceStack(), "config reviewUploads true");
            helper.assertTrue(Config.server().reviewUploads && answers.equals(List.of("reviewUploads is true now")), "Wrong answer in the console: " + answers);
            run(guest.createCommandSourceStack(), "config reviewUploads false");
            send(guest, new Packets.ConfigChange(List.of(new Packets.Setting("reviewUploads", "false"))));
            helper.assertTrue(Config.server().reviewUploads, "Everyone can change the settings");

            // 2. This image is too big for the new limit, the server does not have to be restarted for it
            send(admin, new Packets.ConfigChange(List.of(new Packets.Setting("maxImageSide", "32"))));
            send(uploader, new Packets.UploadStart(1, artwork, "game test", false, 1, 1, file.length, 0));
        }).thenExecuteAfter(20, () -> {
            helper.assertTrue(!isUploading(folder), "An image over the limit is accepted");
            run(admin.createCommandSourceStack(), "config maxImageSide default");
            send(uploader, new Packets.UploadStart(2, artwork, "game test", false, 1, 1, file.length, 0));
        }).thenExecuteAfter(20, () -> send(uploader, new Packets.UploadChunk(file))).thenWaitUntil(() -> {
            helper.assertTrue(find(uploader) != null, "The image is not in the gallery");
        }).thenExecute(() -> {
            // 3. Nobody else can see or use it
            GalleryEntry entry = find(uploader);
            helper.assertTrue(entry.pending(), "The image does not wait for a review");
            helper.assertTrue(server.gallery().search(guest.getUUID(), false, GallerySearch.DEFAULT, List.of()).isEmpty(), "Everyone can see the new image");
            Packets.EditPainting edit = new Packets.EditPainting(1, painting.getId(), painting.block(), Optional.of(entry.id()), PaintingStyle.DEFAULT, false);
            send(guest, edit);
            send(guest, new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.APPROVE));
            send(uploader, new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.APPROVE));
            helper.assertTrue(painting.state().artwork().isBlank() && find(uploader).pending(), "The review can be avoided");

            // 4. Approve it
            send(admin, new Packets.GalleryEdit(entry.id(), Packets.GalleryEdit.Action.APPROVE));
            send(guest, edit);
            helper.assertTrue(painting.state().artwork().equals(artwork), "The image can not be used after the review");

            // 5. Report the painting
            send(guest, new Packets.Report(Optional.empty(), painting.getId(), painting.state().artwork().hash(), "I do not like it"));
            helper.assertTrue(server.moderation().openCases() == 1, "The report did not arrive");
            for (Packets.GalleryEdit.Action action : Packets.GalleryEdit.Action.values()) {
                send(guest, new Packets.GalleryEdit(entry.id(), action));
            }
            run(guest.createCommandSourceStack(), "ban " + artwork.hash());
            helper.assertTrue(entry.withPending(false).equals(find(uploader)) && server.moderation().openCases() == 1, "Everyone can change the image");

            // 6. Ban it
            List<String> answers = run(admin.createCommandSourceStack(), "ban " + artwork.hash().substring(0, 12));
            helper.assertTrue(find(uploader) == null && answers.size() == 1, "The image was not deleted: " + answers);
            helper.assertTrue(server.moderation().openCases() == 0, "The report is still there");
            send(uploader, new Packets.UploadStart(3, artwork, "game test", false, 1, 1, file.length, 0));
        }).thenExecuteAfter(20, () -> {
            helper.assertTrue(!exists(folder, artwork.hash()) && !isUploading(folder), "The banned image is still there");

            // 7. Allow it again
            run(admin.server.createCommandSourceStack(), "unban " + artwork.hash());
            send(uploader, new Packets.UploadStart(4, artwork, "game test", false, 1, 1, file.length, 0));
        }).thenExecuteAfter(20, () -> send(uploader, new Packets.UploadChunk(file))).thenWaitUntil(() -> {
            helper.assertTrue(find(uploader) != null, "The image can not be uploaded after unbanning it");
        }).thenExecute(() -> {
            // 8. Delete everything of the player
            run(admin.server.createCommandSourceStack(), "delete_player " + uploader.getUUID());
            helper.assertTrue(find(uploader) != null, "The images are deleted without a confirmation");
            run(admin.server.createCommandSourceStack(), "delete_player " + uploader.getUUID() + " confirm");
            helper.assertTrue(find(uploader) == null, "The images of the player are still there");
            run(admin.server.createCommandSourceStack(), "config reviewUploads default");
            helper.assertTrue(!Config.server().reviewUploads, "The setting can not be reset");
            admin.server.getPlayerList().getOps().remove(admin.getGameProfile());
            painting.discard();
            List.of(uploader, guest, admin).forEach(ServerGameTest::leave);
        }).thenSucceed();
    }

    /**
     * Switch the images of a slideshow with many kinds of redstone components
     */
    private static void slides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // 1. A painting that is three blocks wide, everything else is built behind its wall
        BlockPos pos = helper.absolutePos(new BlockPos(2, 40, 2));
        BlockPos wall = pos.north();
        BlockPos behind = wall.north();
        PaintingEntity painting = hangUp(helper, pos, player);
        for (int x = -1; x <= 4; x++) {
            level.setBlockAndUpdate(wall.east(x), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(behind.below(), Blocks.STONE.defaultBlockState());
        painting.setState(painting.state().withData(slideshow(4, Slideshow.Mode.PULSE)));
        BlockState lever = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.WALL).setValue(LeverBlock.FACING, Direction.NORTH);
        BlockState button = Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.WALL).setValue(ButtonBlock.FACING, Direction.NORTH);
        BlockState observer = Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.NORTH);
        BlockState comparator = Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.NORTH);
        List<Long> changes = new ArrayList<>();
        int[] last = new int[1];
        helper.onEachTick(() -> {
            if (painting.slide() != last[0]) {
                last[0] = painting.slide();
                changes.add(level.getGameTime());
            }
        });

        GameTestSequence sequence = helper.startSequence();
        sequence.thenExecuteAfter(WAIT, () -> {
            // 2. A lever at the very end of the painting, only switching it on counts
            expectSlide(helper, painting, 0, "without any signal");
            level.setBlockAndUpdate(behind.east(), lever.setValue(LeverBlock.POWERED, true));
        }).thenExecuteAfter(3 * WAIT, () -> {
            expectSlide(helper, painting, 1, "after using a lever");
            level.setBlockAndUpdate(behind.east(), lever);
        }).thenExecuteAfter(WAIT, () -> {
            expectSlide(helper, painting, 1, "after switching the lever off");
            level.removeBlock(behind.east(), false);
            // This one is too far away
            level.setBlockAndUpdate(behind.east(4), lever.setValue(LeverBlock.POWERED, true));
        }).thenExecuteAfter(WAIT, () -> {
            expectSlide(helper, painting, 1, "after using a lever next to the painting");
            level.removeBlock(behind.east(4), false);

            // 3. A button that someone really pressed
            level.setBlockAndUpdate(behind, button);
            ((ButtonBlock) button.getBlock()).press(button, level, behind, player);
        }).thenExecuteAfter(3 * WAIT, () -> {
            expectSlide(helper, painting, 2, "after pressing a button");

            // 4. The pulse of an observer is as short as possible
            level.setBlockAndUpdate(behind, observer);
        });
        for (int i = 0; i < 6; i++) {
            int expected = (3 + i) % 4;
            BlockState observed = (i % 2 == 0 ? Blocks.STONE : Blocks.DIRT).defaultBlockState();
            sequence.thenExecuteAfter(WAIT, () -> level.setBlockAndUpdate(behind.north(), observed))
                    .thenExecuteAfter(WAIT, () -> expectSlide(helper, painting, expected, "after a pulse of an observer"));
        }
        sequence.thenExecute(() -> {
            // 5. The painting continues at the same place after the world was closed
            CompoundTag tag = painting.saveWithoutId(new CompoundTag());
            PaintingEntity loaded = new PaintingEntity(level, BlockPos.ZERO, Direction.NORTH, Direction.UP);
            loaded.load(tag);
            helper.assertTrue(painting.slide() == 0 && loaded.slide() == 0, "Another image is visible after loading");
            tag.putInt(SlideSwitch.KEY, 2);
            loaded.load(tag);
            helper.assertTrue(loaded.slide() == 2 && loaded.state().equals(painting.state()), "The image was not saved");

            // 6. Two observers that look at each other are the fastest clock that is easy to build
            changes.clear();
            level.setBlockAndUpdate(behind.north(), observer.setValue(ObserverBlock.FACING, Direction.SOUTH));
        }).thenExecuteAfter(100, () -> {
            helper.assertTrue(changes.size() >= 10, "The clock only changed the image " + changes.size() + " times");
            for (int i = 1; i < changes.size(); i++) {
                long ticks = changes.get(i) - changes.get(i - 1);
                helper.assertTrue(ticks >= Config.server().minSlideTicks, "The image changed after " + ticks + " ticks");
            }

            // 7. The strength of a signal, a composter tells how full it is
            level.setBlockAndUpdate(behind.north(), Blocks.COMPOSTER.defaultBlockState());
            level.setBlockAndUpdate(behind, comparator);
            painting.setState(painting.state().withData(slideshow(Slideshow.MAX_SLIDES, Slideshow.Mode.SIGNAL)));
        });
        for (int filled : new int[]{0, 3, 8, 1}) {
            sequence.thenExecute(() -> level.setBlockAndUpdate(behind.north(), Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, filled)))
                    .thenExecuteAfter(2 * WAIT, () -> expectSlide(helper, painting, filled, "with a comparator"));
        }
        sequence.thenExecute(() -> {
            // 8. The wall itself can be the source
            level.removeBlock(behind, false);
            level.setBlockAndUpdate(wall.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }).thenExecuteAfter(WAIT, () -> {
            expectSlide(helper, painting, 15, "on a block of redstone");
            level.setBlockAndUpdate(wall.west(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(wall.below(), Blocks.REDSTONE_TORCH.defaultBlockState());
        }).thenExecuteAfter(WAIT, () -> {
            expectSlide(helper, painting, 15, "with a redstone torch below the wall");

            // 9. A timer does not need the server at all
            changes.clear();
            painting.setState(painting.state().withData(slideshow(4, Slideshow.Mode.TIMER)));
            Config.server().minSlideTicks = 7;
        }).thenExecuteAfter(3 * WAIT, () -> {
            helper.assertTrue(changes.isEmpty() && !painting.saveWithoutId(new CompoundTag()).contains(SlideSwitch.KEY), "The server switches a timer");
            helper.assertTrue(painting.fastestSlides() == 7, "The clients do not know the new limit");
            Config.server().minSlideTicks = new Config.Server().minSlideTicks;

            // 10. The biggest painting has to look at the most blocks. Use the worst case, which is a solid wall without a signal
            level.removeBlock(wall.below(), false);
            int side = PaintingStyle.MAX_SIZE;
            for (BlockPos block : BlockPos.betweenClosed(wall.offset(-side, -side, -1), wall.offset(side, side, 0))) {
                level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            painting.setState(painting.state().withData(painting.state().data().withArtwork(Artwork.BLANK).withStyle(PaintingStyle.DEFAULT.withSize(side, side))));
            int rounds = 2000;
            long start = 0;
            // The first half is only there to warm up
            for (int i = 0; i < 2 * rounds; i++) {
                if (i == rounds) {
                    start = System.nanoTime();
                }
                helper.assertTrue(painting.findSignal(1) == 0, "There is a signal without a source");
            }
            VividPaintings.LOGGER.info("Searching for a signal behind the biggest painting takes {} microseconds", (System.nanoTime() - start) / 1000 / rounds);
            painting.discard();
            for (BlockPos block : BlockPos.betweenClosed(wall.offset(-side, -side, -2), wall.offset(side, side, 0))) {
                level.setBlock(block, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            leave(player);
        }).thenSucceed();
    }

    /**
     * Helper to check which image of a slideshow is visible
     */
    private static void expectSlide(GameTestHelper helper, PaintingEntity painting, int expected, String situation) {
        helper.assertTrue(painting.slide() == expected, "Image " + painting.slide() + " instead of " + expected + " is visible " + situation);
    }

    /**
     * Helper to create a slideshow
     */
    private static PaintingData slideshow(int count, Slideshow.Mode mode) {
        List<Slide> slides = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            slides.add(new Slide(new Artwork(Hash.of(new byte[i + 1]), "", 300, 100, false), Slide.NOBODY, ""));
        }
        return PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.SLIDESHOW).withStyle(PaintingStyle.DEFAULT.withSize(3, 1)).withSlides(slides, mode, 20);
    }

    /**
     * Helper to check whether a player can see the command for moderators
     */
    private static boolean hasCommand(ServerPlayer player) {
        return player.server.getCommands().getDispatcher().getRoot().getChild(ServerCommands.NAME).canUse(player.createCommandSourceStack());
    }

    /**
     * Use the command for moderators
     * @param text Everything behind its name
     * @return     the answers in the language of the server
     */
    private static List<String> run(CommandSourceStack source, String text) {
        List<String> answers = new ArrayList<>();
        source.getServer().getCommands().performPrefixedCommand(source.withSource(new CommandSource() {
            /**
             * Remember the answer
             */
            @Override
            public void sendSystemMessage(Component message) {
                answers.add(message.getString());
            }

            /**
             * We want to know the results
             */
            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            /**
             * We want to know the errors
             */
            @Override
            public boolean acceptsFailure() {
                return true;
            }

            /**
             * Nobody else has to know about this test
             */
            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        }), "/" + ServerCommands.NAME + " " + text);
        return answers;
    }

    /**
     * Helper to check whether there are files of an unfinished upload
     */
    private static boolean isUploading(Path folder) {
        Path temporary = folder.resolve("uploading");
        if (!Files.isDirectory(temporary)) return false;

        try (Stream<Path> files = Files.list(temporary)) {
            return files.findAny().isPresent();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Helper to get the data of the wand in the main hand
     */
    private static Wand wandOf(ServerPlayer player) {
        return WandItem.dataOf(player.getMainHandItem());
    }

    /**
     * Sneak and click into the air until the wand has a certain mode
     */
    private static void switchTo(GameTestHelper helper, ServerPlayer player, Wand.Mode mode) {
        player.setShiftKeyDown(true);
        for (int i = 0; i < Wand.Mode.values().length && wandOf(player).mode() != mode; i++) {
            clickAir(player);
        }
        player.setShiftKeyDown(false);
        helper.assertTrue(wandOf(player).mode() == mode, "The wand can not be switched to " + mode);
    }

    /**
     * Helper to right click into the air
     */
    private static void clickAir(ServerPlayer player) {
        player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    /**
     * Right click the south side of a block
     */
    private static void clickBlock(ServerPlayer player, BlockPos block) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(block).add(0, 0, 0.5), Direction.SOUTH, block, false);
        player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    /**
     * Get a painting item with an image, a style and all upgrades that exist so far
     */
    private static PaintingData content() {
        return PaintingData.DEFAULT.withUpgrade(PaintingData.Upgrade.STURDY).withUpgrade(PaintingData.Upgrade.GLOWING)
                .withArtwork(new Artwork(Hash.of(new byte[1]), "", 300, 200, true))
                .withStyle(PaintingStyle.DEFAULT.withSize(3, 2).withGlow(PaintingStyle.Glow.IMAGE).withBackground(PaintingStyle.BLACK));
    }

    /**
     * Helper to find the only item on the ground, and to remove it
     * @return the item, an empty stack if there are none or too many
     */
    private static ItemStack takeDrop(GameTestHelper helper, BlockPos pos) {
        List<ItemEntity> items = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(8));
        items.forEach(Entity::discard);
        return items.size() == 1 ? items.getFirst().getItem() : ItemStack.EMPTY;
    }

    /**
     * Players stay on the server after a test, so at least let them forget everything
     */
    private static void leave(ServerPlayer player) {
        player.getInventory().clearContent();
        PaintingServer.get().playerLeft(player.getUUID());
    }

    /**
     * Helper to change the owner of a painting
     */
    private static void own(PaintingEntity painting, Player owner) {
        painting.setState(painting.state().withData(painting.state().data().withOwner(owner.getUUID(), owner.getGameProfile().getName())));
    }

    /**
     * Helper to create a painting and the block behind it, without adding it to the world
     */
    private static PaintingEntity create(GameTestHelper helper, BlockPos pos) {
        helper.getLevel().setBlockAndUpdate(pos.north(), Blocks.STONE.defaultBlockState());
        return new PaintingEntity(helper.getLevel(), pos, Direction.SOUTH, Direction.UP);
    }

    /**
     * Helper to add a painting that belongs to a player
     */
    private static PaintingEntity hangUp(GameTestHelper helper, BlockPos pos, Player owner) {
        PaintingEntity painting = create(helper, pos);
        own(painting, owner);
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
        return PaintingServer.get().gallery().search(player.getUUID(), true, GallerySearch.DEFAULT.withQuery("game test"), List.of()).stream().findFirst().orElse(null);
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
