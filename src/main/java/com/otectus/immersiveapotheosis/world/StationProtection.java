package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.station.StationReason;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side actor, reach, border, protection, and quarantined-break guards.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class StationProtection {
    /** Explicit GameTest-only player registry so FakePlayers are rejected by default in production. */
    private static final java.util.Map<UUID, java.lang.ref.WeakReference<ServerPlayer>> ALLOWED_TEST_ACTORS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void allowTestActor(ServerPlayer player) {
        if (player != null) {
            ALLOWED_TEST_ACTORS.put(player.getUUID(), new java.lang.ref.WeakReference<>(player));
        }
    }

    public static void allowTestActor(UUID playerId) {
        ALLOWED_TEST_ACTORS.put(playerId, new java.lang.ref.WeakReference<>(null));
    }

    public static void revokeTestActor(UUID playerId) {
        ALLOWED_TEST_ACTORS.remove(playerId);
    }

    /** Resolves an online player, falling back ONLY to explicitly allowed GameTest FakePlayers. */
    @javax.annotation.Nullable
    public static ServerPlayer resolvePlayer(net.minecraft.server.MinecraftServer server, UUID playerId) {
        ServerPlayer online = server.getPlayerList().getPlayer(playerId);
        if (online != null) return online;
        var ref = ALLOWED_TEST_ACTORS.get(playerId);
        return ref != null ? ref.get() : null;
    }

    public static boolean isAllowedActor(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        if (player instanceof FakePlayer && !ALLOWED_TEST_ACTORS.containsKey(player.getUUID())) {
            return false;
        }
        return true;
    }

    public static double effectiveReach(ServerPlayer player) {
        double cfg = ServerConfig.get(ServerConfig.MAX_REACH);
        double playerReach = player.getBlockReach();
        return Math.min(cfg, playerReach);
    }

    /**
     * Full admission check for any server station interaction at {@code pos}.
     */
    public static StationReason validateActorAndPos(ServerPlayer player, ServerLevel level, BlockPos pos, Vec3 hitPoint) {
        if (!isAllowedActor(player)) return StationReason.DENIED;
        if (player.serverLevel() != level) return StationReason.STALE;
        if (!level.isLoaded(pos)) return StationReason.STALE;
        if (!level.getWorldBorder().isWithinBounds(pos)) return StationReason.BLOCKED;
        if (!level.mayInteract(player, pos)) return StationReason.DENIED;
        if (!player.canReach(pos, 0.0)) return StationReason.TOO_FAR;
        double reach = effectiveReach(player);
        if (player.getEyePosition().distanceTo(hitPoint) > reach + 0.15) return StationReason.TOO_FAR;
        return StationReason.OK;
    }

    /**
     * Prevents ordinary player breaking of a QUARANTINED station until an operator inspects/recovers it (§2.3).
     */
    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (StationHosts.kindOf(event.getState()) == null) return;
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty() || !hostOpt.get().hasPersistedRecord()) return;
        StationRecord record = hostOpt.get().readRecord();
        if (record.isQuarantined()) {
            // Allow level-2+ operators in creative to deliberately clear after auditing; cancel ordinary breaks.
            boolean opCreative = event.getPlayer() instanceof ServerPlayer sp
                    && sp.hasPermissions(2) && sp.getAbilities().instabuild;
            if (!opCreative) {
                event.setCanceled(true);
            }
        }
    }

    private StationProtection() {}
}
