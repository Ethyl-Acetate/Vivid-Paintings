// `PaintingItem.java`: The item that places a painting
package com.vividpaintings.entity;

import com.vividpaintings.Content;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class PaintingItem extends Item {
    public PaintingItem(Properties properties) {
        super(properties);
    }

    /**
     * Get the content of a painting item
     */
    public static PaintingData dataOf(ItemStack stack) {
        return stack.getOrDefault(Content.PAINTING_DATA, PaintingData.DEFAULT);
    }

    /**
     * Change the content of a painting item
     */
    public static void setData(ItemStack stack, PaintingData data) {
        // Without content it has to be the same item as a new painting, otherwise both could not be stacked
        if (data.equals(PaintingData.DEFAULT)) {
            stack.remove(Content.PAINTING_DATA);
        } else {
            stack.set(Content.PAINTING_DATA, data);
        }
    }

    /**
     * Create a painting item
     */
    public static ItemStack stackOf(PaintingData data) {
        ItemStack stack = new ItemStack(Content.paintingItem());
        setData(stack, data);
        return stack;
    }

    /**
     * Create a painting that is about to be placed, used by the server and for the preview on the client
     * @param clicked    The block behind the painting
     * @param side       The side of the block
     * @param horizontal The direction the player looks to
     */
    public static PaintingEntity create(Level level, BlockPos clicked, Direction side, Direction horizontal, PaintingData data) {
        // On the floor the top points away from the player, on the ceiling it points towards the player,
        // both looks upright from where the player stands
        Direction top = side == Direction.DOWN ? horizontal.getOpposite() : horizontal;
        PaintingEntity painting = new PaintingEntity(level, clicked.relative(side), side, top);
        painting.setState(painting.state().withData(data.asItem(true)));
        return painting;
    }

    /**
     * Places the painting on the clicked side of a block, the player becomes its owner
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        Direction facing = context.getClickedFace();
        BlockPos pos = context.getClickedPos().relative(facing);
        if (player != null && !player.mayUseItemAt(pos, facing, stack)) return InteractionResult.FAIL;
        // Only the server knows whether there is a place for it, and it also tells the client to swing the arm
        if (level.isClientSide) return InteractionResult.CONSUME;

        // 1. Create the painting
        PaintingEntity painting = create(level, context.getClickedPos(), facing, context.getHorizontalDirection(), dataOf(stack));
        if (player != null) {
            PaintingData data = painting.state().data().withOwner(player.getUUID(), player.getGameProfile().getName());
            painting.setState(painting.state().withData(data));
        }

        // 2. Find a place for it, machines of other mods have no player who could be told about a problem
        boolean fits = player instanceof ServerPlayer serverPlayer && PaintingServer.get() != null ?
                PaintingServer.get().hangUp(new GameUser(serverPlayer), GameUser.target(serverPlayer, painting)) : painting.survives();
        // Other mods can prevent that it is added, then the player must not lose the item
        if (!fits || !level.addFreshEntity(painting)) return InteractionResult.CONSUME;

        // 3. It worked
        painting.playSound(SoundEvents.PAINTING_PLACE, 1, 1);
        level.gameEvent(player, GameEvent.ENTITY_PLACE, painting.position());
        stack.shrink(1);
        return InteractionResult.SUCCESS;
    }

    /**
     * Shows what is special about this painting, as all of them have the same icon
     */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        PaintingData data = dataOf(stack);
        if (!data.artwork().isBlank()) {
            PaintingStyle style = data.style();
            // Paintings from older versions do not know the name of their image
            String name = data.slide(0).name();
            if (!name.isEmpty()) {
                lines.add(Component.literal(name));
            }
            if (data.slideCount() > 1) {
                lines.add(text("gui.slide_count", data.slideCount()));
            }
            lines.add(text("gui.pixels", data.artwork().width(), data.artwork().height()));
            lines.add(text("gui.size", style.width(), style.height()));
        }
        for (PaintingData.Upgrade upgrade : data.upgrades()) {
            lines.add(text("upgrade", text("upgrade." + upgrade.name().toLowerCase(Locale.ROOT))));
        }
    }

    /**
     * Adds the first image to the tooltip
     */
    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        PaintingData data = dataOf(stack);
        return data.artwork().isBlank() ? Optional.empty() : Optional.of(new PaintingImage(data));
    }

    /**
     * Helper to create a line of a tooltip
     */
    private static Component text(String key, Object... arguments) {
        return Component.translatable(VividPaintings.MOD_ID + "." + key, arguments).withStyle(ChatFormatting.GRAY);
    }
}
