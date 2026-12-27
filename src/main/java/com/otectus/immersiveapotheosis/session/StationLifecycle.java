package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.Optional;

/**
 * Server lifecycle event handler for station claims, idle leases, damage/death/logout/container interruption,
 * chunk unload settlement, datapack reload epoch invalidation, and clean shutdown.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class StationLifecycle {

    /** Optional hook invoked every server tick for active work sessions (wired in Phase 1D). */
    @FunctionalInterface
    public interface WorkTicker {
        void tick(MinecraftServer server, ServerLevel level, ServerPlayer player, StationSession session);
    }

    private static volatile WorkTicker workTicker;

    public static void setWorkTicker(WorkTicker ticker) {
        workTicker = ticker;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        if (ClaimManager.activeCount() == 0) return;

        long idleLimitTicks = Math.max(5L, ServerConfig.get(ServerConfig.IDLE_SECONDS)) * 20L;
        double maxConfigReach = ServerConfig.get(ServerConfig.MAX_REACH);

        for (StationSession session : ClaimManager.activeSessions()) {
            ServerLevel level = server.getLevel(session.dimension());
            ServerPlayer player = com.otectus.immersiveapotheosis.world.StationProtection.resolvePlayer(server, session.playerId());
            if (level == null || player == null || !player.isAlive() || player.isSpectator()
                    || player.serverLevel() != level || !level.isLoaded(session.pos())) {
                StationController.interruptSession(server, session, StationReason.INTERRUPTED);
                continue;
            }
            Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, session.pos());
            if (hostOpt.isEmpty()) {
                StationController.interruptSession(server, session, StationReason.STALE);
                continue;
            }
            StationHost host = hostOpt.get();
            StationRecord record = host.readRecord();
            if (!record.incarnation().equals(session.incarnation()) || record.isQuarantined()) {
                StationController.interruptSession(server, session, StationReason.STALE);
                continue;
            }

            // Reach check
            double reach = Math.min(maxConfigReach, player.getBlockReach());
            Vec3 center = Vec3.atCenterOf(session.pos());
            if (!player.canReach(session.pos(), 0.0) || player.getEyePosition().distanceToSqr(center) > (reach + 1.0) * (reach + 1.0)) {
                StationController.interruptSession(server, session, StationReason.TOO_FAR);
                continue;
            }

            long now = level.getGameTime();
            // Arming deadline expiry
            if (record.phase() == StationRecord.Phase.ARMING) {
                if (now > session.armingExpireTick()) {
                    session.clearArming();
                    StationController.interruptSession(server, session, StationReason.LATE);
                    continue;
                }
                continue;
            }

            // Active work ticking
            if (record.phase() == StationRecord.Phase.WORKING) {
                WorkTicker ticker = workTicker;
                if (ticker != null) {
                    ticker.tick(server, level, player, session);
                }
                continue;
            }

            // Idle staging lease timeout
            if (now - session.lastActivityTick() > idleLimitTicks) {
                StationController.interruptSession(server, session, StationReason.LATE);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
        }
    }

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
        }
    }

    @SubscribeEvent
    public static void onPlayerDamage(LivingDamageEvent event) {
        if (event.getAmount() > 0F && event.getEntity() instanceof ServerPlayer player) {
            if (ClaimManager.byPlayer(player.getUUID()).isPresent()) {
                StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
            }
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
            StationController.SyncBridge bridge = StationController.syncBridge();
            if (bridge != null) bridge.sendRules(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
            StationController.SyncBridge bridge = StationController.syncBridge();
            if (bridge != null) bridge.sendRules(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            StationController.SyncBridge bridge = StationController.syncBridge();
            if (bridge != null) bridge.sendRules(player);
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // Opening another container exits any live hands-on station session.
            if (ClaimManager.byPlayer(player.getUUID()).isPresent()) {
                StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.INTERRUPTED);
            }
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        int cx = event.getChunk().getPos().x;
        int cz = event.getChunk().getPos().z;
        // Detach live sessions in this chunk while keeping durable bound records intact (never drop on unload).
        for (StationSession detached : ClaimManager.detachInChunk(level.dimension(), cx, cz, StationReason.INTERRUPTED)) {
            StationController.SyncBridge bridge = StationController.syncBridge();
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(detached.playerId());
            if (bridge != null && p != null) {
                bridge.sendResolved(p, detached, detached.activeTxId() != null ? detached.activeTxId() : new java.util.UUID(0L, 0L),
                        0L, 2, null, 0.0, StationReason.INTERRUPTED, new int[4]);
            }
        }
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) {
            StationController.SyncBridge bridge = StationController.syncBridge();
            if (bridge != null) bridge.sendRules(event.getPlayer());
            return;
        }
        MinecraftServer server = event.getPlayerList().getServer();
        StationController.bumpRuleEpoch("datapack_reload");
        StationController.interruptAll(server, StationReason.RELOADED);
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) bridge.sendRulesAll(server);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        // Attempt orderly settlement of all loaded active sessions before shutdown.
        StationController.interruptAll(event.getServer(), StationReason.INTERRUPTED);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ClaimManager.clearAll();
        StationTransaction.clearAll();
    }

    /** Helper to trigger orphaned recovery on first access to any loaded position. */
    public static Optional<StationRecord> ensureSettled(ServerLevel level, BlockPos pos) {
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty()) return Optional.empty();
        StationHost host = hostOpt.get();
        StationRecord raw = host.readRecord();
        boolean live = ClaimManager.hasLiveSessionAt(level.dimension(), pos, raw.incarnation());
        return Optional.of(StationRecovery.settleIfOrphaned(host, live));
    }

    private StationLifecycle() {}
}
