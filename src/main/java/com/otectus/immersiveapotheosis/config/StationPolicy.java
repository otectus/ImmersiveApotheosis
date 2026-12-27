package com.otectus.immersiveapotheosis.config;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.bridge.tanning.LeatherSalvage;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.station.StationRules;
import com.otectus.immersiveapotheosis.world.StationKind;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingMenu;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Central effective server-policy resolver and live config reload coordinator (§4.2 & §5 5B).
 * Validates legacy config fields without silently rewriting user files, bumps the station rule epoch,
 * settles in-flight sessions cleanly, closes newly covered native menus via ordinary removal,
 * refreshes open smithing menus, and broadcasts updated {@code RulesS2C} packets.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class StationPolicy {
    private static final AtomicBoolean WARNED_LEGACY_REFORGE_COST = new AtomicBoolean(false);
    private static final AtomicBoolean WARNED_RETENTION_INVERTED = new AtomicBoolean(false);

    @SubscribeEvent
    public static void onConfigLoading(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() != ServerConfig.SPEC) return;
        auditServerConfig();
    }

    @SubscribeEvent
    public static void onConfigReloading(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() != ServerConfig.SPEC) return;
        auditServerConfig();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            server.execute(() -> applyLiveReload(server, "config_reload"));
        }
    }

    /** Logs one-time warnings for legacy or clamped server config values without mutating the user's file. */
    public static void auditServerConfig() {
        ServerConfig.ReforgeFailureCost configured = ServerConfig.get(ServerConfig.REFORGE_FAILURE_COST);
        if (configured != ServerConfig.ReforgeFailureCost.FULL
                && WARNED_LEGACY_REFORGE_COST.compareAndSet(false, true)) {
            ImmersiveApotheosis.LOGGER.warn(
                    "Legacy stations.reforgeFailureCost={} configured; bound in-world reforging always uses effective FULL take semantics (original config file preserved)",
                    configured);
        }
        double frayed = ServerConfig.get(ServerConfig.REFORGE_FRAYED_RETENTION);
        double weak = ServerConfig.get(ServerConfig.REFORGE_WEAK_RETENTION);
        if (weak > frayed && WARNED_RETENTION_INVERTED.compareAndSet(false, true)) {
            ImmersiveApotheosis.LOGGER.warn(
                    "stations.reforgeWeakRetention ({}) exceeds reforgeFrayedRetention ({}); effective weak retention is clamped to {}",
                    weak, frayed, frayed);
        }
    }

    /** True iff the user's config supplies a non-FULL legacy {@code stations.reforgeFailureCost}. */
    public static boolean hasLegacyReforgeFailureCost() {
        return ServerConfig.get(ServerConfig.REFORGE_FAILURE_COST) != ServerConfig.ReforgeFailureCost.FULL;
    }

    /**
     * Applies a server policy reload safely on the server thread:
     * 1. Bumps rule epoch (invalidating unpaid quotes).
     * 2. Settles/interrupts active sessions so bound paid records deliver cleanly.
     * 3. Closes covered native menus via ordinary {@code closeContainer()} and refreshes open SmithingMenus.
     * 4. Re-applies Binding Leather salvage toggle if Immersive Tanning is active.
     * 5. Broadcasts updated {@code RulesS2C} to all connected players.
     */
    public static void applyLiveReload(MinecraftServer server, String cause) {
        StationController.bumpRuleEpoch(cause);
        StationController.interruptAll(server, StationReason.RELOADED);

        if (ImmersiveApotheosis.adventureEnabled()) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                enforceMenuPolicyForPlayer(player);
            }
            if (BridgeBootstrap.active("immersive_tanning")) {
                LeatherSalvage.rewrite(server.getRecipeManager());
            }
        }

        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) {
            bridge.sendRulesAll(server);
        }
    }

    /**
     * Closes any open covered native station menu whose hands-on mode is now enabled (via vanilla
     * {@code closeContainer()}, returning transient items), and recomputes any open {@link SmithingMenu}
     * so stale covered results are invalidated immediately (§4.2).
     */
    public static void enforceMenuPolicyForPlayer(ServerPlayer player) {
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null || menu == player.inventoryMenu) return;

        if (menu instanceof SmithingMenu smithing) {
            smithing.createResult();
            smithing.broadcastChanges();
            return;
        }
        if (menu instanceof ReforgingMenu) {
            StationKind kind = StationKind.REFORGING;
            if (menu instanceof com.otectus.immersiveapotheosis.mixin.BlockEntityMenuAccessor acc) {
                var pos = acc.immersiveapotheosis$pos();
                if (pos != null && player.serverLevel().isLoaded(pos)) {
                    StationKind resolved = com.otectus.immersiveapotheosis.world.StationHosts.kindOf(
                            player.serverLevel().getBlockState(pos));
                    if (resolved != null) kind = resolved;
                }
            }
            if (StationRules.handsOnActive(kind)) {
                player.closeContainer();
            }
        } else if (menu instanceof SalvagingMenu && StationRules.handsOnActive(StationKind.SALVAGING)) {
            player.closeContainer();
        } else if (menu instanceof GemCuttingMenu && StationRules.handsOnActive(StationKind.GEM_CUTTING)) {
            player.closeContainer();
        } else if (menu instanceof AugmentingMenu && StationRules.handsOnActive(StationKind.AUGMENTING)) {
            player.closeContainer();
        }
    }

    private StationPolicy() {}
}
