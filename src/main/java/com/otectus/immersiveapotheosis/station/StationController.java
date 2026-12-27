package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Central server coordinator for all six hands-on station hosts.
 * Owns adapter dispatch, rule-epoch generation, owner verification, recovery, and lifecycle detachment.
 */
public final class StationController {
    private static final Map<StationKind, StationAdapter> ADAPTERS = new EnumMap<>(StationKind.class);
    private static final AtomicLong RULE_EPOCH = new AtomicLong(1L);
    private static volatile String lastSanitizedReason = "none";

    public interface SyncBridge {
        void broadcastView(ServerLevel level, BlockPos pos, StationRecord record, @Nullable StationSession session);
        void sendOwnerView(ServerPlayer player, StationSession session, StationRecord record, Quote quote);
        void sendResolved(ServerPlayer player, StationSession session, UUID txId, long revision,
                          int disposition, @Nullable com.otectus.immersiveapotheosis.minigame.OutcomeBand band,
                          double score, StationReason reason, int[] spentCounts);
        void sendForget(ServerLevel level, BlockPos pos, StationRecord record, StationReason reason);
        void sendActionHint(ServerPlayer player, StationReason reason);
        void sendRules(ServerPlayer player);
        void sendRulesAll(MinecraftServer server);
    }

    @Nullable private static volatile SyncBridge syncBridge;

    public static void setSyncBridge(@Nullable SyncBridge bridge) {
        syncBridge = bridge;
    }

    @Nullable
    public static SyncBridge syncBridge() {
        return syncBridge;
    }

    public static void registerAdapter(StationAdapter adapter) {
        ADAPTERS.put(adapter.kind(), adapter);
    }

    @Nullable
    public static StationAdapter adapter(StationKind kind) {
        return ADAPTERS.get(kind);
    }

    public static long ruleEpoch() {
        return RULE_EPOCH.get();
    }

    public static long bumpRuleEpoch(String cause) {
        long next = RULE_EPOCH.incrementAndGet();
        lastSanitizedReason = cause;
        ImmersiveApotheosis.LOGGER.debug("Station rule epoch bumped to {} ({})", next, cause);
        return next;
    }

    public static String lastSanitizedReason() {
        return lastSanitizedReason;
    }

    public static void recordSanitizedReason(StationReason reason) {
        if (reason != null && reason != StationReason.OK) {
            lastSanitizedReason = reason.id;
        }
    }

    /** Checks whether {@code player} can collect/operate items at {@code record} given owner protection expiry. */
    public static boolean canAccessOwned(StationRecord record, ServerPlayer player, long gameTime) {
        UUID owner = record.owner();
        if (owner == null || owner.equals(player.getUUID())) return true;
        if (record.isLockedForWork() || record.phase() == StationRecord.Phase.ARMING) return false;
        // Expired owner protection allows manual retrieval of settled/recovery/staged items (never crafting).
        return record.ownerUntil() > 0L && gameTime >= record.ownerUntil();
    }

    /** Checks whether {@code player} owns or can claim this host for active crafting. */
    public static boolean canCraftAt(StationRecord record, ServerPlayer player, long gameTime) {
        if (record.isQuarantined()) return false;
        UUID owner = record.owner();
        if (owner == null) return true;
        if (owner.equals(player.getUUID())) return true;
        return false;
    }

    /** Interrupts and settles any live session owned by {@code playerId} (logout, death, damage, dimension change). */
    public static void interruptPlayer(MinecraftServer server, UUID playerId, StationReason cause) {
        Optional<StationSession> opt = ClaimManager.byPlayer(playerId);
        if (opt.isEmpty()) return;
        interruptSession(server, opt.get(), cause);
    }

