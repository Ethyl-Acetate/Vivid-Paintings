// `WandItem.java`: The painting wand, a tool to change paintings quickly
package com.vividpaintings.entity;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.GameClient;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Wand;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;

/**
 * It only works in the main hand, as Minecraft would open the menu of a painting before it looks at the other hand
 */
public class WandItem extends Item {
    // How long a painting can be dragged in ticks, the same as for a bow
    private static final int USE_DURATION = 72000;

    public WandItem(Properties properties) {
        super(properties);
    }

    /**
     * Get the mode of a wand and what it remembers
     */
    public static Wand dataOf(ItemStack stack) {
        return stack.getOrDefault(Content.WAND_DATA, Wand.DEFAULT);
    }

    /**
     * Change the mode of a wand and what it remembers
     */
    public static void setData(ItemStack stack, Wand wand) {
        stack.set(Content.WAND_DATA, wand);
    }

    /**
     * Right click a painting, called by the painting itself
     */
    static InteractionResult usePainting(Player player, InteractionHand hand, PaintingEntity painting) {
        ItemStack stack = player.getItemInHand(hand);
        Wand wand = dataOf(stack);
        // The server explains why a locked painting stays where it is
        boolean drags = wand.mode().drags() && !painting.state().data().locked();
        if (player.level().isClientSide) {
            if (drags) {
                GameClient.startDrag(painting, wand.mode() == Wand.Mode.SCALE);
            }
        } else if (player instanceof ServerPlayer serverPlayer && PaintingServer.get() != null) {
            Wand changed = PaintingServer.get().useWand(new GameUser(serverPlayer), painting.getId(), wand);
            if (changed != wand) {
                setData(stack, changed);
                player.displayClientMessage(copied(changed), true);
            }
        }
        if (!drags) return InteractionResult.sidedSuccess(player.level().isClientSide);

        // Minecraft calls `onUseTick` until the player releases the button. Until then it also ignores all other right clicks
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    /**
     * Right click a block, which chooses it in some modes
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;

        ItemStack stack = context.getItemInHand();
        Wand wand = dataOf(stack);
        if (!context.getLevel().isClientSide && wand.mode().needsBlock()) {
            BlockState block = context.getLevel().getBlockState(context.getClickedPos());
            // The same blocks as in the menu
            if (!PaintingBlocks.isUsable(block)) {
                player.displayClientMessage(text("unusable_block"), true);
            } else {
                Wand changed = wand.withBlock(PaintingBlocks.idOf(block));
                setData(stack, changed);
                player.displayClientMessage(text("chosen", chosen(changed)), true);
            }
        }
        // Never continue with the other hand or with `use`, the player did not click into the air
        return InteractionResult.CONSUME;
    }

    /**
     * Right click into the air, opens the menu with all modes while sneaking
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);

        // 1. The menu only exists on the client, which also tells the server about the new mode
        if (player.isSecondaryUseActive()) {
            if (level.isClientSide) {
                GameClient.openWandMenu();
            }
            return InteractionResultHolder.consume(stack);
        }

        // 2. Some modes forget what they remember, others choose something else
        Wand wand = dataOf(stack);
        Wand changed = wand.usedInAir();
        // Nothing happens in this mode
        if (changed == wand) return InteractionResultHolder.pass(stack);

        if (!level.isClientSide) {
            setData(stack, changed);
            player.displayClientMessage(changed.mode().copies() ? text("forgotten") : text("chosen", chosen(changed)), true);
        }
        return InteractionResultHolder.consume(stack);
    }

    /**
     * Long enough that only the player decides when to let go
     */
    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return USE_DURATION;
    }

    /**
     * Called 20 times per second while the player drags a painting
     */
    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (level.isClientSide) {
            GameClient.drag(user);
        }
    }

    /**
     * Called when the player releases the button
     */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int remaining) {
        if (level.isClientSide) {
            GameClient.stopDrag(user);
        }
    }

    /**
     * Explains the current mode
     */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Wand wand = dataOf(stack);
        lines.add(modeText(wand.mode()).withStyle(ChatFormatting.GRAY));
        if (wand.mode().copies() && wand.hasCopied()) {
            lines.add(copied(wand).withStyle(ChatFormatting.GRAY));
        } else if (wand.mode().needsBlock() && !chosenId(wand).isEmpty()) {
            lines.add(text("chosen", chosen(wand)).withStyle(ChatFormatting.GRAY));
        }
        lines.add(text(keyOf(wand.mode()) + "_hint").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(text("mode_hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    /**
     * Get the text that tells which mode is active
     */
    public static MutableComponent modeText(Wand.Mode mode) {
        return text("mode", name(mode));
    }

    /**
     * Get the text that is shown after switching with the mouse wheel, it also contains the modes before and after the current one
     */
    public static MutableComponent switchedText(Wand.Mode mode) {
        return text("switched", name(mode.next(-1)), name(mode), name(mode.next(1)));
    }

    /**
     * Helper to get the translation key of a mode
     */
    private static String keyOf(Wand.Mode mode) {
        return mode.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Helper to get the name of a mode
     */
    private static Component name(Wand.Mode mode) {
        return text(keyOf(mode));
    }

    /**
     * Helper to get the text that tells what the wand remembers
     */
    private static MutableComponent copied(Wand wand) {
        return text(wand.mode() == Wand.Mode.COPY_STYLE ? "copied_style" : "copied");
    }

    /**
     * Helper to get the block that was chosen for the current mode, empty if there is none
     */
    private static String chosenId(Wand wand) {
        return wand.mode() == Wand.Mode.FRAME ? wand.frame() : wand.background();
    }

    /**
     * Helper to get the name of the block or the color that was chosen for the current mode
     */
    private static Component chosen(Wand wand) {
        String id = chosenId(wand);
        return switch (id) {
            case PaintingStyle.TRANSPARENT, PaintingStyle.WHITE, PaintingStyle.BLACK -> Component.translatable(VividPaintings.MOD_ID + ".gui." + id);
            default -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).getName();
        };
    }

    /**
     * Helper to translate a text about the wand
     */
    private static MutableComponent text(String key, Object... arguments) {
        return Component.translatable(VividPaintings.MOD_ID + ".wand." + key, arguments);
    }
}
