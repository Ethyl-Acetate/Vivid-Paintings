// `ServerCommands.java`: The commands for moderators, each Minecraft version only passes on the text that was typed
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.ConfigOption;
import com.vividpaintings.command.CommandText;
import com.vividpaintings.command.ConfigCommand;
import com.vividpaintings.image.Hash;
import com.vividpaintings.network.Packets;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.painting.BannedImage;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.GallerySearch;
import com.vividpaintings.painting.PaintingData;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

public final class ServerCommands {
    // The name of the command, followed by one of the names below
    public static final String NAME = "vividpaintings";

    // Nobody wants to type a whole hash, these are the characters that are shown and suggested
    private static final int SHORT_HASH = 12;

    // The shortest part of a hash that is accepted, to avoid hitting a wrong image after a typo
    private static final int MIN_HASH = 6;

    // The maximum number of pictures that are listed
    private static final int MAX_FOUND = 10;

    // Has to be put behind commands that delete many pictures at once
    private static final String CONFIRM = "confirm";

    private final PaintingServer server;

    /**
     * Everything that can be done with the command
     */
    private enum Action {
        REVIEW(Permission.MODERATE),
        SEARCH(Permission.MODERATE),
        DELETE(Permission.DELETE_OTHERS),
        BAN(Permission.DELETE_OTHERS),
        UNBAN(Permission.DELETE_OTHERS),
        DELETE_PLAYER(Permission.DELETE_OTHERS),
        CLEANUP(Permission.DELETE_OTHERS),
        CONFIG(Permission.CONFIGURE),
        PERMISSION(Permission.CONFIGURE);

        private final Permission permission;

        Action(Permission permission) {
            this.permission = permission;
        }

        private String command() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * Get everything a player is allowed to do
         */
        private static List<Action> of(CommandUser user) {
            return Arrays.stream(values()).filter(action -> user.hasPermission(action.permission)).toList();
        }
    }

    ServerCommands(PaintingServer server) {
        this.server = server;
    }

    /**
     * Check whether someone can use the command at all, others should not even see it
     */
    public static boolean isAllowed(CommandUser user) {
        return !Action.of(user).isEmpty();
    }

    /**
     * Use the command
     * @param text Everything behind the name of the command
     */
    public static void run(CommandUser user, String text) {
        PaintingServer server = PaintingServer.get();
        // Command blocks and functions can be faster than the start of the server
        if (server != null) {
            server.commands().execute(user, text);
        }
    }

    /**
     * Get suggestions for the last word
     * @param text What was typed so far
     */
    public static List<String> complete(CommandUser user, String text) {
        PaintingServer server = PaintingServer.get();
        return server == null ? Collections.emptyList() : server.commands().suggest(user, text);
    }

