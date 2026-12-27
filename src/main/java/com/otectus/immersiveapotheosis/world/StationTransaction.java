package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.station.StationReason;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-thread critical section for station state transitions.
 * Enforces non-reentrant host locking, size and invariant preflighting, exclusive post-image installation,
 * and automatic quarantine if an exception occurs after entering an irreversible hook.
 */
public final class StationTransaction {
    public record HostKey(ResourceKey<Level> dimension, BlockPos pos) {
        public HostKey { pos = pos.immutable(); }
    }

    private static final Set<HostKey> BUSY = ConcurrentHashMap.newKeySet();

    public static boolean isBusy(ResourceKey<Level> dimension, BlockPos pos) {
        return BUSY.contains(new HostKey(dimension, pos));
    }

    public static void clearAll() {
        BUSY.clear();
    }

    public static final class Context {
        private final StationHost host;
        private final StationRecord before;
        private final List<ItemStack> nativeBefore;
        private boolean hookEntered;
        private boolean hookReturned;
        @Nullable private UUID txId;

        Context(StationHost host, StationRecord before, List<ItemStack> nativeBefore) {
            this.host = host;
            this.before = before;
            this.nativeBefore = nativeBefore;
        }

        public StationHost host() { return host; }
        public StationRecord before() { return before; }
        public List<ItemStack> nativeBefore() { return nativeBefore; }

        /** Mark that an irreversible native/external hook is about to run. */
        public void enterIrreversibleHook(UUID txId) {
            this.txId = txId;
            this.hookEntered = true;
            this.hookReturned = false;
        }

        /** Mark that the irreversible hook returned normally. */
        public void exitIrreversibleHook() {
            this.hookReturned = true;
        }

        public boolean isHookAmbiguous() {
            return hookEntered && !hookReturned;
        }

        @Nullable public UUID txId() { return txId; }
    }

    @FunctionalInterface
    public interface Body<T> {
        T run(Context ctx) throws Exception;
    }

    public record Outcome<T>(boolean committed, StationReason reason, @Nullable T value) {
        public static <T> Outcome<T> ok(T value) { return new Outcome<>(true, StationReason.OK, value); }
        public static <T> Outcome<T> fail(StationReason reason) { return new Outcome<>(false, reason, null); }
    }

    public static <T> Outcome<T> execute(StationHost host, Body<T> body) {
        if (!host.isValidPhysical()) return Outcome.fail(StationReason.STALE);
        HostKey key = new HostKey(host.level().dimension(), host.pos());
        if (!BUSY.add(key)) {
            return Outcome.fail(StationReason.BUSY);
        }
        StationRecord before = host.readRecord();
        List<ItemStack> nativeBefore = host.copyNativeSlots();
        Context ctx = new Context(host, before, nativeBefore);
        try {
            T result = body.run(ctx);
            return Outcome.ok(result);
        } catch (Throwable t) {
            if (ctx.hookEntered) {
                // Ambiguous or post-hook failure: NEVER retry or refund. Quarantine and retain evidence.
                ImmersiveApotheosis.LOGGER.error(
                        "Station transaction fault after entering hook at {} ({}); quarantining host",
                        host.pos(), host.kind().id, t);
                CompoundTag rawBefore = StationCodec.save(before);
                StationRecord quarantined = before.toBuilder()
                        .bumpRevision()
                        .phase(StationRecord.Phase.QUARANTINED)
                        .lastTx(ctx.txId() != null ? ctx.txId() : before.lastTx(), "fault")
                        .fault(new StationRecord.FaultRecord(
                                "hook_fault:" + t.getClass().getSimpleName(), rawBefore, host.level().getGameTime()))
                        .build();
                host.writeRecord(quarantined);
                return Outcome.fail(StationReason.FAULT);
            }
            // Before any irreversible hook: safe local rollback of native slots + record.
            ImmersiveApotheosis.LOGGER.warn("Station transaction aborted before hook at {} ({}): {}",
                    host.pos(), host.kind().id, t.toString());
            for (int i = 0; i < nativeBefore.size(); i++) {
                host.setNative(i, nativeBefore.get(i));
            }
            if (before.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                host.clearRecord();
            } else {
                host.writeRecord(before);
            }
            return Outcome.fail(StationReason.CHANGED);
        } finally {
            BUSY.remove(key);
        }
    }

    /**
     * Validates record size and disjoint ownership invariants before writing a new record.
     */
    public static boolean preflightRecord(StationRecord candidate) {
        if (candidate.roles().size() > StationRecord.MAX_RESULT_STACKS + 32) return false;
        if (candidate.tx() != null && candidate.tx().ranges().size() > StationRecord.MAX_OUTPUT_DESCRIPTORS) return false;
        CompoundTag encoded = StationCodec.save(candidate);
        return StationCodec.estimateSizeBytes(encoded) <= StationRecord.MAX_RECORD_BYTES;
    }

    private StationTransaction() {}
}
