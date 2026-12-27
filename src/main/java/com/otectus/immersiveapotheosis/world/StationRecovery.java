package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic offline settlement, recovery, and host-removal drop logic.
 * An interrupted or orphaned bound record can always settle using only its frozen Tx fields
 * without requiring the offline player or recipe manager.
 */
public final class StationRecovery {
    private static final Set<StationTransaction.HostKey> REMOVING = ConcurrentHashMap.newKeySet();

    /**
     * Settles any orphaned in-flight record on first load/access/break/shutdown.
     * Returns the up-to-date {@link StationRecord}.
     */
    public static StationRecord settleIfOrphaned(StationHost host, boolean hasLiveSession) {
        StationRecord record = host.readRecord();
        if (record.isQuarantined()) return record;
        if (hasLiveSession) return record;

        if (record.phase() == StationRecord.Phase.ARMING) {
            StationRecord disarmed = disarmToStagedOrEmpty(host, record);
            if (disarmed.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                host.clearRecord();
            } else {
                host.writeRecord(disarmed);
            }
            return disarmed;
        }

        if (!record.isLockedForWork()) return record;

        StationRecord settled = settleFrozenInterrupt(host, record);
        if (settled.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
            host.clearRecord();
        } else {
            host.writeRecord(settled);
        }
        return settled;
    }

    /**
     * Pure deterministic interrupt settlement against a host's frozen {@link StationRecord.TxRecord}.
     * Used for both offline recovery and live post-bind interruption.
     */
    public static StationRecord settleFrozenInterrupt(StationHost host, StationRecord record) {
        StationRecord.TxRecord tx = record.tx();
        long now = host.level().getGameTime();
        long protectionTicks = Math.max(0L, ServerConfig.get(ServerConfig.OWNER_PROTECTION_SECONDS)) * 20L;
        long protectedUntil = record.owner() != null
                ? Math.max(record.ownerUntil(), now + protectionTicks)
                : 0L;

        if (tx == null) {
            return disarmToStagedOrEmpty(host, record).toBuilder()
                    .ownerUntil(protectedUntil)
                    .build();
        }

        // Idempotency guard: if this transaction was already terminally settled, do not replay.
        if (tx.id().equals(record.lastTx()) || tx.status() == StationRecord.TxStatus.SETTLED) {
            return record.toBuilder().bumpRevision().tx(null).build();
        }

        // Ambiguous hook fault -> quarantine without issuing items or refunding.
        if (tx.status() == StationRecord.TxStatus.FAULT
                || tx.hookState() == StationRecord.HookState.ENTERED
                || tx.hookState() == StationRecord.HookState.UNCERTAIN) {
            CompoundTag raw = StationCodec.save(record);
            return record.toBuilder()
                    .bumpRevision()
                    .phase(StationRecord.Phase.QUARANTINED)
                    .lastTx(tx.id(), "fault")
                    .fault(new StationRecord.FaultRecord("ambiguous_tx:" + tx.op().id, raw, now))
                    .build();
        }

        StationRecord.Builder b = record.toBuilder()
                .bumpRevision()
                .tx(null)
                .selection(null)
                .ownerUntil(protectedUntil)
                .lastTx(tx.id(), "interrupted");

        // 1. Paid Augmentation (upgrade/reroll): guaranteed delivery of the already-changed item.
        if (tx.paid() && (tx.op() == StationRecord.Op.UPGRADE || tx.op() == StationRecord.Op.REROLL)) {
            if (!tx.outcome().isEmpty()) {
                b.putRole(StationRecord.Role.TRAY, 0, tx.copyOutcome());
            }
            b.phase(StationRecord.Phase.OUTPUT);
            return b.build();
        }

        // 2. Salvage: emit minimum yield per frozen SalvageRange into native slots 0..5 + OVERFLOW.
        if (tx.op() == StationRecord.Op.SALVAGE) {
            List<ItemStack> minOutputs = new ArrayList<>();
            for (StationRecord.SalvageRange r : tx.ranges()) {
                if (r.min() > 0 && !r.stack().isEmpty()) {
                    ItemStack s = r.copyStack();
                    s.setCount(r.min());
                    minOutputs.add(s);
                }
            }
            StationInventory.PackResult packed = StationInventory.packIntoCopies(
                    host.copyNativeSlots(), minOutputs, host.nativeSlotCount());
            for (int i = 0; i < packed.nativeSlots().size(); i++) {
                host.setNative(i, packed.nativeSlots().get(i));
            }
            int overflowIdx = nextFreeIndex(record, StationRecord.Role.OVERFLOW);
            for (ItemStack extra : packed.overflow()) {
                b.putRole(StationRecord.Role.OVERFLOW, overflowIdx++, extra);
            }
            boolean hasOut = host.hasAnyNativeItems() || !packed.overflow().isEmpty()
                    || record.hasOutputTray();
            b.phase(hasOut ? StationRecord.Phase.OUTPUT : (b.rolesView().isEmpty() ? StationRecord.Phase.EMPTY : StationRecord.Phase.STAGED));
            return b.build();
        }

        // 3. Apply frozen FailureEntry dispositions (covers paid reforge failure returning original,
        //    gem cutting failure consuming configured subset, socketing failure with bounded wear, etc.).
        boolean placedTray = false;
        for (StationRecord.FailureEntry fe : tx.failure()) {
            switch (fe.action()) {
                case CONSUME -> {
                    Optional<StationRecord.RoleEntry> existing = findInBuilder(b.rolesView(), fe.role(), fe.index());
                    if (existing.isPresent()) {
                        ItemStack s = existing.get().copyStack();
                        int nextCount = s.getCount() - fe.count();
                        if (nextCount <= 0) b.removeRole(fe.role(), fe.index());
                        else {
                            s.setCount(nextCount);
                            b.putRolePreservingOrder(fe.role(), fe.index(), s, existing.get().placed());
                        }
                    }
                }
                case KEEP -> {
                    // Leave role intact.
                }
                case REPLACE -> {
                    if (!fe.stack().isEmpty()) {
                        b.putRole(fe.role(), fe.index(), fe.copyStack());
                    }
                }
                case RETURN -> {
                    if (!fe.stack().isEmpty()) {
                        int trayIdx = nextFreeIndexFromList(b.rolesView(), StationRecord.Role.TRAY);
                        b.putRole(StationRecord.Role.TRAY, trayIdx, fe.copyStack());
                        placedTray = true;
                    }
                }
            }
        }

        boolean hasOutput = placedTray || hasOutputInList(b.rolesView());
        if (hasOutput) {
            b.phase(StationRecord.Phase.OUTPUT);
        } else if (!b.rolesView().isEmpty() || host.hasAnyNativeItems()) {
            b.phase(StationRecord.Phase.RECOVERY);
        } else {
            b.phase(StationRecord.Phase.EMPTY).owner(null).ownerUntil(0L);
        }
        return b.build();
    }