    /**
     * A helper function to find out what to do, and to do it
     */
    void execute(CommandUser user, String text) {
        // 1. Which one is it?
        List<Action> allowed = Action.of(user);
        String name = CommandText.first(text);
        if (name.isEmpty()) {
            allowed.forEach(action -> user.reply("command.help." + action.command()));
            return;
        }
        Action action = allowed.stream().filter(value -> value.command().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (action == null) {
            user.fail("command.unknown", name);
            return;
        }

        // 2. Nothing can be deleted while the gallery is damaged
        boolean deletes = action.permission == Permission.DELETE_OTHERS && action != Action.UNBAN;
        if (deletes && server.gallery().isLocked()) {
            user.fail("error.gallery_damaged");
            return;
        }

        // 3. Do it
        String arguments = CommandText.rest(text);
        switch (action) {
            case REVIEW -> review(user);
            case SEARCH -> search(user, arguments);
            case DELETE, BAN -> delete(user, arguments, action == Action.BAN);
            case UNBAN -> unban(user, arguments);
            case DELETE_PLAYER -> deletePlayer(user, arguments);
            case CLEANUP -> server.cleanUp(count -> user.reply("command.cleaned_up", count));
            case CONFIG -> ConfigCommand.run(ConfigOption.SERVER, arguments, user, values -> server.changeConfig(operator(user), values));
            case PERMISSION -> permission(user, arguments);
        }
    }

    private static Operator operator(CommandUser user) {
        return new Operator(user.name(), user.id());
    }

    /**
     * Open the review menu, this is the only way to it without a painting
     */
    private static void review(CommandUser user) {
        if (user.player() == null) {
            user.fail("command.players_only");
            return;
        }
        user.player().send(Protocol.encode(new Packets.OpenReview()));
    }

    /**
     * List pictures together with their hashes, which are needed for the other commands
     */
    private void search(CommandUser user, String query) {
        List<GalleryEntry> found = server.gallery().search(PaintingData.NOBODY, true, GallerySearch.DEFAULT.withQuery(query), Collections.emptyList());
        user.reply("command.found", found.size());
        for (GalleryEntry entry : found.subList(0, Math.min(found.size(), MAX_FOUND))) {
            user.reply("command.found_picture", entry.artwork().hash().substring(0, SHORT_HASH), entry.name(), entry.ownerName());
        }
    }

    /**
     * Helper to find the whole hash, and to tell the user if there is none
     * @param start The start of the hash
     * @return      the hash if exactly one starts with it, null if not
     */
    private static String findHash(CommandUser user, Stream<String> hashes, String start) {
        if (start.length() < MIN_HASH) {
            user.fail("command.hash_short", MIN_HASH);
            return null;
        }

        String lower = start.toLowerCase(Locale.ROOT);
        List<String> found = hashes.filter(hash -> hash.startsWith(lower)).distinct().limit(2).toList();
        if (found.size() == 1) return found.get(0);
        user.fail(found.isEmpty() ? "command.hash_unknown" : "command.hash_ambiguous", start);
        return null;
    }

    /**
     * Helper to get the originals of all pictures
     */
    private Stream<String> hashes() {
        return server.gallery().all().stream().map(entry -> entry.artwork().hash());
    }

    /**
     * Delete an image completely, and ban it if this is wanted
     */
    private void delete(CommandUser user, String start, boolean ban) {
        // An image can also be banned before anyone uploads it
        String complete = start.toLowerCase(Locale.ROOT);
        String hash = ban && Hash.isValid(complete) ? complete : findHash(user, hashes(), start);
        if (hash == null) return;

        int count = ban ? server.moderation().ban(operator(user), hash) : server.moderation().purge(operator(user), hash);
        user.reply(ban ? "command.banned" : "command.deleted", hash.substring(0, SHORT_HASH), count);
    }

    /**
     * Allow an image again
     */
    private void unban(CommandUser user, String start) {
        String hash = findHash(user, server.moderation().banned().stream().map(BannedImage::hash), start);
        if (hash != null && server.moderation().unban(operator(user), hash)) {
            user.reply("command.unbanned", hash.substring(0, SHORT_HASH));
        }
    }

    /**
     * Delete everything a player uploaded
     */
    private void deletePlayer(CommandUser user, String arguments) {
        // 1. Who is it? The player does not have to be online, and could have another name now
        String name = CommandText.first(arguments);
        List<UUID> owners = server.gallery().all().stream()
                .filter(entry -> entry.ownerName().equalsIgnoreCase(name) || entry.owner().toString().equalsIgnoreCase(name))
                .map(GalleryEntry::owner).distinct().toList();
        if (owners.isEmpty()) {
            user.fail("command.player_unknown", name);
            return;
        }
        if (owners.size() > 1) {
            user.fail("command.player_ambiguous", name);
            owners.forEach(owner -> user.reply("command.player_id", owner.toString(), server.gallery().countOf(owner)));
            return;
        }

        // 2. This can not be undone
        UUID owner = owners.get(0);
        if (!CommandText.rest(arguments).equalsIgnoreCase(CONFIRM)) {
            user.reply("command.confirm_delete_player", name, server.gallery().countOf(owner), CONFIRM);
            return;
        }
        user.reply("command.deleted_player", name, server.moderation().deleteAll(operator(user), owner));
    }

    /**
     * Show or change the permission level that is needed for something
     */
    private void permission(CommandUser user, String arguments) {
        // 1. Show all of them
        String name = CommandText.first(arguments);
        if (name.isEmpty()) {
            for (Permission permission : Permission.values()) {
                user.reply("command.permission", permission.path(), permission.level());
            }
            return;
        }
        Permission permission = Arrays.stream(Permission.values()).filter(value -> value.path().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (permission == null) {
            user.fail("command.permission_unknown", name);
            return;
        }

        // 2. Show or change one of them
        String level = CommandText.rest(arguments);
        if (!level.isEmpty()) {
            Object value = permission.option().parse(level);
            if (value == null) {
                user.fail("command.permission_range");
                return;
            }
            server.changeConfig(operator(user), Collections.singletonMap(permission.option(), value));
        }
        user.reply("command.permission", permission.path(), permission.level());
    }

    /**
     * A helper function to find suggestions for the last word
     */
    List<String> suggest(CommandUser user, String text) {
        List<Action> allowed = Action.of(user);
        String[] words = CommandText.words(text);
        if (words.length == 1) return CommandText.matching(allowed.stream().map(Action::command), words[0]);

        Action action = allowed.stream().filter(value -> value.command().equalsIgnoreCase(words[0])).findFirst().orElse(null);
        if (action == null) return Collections.emptyList();
        boolean second = words.length == 2;
        Stream<String> values = switch (action) {
            case DELETE, BAN -> second ? hashes().map(hash -> hash.substring(0, SHORT_HASH)) : Stream.empty();
            case UNBAN -> second ? server.moderation().banned().stream().map(image -> image.hash().substring(0, SHORT_HASH)) : Stream.empty();
            case DELETE_PLAYER -> second ? server.gallery().all().stream().map(GalleryEntry::ownerName) :
                    words.length == 3 ? Stream.of(CONFIRM) : Stream.empty();
            case CONFIG -> ConfigCommand.complete(ConfigOption.SERVER, text.substring(words[0].length() + 1)).stream();
            case PERMISSION -> second ? Arrays.stream(Permission.values()).map(Permission::path) :
                    words.length == 3 ? Stream.of("0", "1", "2", "3", "4") : Stream.empty();
            case REVIEW, SEARCH, CLEANUP -> Stream.empty();
        };
        return CommandText.matching(values, words[words.length - 1]);
    }
}
