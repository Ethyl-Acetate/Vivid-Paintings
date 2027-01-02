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
import com.vividpaintings.painting.GridPos;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.Quota;
import com.vividpaintings.painting.Slide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public final class ServerCommands {
    // The name of the command, followed by one of the names below
    public static final String NAME = "vividpaintings";

    // Nobody wants to type a whole hash, these are the characters that are shown and suggested
    static final int SHORT_HASH = 12;

    // The shortest part of a hash that is accepted, to avoid hitting a wrong image after a typo
    private static final int MIN_HASH = 6;

    // The maximum number of pictures that are listed
    private static final int MAX_FOUND = 10;

    // The maximum number of players in the ranking
    private static final int MAX_RANKED = 10;

    // The maximum number of paintings that are listed
    private static final int MAX_LOCATED = 30;

    // Has to be put behind commands that delete many pictures at once
    private static final String CONFIRM = "confirm";

    private final PaintingServer server;
    private final EditCommand editCommand;

    /**
     * Everything that can be done with the command
     */
    private enum Action {
        REVIEW(Permission.MODERATE),
        SEARCH(Permission.MODERATE),
        STATS(Permission.MODERATE),
        LOCATE(Permission.MODERATE),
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
        this.editCommand = new EditCommand(server);
    }

    /**
     * Check whether someone can use the command at all, others should not even see it
     */
    public static boolean isAllowed(CommandUser user) {
        return canEdit(user) || !Action.of(user).isEmpty();
    }

    /**
     * Check whether someone can change paintings with a command, which can belong to anyone
     */
    public static boolean canEdit(CommandUser user) {
        return user.hasPermission(Permission.EDIT_OTHERS);
    }

    /**
     * Change some paintings. This is not a part of `run`, as only Minecraft knows how to select them
     * @param text What to change and the new value
     * @return     the number of paintings that are different now
     */
    public static int edit(CommandUser user, List<? extends WorldPainting> targets, String text) {
        PaintingServer server = PaintingServer.get();
        return server == null ? 0 : server.commands().editPaintings(user, targets, text);
    }

    /**
     * See `edit`
     */
    int editPaintings(CommandUser user, List<? extends WorldPainting> targets, String text) {
        return canEdit(user) ? editCommand.run(user, targets, text) : 0;
    }

    /**
     * Get suggestions for the last word of the text for `edit`
     */
    public static List<String> completeEdit(CommandUser user, String text) {
        PaintingServer server = PaintingServer.get();
        return server == null ? Collections.emptyList() : server.commands().suggestEdit(user, text);
    }

    /**
     * See `completeEdit`
     */
    List<String> suggestEdit(CommandUser user, String text) {
        return editCommand.suggest(user, text);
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
            if (canEdit(user)) {
                user.reply("command.help.edit");
            }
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
            case STATS -> stats(user, arguments);
            case LOCATE -> locate(user, arguments);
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
            String hash = entry.artwork().hash().substring(0, SHORT_HASH);
            if (entry.isPreset()) {
                user.reply("command.found_preset", hash, entry.name());
            } else {
                user.reply("command.found_picture", hash, entry.name(), entry.ownerName());
            }
        }
    }

    /**
     * Show how much space is used, by everyone or by a single player
     */
    private void stats(CommandUser user, String name) {
        Gallery gallery = server.gallery();
        if (!name.isEmpty()) {
            playerStats(user, name);
            return;
        }

        // 1. All together
        user.reply("command.stats_total", gallery.all().size(), Quota.toMegabytes(gallery.totalSize()), Config.server().maxMegabytesTotal);
        if (gallery.countOf(Slide.NOBODY) > 0) {
            user.reply("command.stats_presets", gallery.countOf(Slide.NOBODY), Quota.toMegabytes(gallery.sizeOf(Slide.NOBODY)));
        }

        // 2. Who needs the most space? Players can have several names, take the one of their newest picture
        Map<UUID, String> names = new LinkedHashMap<>();
        for (GalleryEntry entry : gallery.all()) {
            if (!entry.isPreset()) {
                names.put(entry.owner(), entry.ownerName());
            }
        }
        List<UUID> ranking = names.keySet().stream().sorted(Comparator.comparingLong(owner -> -gallery.sizeOf(owner))).limit(MAX_RANKED).toList();
        for (int i = 0; i < ranking.size(); i++) {
            UUID owner = ranking.get(i);
            user.reply("command.stats_rank", i + 1, names.get(owner), gallery.countOf(owner), Quota.toMegabytes(gallery.sizeOf(owner)));
        }
    }

    /**
     * A helper function to show what a player has uploaded and how much they may upload
     */
    private void playerStats(CommandUser user, String name) {
        // 1. Only the limits of players who are online are known, as they can depend on the group
        User online = server.platform().users().stream().filter(other -> other.name().equalsIgnoreCase(name) || other.id().toString().equalsIgnoreCase(name))
                .findFirst().orElse(null);
        if (online != null) {
            Quota quota = QuotaLimit.quotaOf(server.gallery(), online);
            user.reply("command.stats_player", online.name(), quota.images(), quota.maxImages(), quota.megabytes(), quota.maxMegabytes());
            return;
        }

        // 2. Others can still have pictures here
        UUID owner = findOwner(user, name);
        if (owner != null) {
            user.reply("command.stats_player", name, server.gallery().countOf(owner), QuotaLimit.IMAGES.fallback(),
                    Quota.toMegabytes(server.gallery().sizeOf(owner)), QuotaLimit.MEGABYTES.fallback());
            user.reply("command.stats_offline");
        }
    }

    /**
     * List all loaded paintings with a certain image
     */
    private void locate(CommandUser user, String start) {
        // 1. Which image is it? Paintings can still have one that was deleted from the gallery
        List<FoundPainting> paintings = new ArrayList<>(server.platform().paintings());
        Stream<String> shown = paintings.stream().flatMap(found -> found.data().slides().stream())
                .filter(slide -> !slide.artwork().isBlank()).map(slide -> slide.artwork().hash());
        String hash = findHash(user, Stream.concat(hashes(), shown), start);
        if (hash == null) return;

        // 2. Show where they are, any image of a slideshow counts
        paintings.removeIf(found -> found.data().findSlide(hash) == null);
        user.reply("command.located", hash.substring(0, SHORT_HASH), paintings.size());
        for (FoundPainting found : paintings.subList(0, Math.min(paintings.size(), MAX_LOCATED))) {
            GridPos block = found.block();
            if (found.data().owner().equals(PaintingData.NOBODY)) {
                user.reply("command.located_unowned", found.world(), block.x(), block.y(), block.z());
            } else {
                user.reply("command.located_painting", found.world(), block.x(), block.y(), block.z(), found.data().ownerName());
            }
        }
        if (paintings.size() > MAX_LOCATED) {
            user.reply("command.located_more", paintings.size() - MAX_LOCATED);
        }
        user.reply("command.located_hint");
    }

    /**
     * Helper to find the whole hash, and to tell the user if there is none
     * @param start The start of the hash
     * @return      the hash if exactly one starts with it, null if not
     */
    static String findHash(CommandUser user, Stream<String> hashes, String start) {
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
     * Helper to get the names of everyone who uploaded something
     */
    private Stream<String> owners() {
        return server.gallery().all().stream().filter(entry -> !entry.isPreset()).map(GalleryEntry::ownerName);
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
     * Helper to find a player who uploaded something, and to tell the user if there is none.
     * The player does not have to be online, and could have another name now
     * @param name The name or the UUID
     * @return     the UUID if exactly one player matches, null if not
     */
    private UUID findOwner(CommandUser user, String name) {
        // The name of the server is empty, it can only be found with its UUID
        List<UUID> owners = server.gallery().all().stream()
                .filter(entry -> !entry.isPreset() && entry.ownerName().equalsIgnoreCase(name) || entry.owner().toString().equalsIgnoreCase(name))
                .map(GalleryEntry::owner).distinct().toList();
        if (owners.size() == 1) return owners.get(0);

        if (owners.isEmpty()) {
            user.fail("command.player_unknown", name);
        } else {
            user.fail("command.player_ambiguous", name);
            owners.forEach(owner -> user.reply("command.player_id", owner.toString(), server.gallery().countOf(owner)));
        }
        return null;
    }

    /**
     * Delete everything a player uploaded
     */
    private void deletePlayer(CommandUser user, String arguments) {
        // 1. Who is it?
        String name = CommandText.first(arguments);
        UUID owner = findOwner(user, name);
        if (owner == null) return;

        // 2. This can not be undone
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
            case DELETE, BAN, LOCATE -> second ? hashes().map(hash -> hash.substring(0, SHORT_HASH)) : Stream.empty();
            case UNBAN -> second ? server.moderation().banned().stream().map(image -> image.hash().substring(0, SHORT_HASH)) : Stream.empty();
            case STATS -> second ? Stream.concat(server.platform().users().stream().map(User::name), owners()) : Stream.empty();
            case DELETE_PLAYER -> second ? owners() :
                    words.length == 3 ? Stream.of(CONFIRM) : Stream.empty();
            case CONFIG -> ConfigCommand.complete(ConfigOption.SERVER, text.substring(words[0].length() + 1)).stream();
            case PERMISSION -> second ? Arrays.stream(Permission.values()).map(Permission::path) :
                    words.length == 3 ? Stream.of("0", "1", "2", "3", "4") : Stream.empty();
            case REVIEW, SEARCH, CLEANUP -> Stream.empty();
        };
        return CommandText.matching(values, words[words.length - 1]);
    }
}
