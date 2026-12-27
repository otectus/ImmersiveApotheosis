package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Dual-indexed server claim manager: at most one active operator per station host
 * and at most one active station session per player UUID.
 */
public final class ClaimManager {
    private static final Map<UUID, StationSession> BY_PLAYER = new ConcurrentHashMap<>();
    private static final Map<StationTransaction.HostKey, StationSession> BY_HOST = new ConcurrentHashMap<>();

    /** Optional hook notified whenever a session is detached (wired by StationController/network). */
    private static volatile BiConsumer<StationSession, StationReason> detachListener;

    public static void setDetachListener(BiConsumer<StationSession, StationReason> listener) {
        detachListener = listener;
    }

    public static Optional<StationSession> byPlayer(UUID playerId) {
        return Optional.ofNullable(BY_PLAYER.get(playerId));
    }

    public static Optional<StationSession> byHost(ResourceKey<Level> dimension, BlockPos pos) {
        return Optional.ofNullable(BY_HOST.get(new StationTransaction.HostKey(dimension, pos)));
    }

    public static boolean hasLiveSessionAt(ResourceKey<Level> dimension, BlockPos pos, UUID incarnation) {
        StationSession s = BY_HOST.get(new StationTransaction.HostKey(dimension, pos));
        return s != null && s.incarnation().equals(incarnation);
    }

    /**
     * Acquires or returns the existing live session for {@code playerId} at {@code (dimension, pos, incarnation)}.
     * Returns empty if another player owns the host or the player already operates a different host.
     */
    public static Optional<StationSession> acquire(UUID playerId, ResourceKey<Level> dimension, BlockPos pos,
                                                   UUID incarnation, StationKind kind, long gameTime) {
        StationTransaction.HostKey key = new StationTransaction.HostKey(dimension, pos);
        StationSession existingAtHost = BY_HOST.get(key);
        if (existingAtHost != null) {
            if (existingAtHost.playerId().equals(playerId) && existingAtHost.incarnation().equals(incarnation)) {
                existingAtHost.touch(gameTime);
                return Optional.of(existingAtHost);
            }
            return Optional.empty();
        }
        StationSession existingForPlayer = BY_PLAYER.get(playerId);
        if (existingForPlayer != null) {
            return Optional.empty();
        }
        StationSession created = new StationSession(playerId, dimension, pos, incarnation, kind, gameTime);
        BY_HOST.put(key, created);
        BY_PLAYER.put(playerId, created);
        return Optional.of(created);
    }

    /** Releases a session cleanly from both indexes in finally. */
    public static boolean release(StationSession session, StationReason reason) {
        boolean removed = false;
        try {
            StationTransaction.HostKey key = new StationTransaction.HostKey(session.dimension(), session.pos());
            boolean h = BY_HOST.remove(key, session);
            boolean p = BY_PLAYER.remove(session.playerId(), session);
            removed = h || p;
        } finally {
            StationTransaction.HostKey key = new StationTransaction.HostKey(session.dimension(), session.pos());
            if (BY_HOST.get(key) == session) BY_HOST.remove(key);
            if (BY_PLAYER.get(session.playerId()) == session) BY_PLAYER.remove(session.playerId());
        }
        if (removed) {
            BiConsumer<StationSession, StationReason> listener = detachListener;
            if (listener != null) listener.accept(session, reason);
        }
        return removed;
    }

    public static Optional<StationSession> detachPlayer(UUID playerId, StationReason reason) {
        StationSession session = BY_PLAYER.get(playerId);
        if (session == null) return Optional.empty();
        release(session, reason);
        return Optional.of(session);
    }

    public static Optional<StationSession> detachAt(ResourceKey<Level> dimension, BlockPos pos, StationReason reason) {
        StationSession session = BY_HOST.get(new StationTransaction.HostKey(dimension, pos));
        if (session == null) return Optional.empty();
        release(session, reason);
        return Optional.of(session);
    }

    public static List<StationSession> detachInChunk(ResourceKey<Level> dimension, int chunkX, int chunkZ, StationReason reason) {
        List<StationSession> detached = new ArrayList<>();
        for (StationSession s : new ArrayList<>(BY_HOST.values())) {
            if (s.dimension().equals(dimension) && (s.pos().getX() >> 4) == chunkX && (s.pos().getZ() >> 4) == chunkZ) {
                if (release(s, reason)) detached.add(s);
            }
        }
        return detached;
    }

    public static Collection<StationSession> activeSessions() {
        return List.copyOf(BY_HOST.values());
    }

    public static int activeCount() {
        return BY_HOST.size();
    }

    public static void clearAll() {
        BY_HOST.clear();
        BY_PLAYER.clear();
    }

    private ClaimManager() {}
}
