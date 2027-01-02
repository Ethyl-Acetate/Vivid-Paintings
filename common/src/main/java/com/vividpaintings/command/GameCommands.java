// `GameCommands.java`: Adds our commands to the game, everything behind their names is handled by the shared code
package com.vividpaintings.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.vividpaintings.Platform;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientCommands;
import com.vividpaintings.entity.PaintingAccess;
import com.vividpaintings.entity.PaintingEntity;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.server.CommandUser;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.ServerCommands;
import com.vividpaintings.server.SlideSwitch;
import com.vividpaintings.server.User;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

public final class GameCommands {
    // The name of the argument, only visible if the player typed too little
    private static final String ARGUMENT = "command";
    private static final String TARGETS = "targets";

    private GameCommands() {
    }

    /**
     * Describe a command that handles everything behind its name on its own
     * @param allowed  Whether someone can see and use the command
     * @param run      Handles the text behind the name
     * @param complete Gets suggestions for the last word
     */
    private static <S> LiteralArgumentBuilder<S> create(String name, Predicate<S> allowed, BiConsumer<S, String> run,
                                                        BiFunction<S, String, List<String>> complete) {
        return LiteralArgumentBuilder.<S>literal(name).requires(allowed).executes(context -> {
            run.accept(context.getSource(), "");
            return 1;
        }).then(text(complete, context -> {
            run.accept(context.getSource(), StringArgumentType.getString(context, ARGUMENT));
            return 1;
        }));
    }

    /**
     * Helper to describe the text behind a command
     * @param complete Gets suggestions for the last word
     */
    private static <S> RequiredArgumentBuilder<S, String> text(BiFunction<S, String, List<String>> complete, Command<S> run) {
        return RequiredArgumentBuilder.<S, String>argument(ARGUMENT, StringArgumentType.greedyString()).suggests((context, builder) -> {
            // Only replace the last word
            String text = builder.getRemaining();
            SuggestionsBuilder word = builder.createOffset(builder.getStart() + text.lastIndexOf(' ') + 1);
            complete.apply(context.getSource(), text).forEach(word::suggest);
            return word.buildFuture();
        }).executes(run);
    }

    /**
     * Create the command for moderators, it also works in the console
     */
    public static LiteralArgumentBuilder<CommandSourceStack> server() {
        return GameCommands.<CommandSourceStack>create(ServerCommands.NAME, source -> ServerCommands.isAllowed(new Source(source)),
                (source, text) -> ServerCommands.run(new Source(source), text),
                (source, text) -> ServerCommands.complete(new Source(source), text)).then(edit());
    }

    /**
     * A helper function to create the command that changes paintings. Only Minecraft knows how to select entities
     */
    private static LiteralArgumentBuilder<CommandSourceStack> edit() {
        return Commands.literal("edit").requires(source -> ServerCommands.canEdit(new Source(source))).executes(context -> {
            new Source(context.getSource()).reply("command.help.edit");
            return 0;
        }).then(Commands.argument(TARGETS, EntityArgument.entities())
                .then(text((source, text) -> ServerCommands.completeEdit(new Source(source), text), GameCommands::runEdit)));
    }

    /**
     * Helper to change the selected paintings
     * @return the number of paintings that are different now
     */
    private static int runEdit(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        // 1. A selector can also contain other entities, like `@e`
        List<PaintingAccess> targets = EntityArgument.getEntities(context, TARGETS).stream()
                .filter(PaintingEntity.class::isInstance).map(entity -> new PaintingAccess((PaintingEntity) entity)).toList();
        int changed = ServerCommands.edit(new Source(context.getSource()), targets, StringArgumentType.getString(context, ARGUMENT));

        // 2. Comparators behind a command block do not read the result, they read how often the command was successful.
        // Minecraft counts one of them on its own, and nobody can see more than the strongest signal
        for (int i = 1; i < Math.min(changed, SlideSwitch.MAX_SIGNAL); i++) {
            context.getSource().callback().onSuccess(changed);
        }
        return changed;
    }

    /**
     * Create the command for the own computer
     * @param output Every mod loader shows messages in its own way
     */
    public static <S> LiteralArgumentBuilder<S> client(Function<S, CommandOutput> output) {
        return create(ClientCommands.NAME, source -> true, (source, text) -> ClientCommands.run(text, output.apply(source)),
                (source, text) -> ClientCommands.complete(text));
    }

    private static Component translate(String message, Object... arguments) {
        return Component.translatable(VividPaintings.MOD_ID + "." + message, arguments);
    }

    /**
     * Show the result of a command that runs on the client
     */
    public record Output(Consumer<Component> success, Consumer<Component> failure) implements CommandOutput {
        @Override
        public void reply(String message, Object... arguments) {
            success.accept(translate(message, arguments));
        }

        @Override
        public void fail(String message, Object... arguments) {
            failure.accept(translate(message, arguments));
        }
    }

    /**
     * The one who uses a command on the server
     */
    private record Source(CommandSourceStack stack) implements CommandUser {
        @Override
        public String name() {
            return stack.getTextName();
        }

        @Override
        public UUID id() {
            return stack.getPlayer() == null ? PaintingData.NOBODY : stack.getPlayer().getUUID();
        }

        /**
         * Players can get permissions from other mods, for everything else only the level counts
         */
        @Override
        public boolean hasPermission(Permission permission) {
            ServerPlayer player = stack.getPlayer();
            return player != null ? Platform.get().hasPermission(player, permission) : stack.hasPermission(permission.level());
        }

        @Override
        public User player() {
            return stack.getPlayer() == null ? null : new GameUser(stack.getPlayer());
        }

        @Override
        public void reply(String message, Object... arguments) {
            stack.sendSuccess(() -> translate(message, arguments), false);
        }

        @Override
        public void fail(String message, Object... arguments) {
            stack.sendFailure(translate(message, arguments));
        }
    }
}
