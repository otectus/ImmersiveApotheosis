package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Hands-on Socketing and Sigils adapter on {@code minecraft:smithing_table} (§3.6).
 * Covers {@code SocketingRecipe}, {@code AddSocketsRecipe} (including data-defined superior variants),
 * {@code WithdrawalRecipe}, and {@code UnnamingRecipe} while keeping ordinary vanilla smithing untouched.
 */
public final class SocketingStation implements StationAdapter {
    public static final SocketingStation INSTANCE = new SocketingStation();

    private record BindContext(StationRecord.Op op, @Nullable ResourceLocation recipeId, int boundedWear) {}

    private SocketingStation() {}

    @Override
    public StationKind kind() {
        return StationKind.SOCKETING;
    }

    @Override
    public DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        if (record.hasOutputTray()) return DepositPlan.rejected(StationReason.TRAY_FULL);
        if (held.isEmpty()) return DepositPlan.rejected(StationReason.EMPTY_HAND);

        return switch (role) {
            case BASE -> {
                if (record.findRole(StationRecord.Role.BASE, 0).isPresent()) {
                    yield DepositPlan.rejected(StationReason.ROLE_FULL);
                }
                if (!SmithingRoute.INSTANCE.isOptInBase(host.level(), held)) {
                    yield DepositPlan.rejected(StationReason.INVALID_BASE);
                }
                yield DepositPlan.toRole(StationRecord.Role.BASE, 0, 1);
            }
            case ADDITION -> {
                if (record.findRole(StationRecord.Role.ADDITION, 0).isPresent()) {
                    yield DepositPlan.rejected(StationReason.ROLE_FULL);
                }
                if (!SmithingRoute.INSTANCE.isOptInAddition(host.level(), held)) {
                    yield DepositPlan.rejected(StationReason.WRONG_ITEM);
                }
                yield DepositPlan.toRole(StationRecord.Role.ADDITION, 0, 1);
            }
            default -> DepositPlan.rejected(StationReason.WRONG_ITEM);
        };
    }

    @Override
    public Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        return SmithingPlan.inspect(host, record, player, ruleEpoch).quote();
    }

    @Override
    public BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                           UUID txId, boolean bypass, long ruleEpoch) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        SmithingPlan.Inspection fresh = SmithingPlan.inspect(host, before, player, ruleEpoch);
        if (!fresh.quote().ready() || fresh.recipe() == null || fresh.op() == null) {
            return BindResult.fail(fresh.quote().reason());
        }
        if (!fresh.quote().fingerprint().equals(expectedQuote.fingerprint())) {
            return BindResult.fail(StationReason.CHANGED);
        }

        ItemStack base = before.findRole(StationRecord.Role.BASE, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (base.isEmpty()) return BindResult.fail(StationReason.NO_TARGET);

        int boundedWear = fresh.op() == StationRecord.Op.SOCKET
                ? SmithingExecution.precomputeSocketFailureWear(host.level(), base, player, txId)
                : 0;

        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, fresh.op(), StationRecord.TxStatus.RESERVED, ruleEpoch,
                false, 0, 0, 0, 0,
                fresh.recipeId(), boundedWear,
                ItemStack.EMPTY, List.of(), List.of(),
                StationRecord.HookState.NONE, "RELEASE_LOCKED", bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();
        if (!StationTransaction.preflightRecord(next)) {
            return BindResult.fail(StationReason.OVERSIZED);
        }
        host.writeRecord(next);

        BindContext ctx = new BindContext(fresh.op(), fresh.recipeId(), boundedWear);
        return BindResult.bound(next, fresh.quote().tier(), false, ctx, new int[4]);
    }

    @Override
    public SettleResult finish(StationTransaction.Context txCtx, @Nullable ServerPlayer player,
                               WorkResult workResult, @Nullable Object transientContext) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        StationRecord.TxRecord tx = before.tx();
        if (tx == null || tx.id().equals(before.lastTx()) || tx.status() == StationRecord.TxStatus.SETTLED) {
            return SettleResult.fail(StationReason.STALE);
        }

        StationRecord.Op op = tx.op();
        ResourceLocation recipeId = tx.recipe();
        int boundedWear = transientContext instanceof BindContext bc ? bc.boundedWear() : Math.max(0, tx.choice());

        ItemStack base = before.findRole(StationRecord.Role.BASE, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        ItemStack addition = before.findRole(StationRecord.Role.ADDITION, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);

        // Failure or interruption: NEVER run assemble or onCraft; leave both roles recoverable (§3.6 step 1).
        if (!workResult.complete() || workResult.score() < 50.0) {
            StationRecord.Builder b = before.toBuilder()
                    .bumpRevision()
                    .tx(null)
                    .lastTx(tx.id(), workResult.complete() ? "failed" : "interrupted")
                    .phase(StationRecord.Phase.STAGED);
            if (workResult.complete() && op == StationRecord.Op.SOCKET && boundedWear > 0 && !base.isEmpty()) {
                ItemStack worn = SmithingExecution.applyBoundedFailureWear(base, boundedWear, player);
                b.putRole(StationRecord.Role.BASE, 0, worn);
            }
            StationRecord next = b.build();
            host.writeRecord(next);
            return new SettleResult(true, workResult.complete() ? StationReason.OK : StationReason.INTERRUPTED,
                    next, new int[4], workResult.band(), workResult.score(), tx.bypass());
        }

        // Success (score >= 50, complete): revalidate & execute once.
        SmithingExecution.Outcome exec = SmithingExecution.executeSingle(
                txCtx, this, player, tx.id(), op, recipeId, base, addition);
        if (!exec.ok() || exec.output().isEmpty()) {
            StationRecord unlocked = before.toBuilder()
                    .bumpRevision()
                    .tx(null)
                    .lastTx(tx.id(), "rejected_" + exec.reason().id)
                    .phase(StationRecord.Phase.STAGED)
                    .build();
            host.writeRecord(unlocked);
            return new SettleResult(true, exec.reason(), unlocked, new int[4],
                    workResult.band(), workResult.score(), tx.bypass());
        }

        // Consume 1 base and 1 addition (single-unit roles), install single result into TRAY:0.
        StationRecord.Builder b = before.toBuilder()
                .bumpRevision()
                .removeRole(StationRecord.Role.BASE, 0)
                .removeRole(StationRecord.Role.ADDITION, 0)
                .putRole(StationRecord.Role.TRAY, 0, exec.output())
                .tx(null)
                .selection(null)
                .lastTx(tx.id(), "completed")
                .phase(StationRecord.Phase.OUTPUT);
        StationRecord next = b.build();
        host.writeRecord(next);

        return new SettleResult(true, StationReason.OK, next, new int[]{0, 1, 0, 0},
                workResult.band(), workResult.score(), tx.bypass());
    }
}
