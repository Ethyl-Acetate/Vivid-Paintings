// `GameCommands.java`: Adds our commands to the game, everything behind their names is handled by the shared code
package com.vividpaintings.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.vividpaintings.Platform;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.ClientCommands;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.server.CommandUser;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.ServerCommands;
import com.vividpaintings.server.User;
import net.minecraft.commands.CommandSourceStack;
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
        }).then(RequiredArgumentBuilder.<S, String>argument(ARGUMENT, StringArgumentType.greedyString()).suggests((context, builder) -> {
            // Only replace the last word
            String text = builder.getRemaining();
            SuggestionsBuilder word = builder.createOffset(builder.getStart() + text.lastIndexOf(' ') + 1);
            complete.apply(context.getSource(), text).forEach(word::suggest);
            return word.buildFuture();
        }).executes(context -> {
            run.accept(context.getSource(), StringArgumentType.getString(context, ARGUMENT));
            return 1;
        }));
    }

    /**
     * Create the command for moderators, it also works in the console
     */
    public static LiteralArgumentBuilder<CommandSourceStack> server() {
        return create(ServerCommands.NAME, source -> ServerCommands.isAllowed(new Source(source)),
                (source, text) -> ServerCommands.run(new Source(source), text),
                (source, text) -> ServerCommands.complete(new Source(source), text));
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
