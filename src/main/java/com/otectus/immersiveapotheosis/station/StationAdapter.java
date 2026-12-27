package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Station-family adapter implementing inspection, deposit validation, atomic bind, settlement, and interruption.
 * Adapters never retain player/menu/level references across ticks.
 */
public interface StationAdapter {

    StationKind kind();

    /**
     * Pure inspection returning a {@link Quote} (or reason). Must perform zero consumption,
     * XP charge, seed rotation, random reroll, or side-effecting recipe assembly.
     */
    Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch);

    /**
     * Validates and computes the deposit of {@code held} into {@code (role, index)}.
     * Returns {@link DepositPlan#rejected(StationReason)} if illegal.
     */
    DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                            StationRecord.Role role, int index, ItemStack held, boolean depositAll);

    /**
     * Binds the operation inside a {@link StationTransaction.Context} critical section.
     * Irreversible stations execute their one native economic operation here and freeze both outcome and interrupt fallback.
     */
    BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                    UUID txId, boolean bypass, long ruleEpoch);

    /**
     * Settles completed work (or timeout) against the bound {@link StationRecord.TxRecord}.
     */
    SettleResult finish(StationTransaction.Context txCtx, @Nullable ServerPlayer player,
                        WorkResult workResult, @Nullable Object transientContext);

    /**
     * Settles interrupted/abandoned work using only the frozen {@link StationRecord.TxRecord}.
     * Must succeed even when {@code player} is null (offline recovery / chunk unload / shutdown).
     */
    default SettleResult interrupt(StationTransaction.Context txCtx, @Nullable ServerPlayer player, StationReason cause) {
        StationRecord settled = com.otectus.immersiveapotheosis.world.StationRecovery.settleFrozenInterrupt(
                txCtx.host(), txCtx.before());
        txCtx.host().writeRecord(settled);
        // Receipt only. Paid costs were already taken at bind. A failed cut debits only its frozen subset.
        var tx = txCtx.before().tx();
        int[] spent = new int[4];
        if (tx != null && !settled.isQuarantined()) {
            if (tx.paid()) spent = new int[]{tx.mat(), tx.sigils(), tx.dust(), tx.points()};
            else if (tx.op() == StationRecord.Op.CUT) spent = GemCuttingStation.computeFailureSpent(txCtx.before(), settled);
        }
        return new SettleResult(true, StationReason.INTERRUPTED, settled, spent,
                com.otectus.immersiveapotheosis.minigame.OutcomeBand.FAILED, 0.0, false);
    }

    /** Optional explicit overflow action (Salvaging Table overflow lip). */
    default StationReason handleOverflow(StationTransaction.Context txCtx, ServerPlayer player) {
        return StationReason.WRONG_ITEM;
    }

    record DepositPlan(boolean accepted, StationReason reason, int moveCount,
                       boolean intoNative, int targetSlot, StationRecord.Role targetRole, int targetIndex) {
        public static DepositPlan rejected(StationReason reason) {
            return new DepositPlan(false, reason, 0, false, -1, StationRecord.Role.TARGET, 0);
        }
        public static DepositPlan toRole(StationRecord.Role role, int index, int count) {
            return new DepositPlan(true, StationReason.OK, count, false, -1, role, index);
        }
        public static DepositPlan toNative(int slot, int count) {
            return new DepositPlan(true, StationReason.OK, count, true, slot, StationRecord.Role.MATERIAL, slot);
        }
    }

    record BindResult(boolean ok, StationReason reason, @Nullable StationRecord nextRecord,
                      int tier, boolean shortVariant, @Nullable Object transientContext,
                      int[] spentCounts) {
        public static BindResult fail(StationReason reason) {
            return new BindResult(false, reason, null, 0, false, null, new int[4]);
        }
        public static BindResult bound(StationRecord next, int tier, boolean shortVariant,
                                       @Nullable Object transientContext, int[] spentCounts) {
            return new BindResult(true, StationReason.OK, next, tier, shortVariant, transientContext, spentCounts);
        }
    }

    record SettleResult(boolean ok, StationReason reason, @Nullable StationRecord nextRecord,
                        int[] spentCounts,
                        @Nullable com.otectus.immersiveapotheosis.minigame.OutcomeBand band,
                        double score, boolean bypass) {
        public static SettleResult fail(StationReason reason) {
            return new SettleResult(false, reason, null, new int[4], null, 0.0, false);
        }
    }
}