    public static StationRecord disarmToStagedOrEmpty(StationHost host, StationRecord record) {
        boolean hasCustom = !record.roles().isEmpty();
        boolean hasNative = host.hasAnyNativeItems();
        StationRecord.Builder b = record.toBuilder().bumpRevision().tx(null);
        if (record.hasOutputTray() || (host.kind() == StationKind.SALVAGING && hasNative)) {
            b.phase(StationRecord.Phase.OUTPUT);
        } else if (hasCustom || hasNative) {
            b.phase(StationRecord.Phase.STAGED);
        } else {
            b.phase(StationRecord.Phase.EMPTY).owner(null).ownerUntil(0L).selection(null);
        }
        return b.build();
    }

    /**
     * Invoked from {@code StationRemovalMixin} at {@code BlockStateBase#onRemove} HEAD when block identity changes.
     * Drops only custom station contents AFTER clearing the record; native {@code onRemove} drops native tile slots.
     */
    public static void onHostRemoved(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState,
                                     StationKind kind, boolean isMoving) {
        StationTransaction.HostKey key = new StationTransaction.HostKey(level.dimension(), pos);
        if (!REMOVING.add(key)) return;
        try {
            // Detach live claim / session first so nothing continues operating on the removed block.
            ClaimManager.detachAt(level.dimension(), pos, com.otectus.immersiveapotheosis.station.StationReason.INTERRUPTED);

            Optional<StationHost> opt = StationHosts.resolveForRemoval(level, pos, oldState, kind);
            if (opt.isEmpty()) return;
            StationHost host = opt.get();
            if (!host.hasPersistedRecord()) return;

            StationRecord record = settleIfOrphaned(host, false);
            if (record.isQuarantined()) {
                // Unavoidable destruction of a quarantined record: archive raw evidence once, do not spawn competing copies.
                CompoundTag raw = record.fault() != null && record.fault().raw() != null
                        ? record.fault().copyRaw()
                        : StationCodec.save(record);
                String reason = record.fault() != null ? record.fault().reason() : "quarantined_removed";
                StationFaultData.get(level).recordFault(record.lastTx(), pos, kind, raw, reason, level.getGameTime());
                host.clearRecord();
                ImmersiveApotheosis.LOGGER.warn(
                        "Quarantined station at {} ({}) was removed; archived fault evidence in {}",
                        pos, kind.id, StationFaultData.DATA_KEY);
                return;
            }

            List<ItemStack> toDrop = new ArrayList<>();
            for (StationRecord.RoleEntry e : record.roles()) {
                if (!e.stack().isEmpty()) toDrop.add(e.copyStack());
            }

            // Clear ownership BEFORE spawning drops to prevent reentry duplication.
            host.clearRecord();

            if (!isMoving) {
                for (ItemStack drop : toDrop) {
                    Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, drop);
                }
            }
        } finally {
            REMOVING.remove(key);
        }
    }

    private static Optional<StationRecord.RoleEntry> findInBuilder(List<StationRecord.RoleEntry> roles,
                                                                   StationRecord.Role role, int index) {
        for (StationRecord.RoleEntry e : roles) {
            if (e.role() == role && e.index() == index) return Optional.of(e);
        }
        return Optional.empty();
    }

    private static int nextFreeIndex(StationRecord record, StationRecord.Role role) {
        return nextFreeIndexFromList(record.roles(), role);
    }

    private static int nextFreeIndexFromList(List<StationRecord.RoleEntry> roles, StationRecord.Role role) {
        int next = 0;
        for (StationRecord.RoleEntry e : roles) {
            if (e.role() == role && e.index() >= next) next = e.index() + 1;
        }
        return next;
    }

    private static boolean hasOutputInList(List<StationRecord.RoleEntry> roles) {
        for (StationRecord.RoleEntry e : roles) {
            if ((e.role() == StationRecord.Role.TRAY || e.role() == StationRecord.Role.OVERFLOW) && !e.stack().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private StationRecovery() {}
}
