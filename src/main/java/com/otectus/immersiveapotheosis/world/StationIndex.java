package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.station.StationController;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-dimension, per-chunk index of occupied station hosts plus batched ChunkWatch sync queue.
 * Never scans the whole world per tick (§2.5).
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class StationIndex {
    private static final int MAX_SYNCS_PER_TICK_PER_PLAYER = 8;

    private static final Map<ResourceKey<Level>, Map<ChunkPos, Set<BlockPos>>> OCCUPIED = new ConcurrentHashMap<>();
    private static final Map<UUID, Deque<PendingSync>> WATCH_QUEUE = new ConcurrentHashMap<>();

    private record PendingSync(ResourceKey<Level> dimension, BlockPos pos) {}

    public static void markOccupied(ResourceKey<Level> dimension, BlockPos pos) {
        ChunkPos cp = new ChunkPos(pos);
        OCCUPIED.computeIfAbsent(dimension, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(cp, k -> ConcurrentHashMap.newKeySet())
                .add(pos.immutable());
    }

    public static void markEmpty(ResourceKey<Level> dimension, BlockPos pos) {
        Map<ChunkPos, Set<BlockPos>> byChunk = OCCUPIED.get(dimension);
        if (byChunk == null) return;
        ChunkPos cp = new ChunkPos(pos);
        Set<BlockPos> set = byChunk.get(cp);
        if (set != null) {
            set.remove(pos);
            if (set.isEmpty()) byChunk.remove(cp, set);
        }
    }

    public static Set<BlockPos> inChunk(ResourceKey<Level> dimension, ChunkPos chunkPos) {
        Map<ChunkPos, Set<BlockPos>> byChunk = OCCUPIED.get(dimension);
        if (byChunk == null) return Set.of();
        Set<BlockPos> set = byChunk.get(chunkPos);
        return set == null ? Set.of() : Collections.unmodifiableSet(set);
    }

    public static int totalIndexed() {
        int total = 0;
        for (Map<ChunkPos, Set<BlockPos>> byChunk : OCCUPIED.values()) {
            for (Set<BlockPos> set : byChunk.values()) total += set.size();
        }
        return total;
    }

    public static int countInPhase(ServerLevel level, StationRecord.Phase targetPhase) {
        Map<ChunkPos, Set<BlockPos>> byChunk = OCCUPIED.get(level.dimension());
        if (byChunk == null) return 0;
        int count = 0;
        for (Set<BlockPos> positions : byChunk.values()) {
            for (BlockPos pos : positions) {
                Optional<StationHost> host = StationHosts.resolveExisting(level, pos);
                if (host.isPresent() && host.get().readRecord().phase() == targetPhase) {
                    count++;
                }
            }
        }
        return count;
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (!StationHosts.isStationBlockEntity(be)) continue;
            StationKind kind = StationHosts.kindOf(be.getBlockState());
            if (kind == null) continue;
            boolean occupied = be.getPersistentData().contains(StationRecord.NBT_KEY);
            if (!occupied && kind.nativeTile) {
                var handler = StationInventory.nativeHandlerOf(be, kind);
                if (handler != null) {
                    for (int i = 0; i < handler.getSlots(); i++) {
                        if (!handler.getStackInSlot(i).isEmpty()) {
                            occupied = true;
                            break;
                        }
                    }
                }
            }
            if (occupied) {
                markOccupied(level.dimension(), be.getBlockPos());
            }
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Map<ChunkPos, Set<BlockPos>> byChunk = OCCUPIED.get(level.dimension());
        if (byChunk != null) {
            byChunk.remove(event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ServerLevel level = event.getLevel();
        ServerPlayer player = event.getPlayer();
        ChunkPos cp = event.getPos();
        Set<BlockPos> positions = inChunk(level.dimension(), cp);
        if (positions.isEmpty()) return;
        Deque<PendingSync> queue = WATCH_QUEUE.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        for (BlockPos pos : positions) {
            queue.addLast(new PendingSync(level.dimension(), pos));
        }
    }

    @SubscribeEvent
    public static void onChunkUnwatch(ChunkWatchEvent.UnWatch event) {
        Deque<PendingSync> queue = WATCH_QUEUE.get(event.getPlayer().getUUID());
        if (queue == null) return;
        ChunkPos cp = event.getPos();
        ResourceKey<Level> dim = event.getLevel().dimension();
        queue.removeIf(p -> p.dimension().equals(dim) && (p.pos().getX() >> 4) == cp.x && (p.pos().getZ() >> 4) == cp.z);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || WATCH_QUEUE.isEmpty()) return;
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge == null) {
            WATCH_QUEUE.clear();
            return;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        for (var it = WATCH_QUEUE.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            Deque<PendingSync> q = entry.getValue();
            int sent = 0;
            while (sent < MAX_SYNCS_PER_TICK_PER_PLAYER && !q.isEmpty()) {
                PendingSync next = q.pollFirst();
                ServerLevel level = server.getLevel(next.dimension());
                if (level == null || !level.isLoaded(next.pos())) continue;
                Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, next.pos());
                if (hostOpt.isEmpty()) {
                    markEmpty(next.dimension(), next.pos());
                    continue;
                }
                StationHost host = hostOpt.get();
                StationRecord rec = host.readRecord();
                boolean live = ClaimManager.hasLiveSessionAt(level.dimension(), host.pos(), rec.incarnation());
                rec = StationRecovery.settleIfOrphaned(host, live);
                StationSession session = ClaimManager.byHost(level.dimension(), host.pos()).orElse(null);
                bridge.broadcastView(level, host.pos(), rec, session);
                sent++;
            }
            if (q.isEmpty()) it.remove();
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OCCUPIED.clear();
        WATCH_QUEUE.clear();
    }

    private StationIndex() {}
}
