// `VividPaintingsNeoForge.java`: Entry point for NeoForge, used by clients and servers
package com.vividpaintings.neoforge;

import com.vividpaintings.Content;
import com.vividpaintings.Platform;
import com.vividpaintings.VividPaintings;
import com.vividpaintings.command.GameCommands;
import com.vividpaintings.network.Network;
import com.vividpaintings.network.Protocol;
import com.vividpaintings.server.GameServer;
import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.PaintingServer;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.QuotaLimit;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalInt;

@Mod(VividPaintings.MOD_ID)
public final class VividPaintingsNeoForge {
    // The same permissions in the form that NeoForge and mods like LuckPerms use
    private static final Map<Permission, PermissionNode<Boolean>> PERMISSIONS = createPermissions();

    // Numbers that can be attached to a player or to a group (metadata)
    private static final Map<QuotaLimit, PermissionNode<Integer>> LIMITS = createLimits();

    // The answer if nobody set a number, limits are never negative
    private static final int NO_LIMIT = -1;

    /**
     * The implementation of `Platform` for NeoForge
     */
    private static final class NeoForgePlatform implements Platform {
        @Override
        public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
            // Not everyone in the list of players is a client with this mod, other mods can add players without one
            if (player.connection.hasChannel(payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }

        @Override
        public void sendToServer(CustomPacketPayload payload) {
            PacketDistributor.sendToServer(payload);
        }

        @Override
        public boolean canSendToServer() {
            return VividPaintingsNeoForgeClient.canSend();
        }

        @Override
        public boolean allowsInteraction(ServerPlayer player, Entity entity) {
            // A real click fires both events, a result means that a mod stopped the interaction
            return CommonHooks.onInteractEntityAt(player, entity, Vec3.ZERO, InteractionHand.MAIN_HAND) == null &&
                   CommonHooks.onInteractEntity(player, entity, InteractionHand.MAIN_HAND) == null;
        }

        /**
         * Ask the permission API of NeoForge, other mods can replace its answers
         */
        @Override
        public boolean hasPermission(ServerPlayer player, Permission permission) {
            return PermissionAPI.getPermission(player, PERMISSIONS.get(permission));
        }

        /**
         * Ask the mod for permissions, without one nobody has an own limit
         */
        @Override
        public OptionalInt findLimit(ServerPlayer player, QuotaLimit limit) {
            int number = PermissionAPI.getPermission(player, LIMITS.get(limit));
            return number < 0 ? OptionalInt.empty() : OptionalInt.of(number);
        }
    }

    /**
     * A helper function to describe all permissions, without another mod the permission level of the player counts
     */
    private static Map<Permission, PermissionNode<Boolean>> createPermissions() {
        Map<Permission, PermissionNode<Boolean>> nodes = new EnumMap<>(Permission.class);
        for (Permission permission : Permission.values()) {
            // There is no player if someone asks about a player who is offline
            nodes.put(permission, new PermissionNode<>(VividPaintings.MOD_ID, permission.path(), PermissionTypes.BOOLEAN,
                    (player, id, context) -> player != null && Platform.hasLevel(player, permission)));
        }
        return nodes;
    }

    /**
     * A helper function to describe the numbers, without another mod nobody has one
     */
    private static Map<QuotaLimit, PermissionNode<Integer>> createLimits() {
        Map<QuotaLimit, PermissionNode<Integer>> nodes = new EnumMap<>(QuotaLimit.class);
        for (QuotaLimit limit : QuotaLimit.values()) {
            nodes.put(limit, new PermissionNode<>(VividPaintings.MOD_ID, limit.path(), PermissionTypes.INTEGER, (player, id, context) -> NO_LIMIT));
        }
        return nodes;
    }

    /**
     * Constructor
     * <br>Registers everything, called once by NeoForge
     */
    public VividPaintingsNeoForge(IEventBus modBus) {
        Platform.start(new NeoForgePlatform(), FMLPaths.CONFIGDIR.get());

        // Items, entity and recipes
        modBus.addListener(RegisterEvent.class, event -> {
            event.register(Registries.DATA_COMPONENT_TYPE, Content.PAINTING_ID, () -> Content.PAINTING_DATA);
            event.register(Registries.DATA_COMPONENT_TYPE, Content.WAND_ID, () -> Content.WAND_DATA);
            event.register(Registries.ITEM, Content.PAINTING_ID, Content::paintingItem);
            event.register(Registries.ITEM, Content.WAND_ID, Content::wandItem);
            event.register(Registries.ENTITY_TYPE, Content.PAINTING_ID, () -> Content.PAINTING_ENTITY);
            event.register(Registries.RECIPE_SERIALIZER, Content.COPY_RECIPE_ID, () -> Content.COPY_RECIPE);
            event.register(Registries.RECIPE_SERIALIZER, Content.UPGRADE_RECIPE_ID, () -> Content.UPGRADE_RECIPE);
        });
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.insertAfter(new ItemStack(Items.PAINTING), new ItemStack(Content.paintingItem()), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                event.insertAfter(new ItemStack(Content.paintingItem()), new ItemStack(Content.wandItem()), CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
            }
        });

        // Network, NeoForge calls all handlers on the main thread.
        // These have to stay lambdas instead of method references, as those would load client classes on a dedicated server
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar(String.valueOf(Protocol.VERSION))
                .playToServer(Network.ToServer.TYPE, Network.ToServer.CODEC, (packet, context) -> Network.receive((ServerPlayer) context.player(), packet))
                .playToClient(Network.ToClient.TYPE, Network.ToClient.CODEC, (packet, context) -> Network.receive(packet)));

        // Events
        NeoForge.EVENT_BUS.addListener(PermissionGatherEvent.Nodes.class, event -> {
            PERMISSIONS.values().forEach(event::addNodes);
            LIMITS.values().forEach(event::addNodes);
        });
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> event.getDispatcher().register(GameCommands.server()));
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> PaintingServer.start(new GameServer(event.getServer())));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> PaintingServer.stop());
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            if (PaintingServer.get() != null) {
                PaintingServer.get().tick();
            }
        });
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (PaintingServer.get() != null && event.getEntity() instanceof ServerPlayer player) {
                PaintingServer.get().playerJoined(new GameUser(player));
            }
        });
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            if (PaintingServer.get() != null) {
                PaintingServer.get().playerLeft(event.getEntity().getUUID());
            }
        });
    }
}