    /** Interrupts and settles one live session cleanly, releasing its claim and updating watchers. */
    public static void interruptSession(@Nullable MinecraftServer server, StationSession session, StationReason cause) {
        if (server == null) server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            ClaimManager.release(session, cause);
            return;
        }
        ServerLevel level = server.getLevel(session.dimension());
        ServerPlayer player = com.otectus.immersiveapotheosis.world.StationProtection.resolvePlayer(server, session.playerId());
        // Release from claim manager first so reentrant hooks cannot observe the old session.
        ClaimManager.release(session, cause);
        if (level == null || !level.isLoaded(session.pos())) return;

        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, session.pos());
        if (hostOpt.isEmpty()) return;
        StationHost host = hostOpt.get();
        StationRecord before = host.readRecord();
        if (!before.incarnation().equals(session.incarnation())) return;

        if (before.phase() == StationRecord.Phase.ARMING) {
            StationTransaction.execute(host, ctx -> {
                StationRecord disarmed = StationRecovery.disarmToStagedOrEmpty(host, ctx.before());
                if (disarmed.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                    host.clearRecord();
                } else {
                    host.writeRecord(disarmed);
                }
                return disarmed;
            });
            StationRecord after = host.readRecord();
            boolean nowEmpty = after.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems();
            if (syncBridge != null) {
                if (nowEmpty) {
                    syncBridge.sendForget(level, host.pos(), before.toBuilder().bumpRevision().build(), cause);
                } else {
                    syncBridge.broadcastView(level, host.pos(), after, null);
                }
                if (player != null) {
                    syncBridge.sendResolved(player, session, new UUID(0L, 0L), after.revision(),
                            0, null, 0.0, cause, new int[4]);
                    if (!nowEmpty) {
                        com.otectus.immersiveapotheosis.world.StationRouter.refreshQuoteAndSync(host, player, after);
                    }
                }
            }
            return;
        }

        if (before.isLockedForWork()) {
            UUID txId = before.tx() != null ? before.tx().id() : new UUID(0L, 0L);
            StationTransaction.Outcome<StationAdapter.SettleResult> outcome = StationTransaction.execute(host, ctx -> {
                StationAdapter adapter = ADAPTERS.get(host.kind());
                if (adapter != null) {
                    return adapter.interrupt(ctx, player, cause);
                }
                StationRecord settled = StationRecovery.settleFrozenInterrupt(host, ctx.before());
                host.writeRecord(settled);
                return new StationAdapter.SettleResult(true, cause, settled, new int[4],
                        com.otectus.immersiveapotheosis.minigame.OutcomeBand.FAILED, 0.0, false);
            });
            StationRecord after = host.readRecord();
            boolean nowEmpty = after.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems();
            if (syncBridge != null) {
                if (nowEmpty) {
                    syncBridge.sendForget(level, host.pos(), before.toBuilder().bumpRevision().build(), cause);
                } else {
                    syncBridge.broadcastView(level, host.pos(), after, null);
                }
                if (player != null) {
                    int disp = outcome.committed() && !after.isQuarantined() ? 2 : 4;
                    int[] spent = outcome.value() != null ? outcome.value().spentCounts() : new int[4];
                    syncBridge.sendResolved(player, session, txId, after.revision(),
                            disp, com.otectus.immersiveapotheosis.minigame.OutcomeBand.FAILED, 0.0, cause, spent);
                    if (!nowEmpty) {
                        com.otectus.immersiveapotheosis.world.StationRouter.refreshQuoteAndSync(host, player, after);
                    }
                }
            }
            return;
        }

        // Idle lease release on STAGED/READY/OUTPUT/RECOVERY: keep items protected for ownerProtectionSeconds.
        long now = level.getGameTime();
        long protectionTicks = Math.max(0L, ServerConfig.get(ServerConfig.OWNER_PROTECTION_SECONDS)) * 20L;
        if (before.owner() != null && before.ownerUntil() == 0L && (!before.roles().isEmpty() || host.hasAnyNativeItems())) {
            StationTransaction.execute(host, ctx -> {
                StationRecord updated = ctx.before().toBuilder()
                        .bumpRevision()
                        .ownerUntil(now + protectionTicks)
                        .build();
                host.writeRecord(updated);
                return updated;
            });
            if (syncBridge != null) {
                syncBridge.broadcastView(level, host.pos(), host.readRecord(), null);
            }
        }
    }

    /** Interrupts all active sessions (used on datapack reload and server shutdown). */
    public static void interruptAll(MinecraftServer server, StationReason cause) {
        for (StationSession session : ClaimManager.activeSessions()) {
            interruptSession(server, session, cause);
        }
    }

    private StationController() {}
}
