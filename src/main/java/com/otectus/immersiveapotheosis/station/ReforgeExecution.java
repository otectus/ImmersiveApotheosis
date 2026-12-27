package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Atomic BINDING and SETTLING execution for Simple and Full Reforging Tables (§3.1 & §3.2).
 * Executes native {@code ReforgingResultSlot#safeTake(1, 1, player)} exactly once at BINDING,
 * seals the paid roll in {@code Tx.Outcome} and the exclusive original in {@code Tx.Failure},
 * and never manually modifies {@code apoth_reforge_seed}.
 */
public final class ReforgeExecution {

    public static StationAdapter.BindResult bind(StationTransaction.Context txCtx, ServerPlayer player,
                                                 Quote expectedQuote, UUID txId, boolean bypass, long ruleEpoch) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        ReforgeQuote.Inspection fresh = ReforgeQuote.inspect(host, before, player, ruleEpoch);
        if (!fresh.quote().ready()) {
            return StationAdapter.BindResult.fail(fresh.quote().reason());
        }
        if (!fresh.quote().fingerprint().equals(expectedQuote.fingerprint())) {
            return StationAdapter.BindResult.fail(StationReason.CHANGED);
        }

        int choice = fresh.quote().selectedIndex();
        ItemStack original = before.findRole(StationRecord.Role.TARGET, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (original.isEmpty()) return StationAdapter.BindResult.fail(StationReason.NO_TARGET);

        ItemStack expectedOffer = fresh.offeredStacks()[choice];
        int matBefore = host.getNativeCopy(0).getCount();
        int sigilBefore = host.getNativeCopy(1).getCount();
        int matCost = fresh.matCosts()[choice];
        int sigilCost = fresh.sigilCosts()[choice];
        int pointsCost = fresh.pointCosts()[choice];
        boolean creative = player.getAbilities().instabuild;

        ItemStack taken;
        txCtx.enterIrreversibleHook(txId);
        try (AdapterScope ignored = AdapterScope.open(ReforgeExecution.class, player.getUUID(),
                host.level().dimension(), host.pos(), StationRecord.Op.REFORGE)) {
            ReforgingMenu menu = new ReforgingMenu(0, player.getInventory(), host.pos());
            menu.getSlot(0).set(original.copy());
            if (!menu.getSlot(3).hasItem()) {
                menu.slotsChanged(new SimpleContainer(0));
            }
            Slot resultSlot = menu.getSlot(3 + choice);
            if (!StationInventory.exactMatch(resultSlot.getItem(), expectedOffer)) {
                // Seed or offer drifted before safeTake entered -> safe abort!
                throw new IllegalStateException("offer_drifted");
            }
            taken = resultSlot.safeTake(1, 1, player);
            if (taken.isEmpty() || !menu.getSlot(0).getItem().isEmpty()) {
                throw new IllegalStateException("native_safeTake_postcondition_failed");
            }
        }
        txCtx.exitIrreversibleHook();

        // Mark native tile dirty after native shrink of real slots 0 & 1!
        host.markDirty();
        int matSpent = Math.max(0, matBefore - host.getNativeCopy(0).getCount());
        int sigilSpent = Math.max(0, sigilBefore - host.getNativeCopy(1).getCount());
        if (!creative && (matSpent != matCost || sigilSpent != sigilCost)) {
            // Unexpected native balance mismatch after safeTake -> fail into quarantine via exception!
            throw new IllegalStateException("native_balance_mismatch: mat=" + matSpent + "/" + matCost
                    + " sigil=" + sigilSpent + "/" + sigilCost);
        }

        // Move original out of Roles into exclusive Tx.Failure RETURN entry; seal paid taken stack in Tx.Outcome!
        StationRecord.FailureEntry returnOriginal = new StationRecord.FailureEntry(
                StationRecord.Role.TARGET, 0, StationRecord.FailureAction.RETURN, 1, original.copy());
        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, StationRecord.Op.REFORGE, StationRecord.TxStatus.PAID, ruleEpoch,
                true, matSpent, sigilSpent, 0, creative ? 0 : pointsCost, fresh.recipeId(), choice,
                taken.copy(), List.of(returnOriginal), List.of(),
                StationRecord.HookState.RETURNED, "FULL", bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .removeRole(StationRecord.Role.TARGET, 0)
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();
        if (!StationTransaction.preflightRecord(next)) {
            throw new IllegalStateException("oversized_paid_reforge");
        }
        host.writeRecord(next);

        return StationAdapter.BindResult.bound(next, fresh.quote().tier(), false, null,
                new int[]{matSpent, sigilSpent, 0, creative ? 0 : pointsCost});
    }

    public static StationAdapter.SettleResult finish(StationTransaction.Context txCtx, @Nullable ServerPlayer player,
                                                     WorkResult workResult) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        StationRecord.TxRecord tx = before.tx();
        if (tx == null || tx.id().equals(before.lastTx()) || tx.status() == StationRecord.TxStatus.SETTLED) {
            return StationAdapter.SettleResult.fail(StationReason.STALE);
        }

        int[] spent = new int[]{tx.mat(), tx.sigils(), 0, tx.points()};

        // Failure or incomplete timeout: release original ONCE from Tx.Failure, destroy Tx.Outcome, keep full native cost.
        if (!workResult.complete() || workResult.band().isFailure()) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new StationAdapter.SettleResult(true, StationReason.OK, settled, spent,
                    workResult.band(), workResult.score(), tx.bypass());
        }

        ItemStack out = tx.copyOutcome();
        if (out.isEmpty()) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new StationAdapter.SettleResult(true, StationReason.EMPTY_OUTPUT, settled, spent,
                    OutcomeBand.FAILED, 0.0, tx.bypass());
        }

        // Frayed or Weak (non-bypass): scale existing rolled affix levels via withNewLevel, preserving all other tags/gems!
        if (!tx.bypass() && !workResult.band().grantsFull()) {
            double keep = workResult.band() == OutcomeBand.FRAYED
                    ? ServerConfig.get(ServerConfig.REFORGE_FRAYED_RETENTION)
                    : ServerConfig.effectiveWeakRetention();
            if (!allStoredAffixesResolve(out)) {
                // Reload invalidated a bound affix holder -> fall back cleanly to frozen interrupt disposition (§3.1 step 6).
                StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
                host.writeRecord(settled);
                return new StationAdapter.SettleResult(true, StationReason.RELOADED, settled, spent,
                        OutcomeBand.FAILED, 0.0, tx.bypass());
            }
            weaken(out, keep);
        }

        // Release paid result into TRAY:0, destroy Failure original!
        StationRecord next = before.toBuilder()
                .bumpRevision()
                .tx(null)
                .selection(null)
                .lastTx(tx.id(), "completed")
                .phase(StationRecord.Phase.OUTPUT)
                .putRole(StationRecord.Role.TRAY, 0, out)
                .build();
        host.writeRecord(next);

        return new StationAdapter.SettleResult(true, StationReason.OK, next, spent,
                workResult.band(), workResult.score(), tx.bypass());
    }

    /** Validates that every saved affix key inside {@code affix_data.affixes} still resolves in the live registry. */
    public static boolean allStoredAffixesResolve(ItemStack stack) {
        CompoundTag root = stack.getTagElement(AffixHelper.AFFIX_DATA);
        if (root == null || !root.contains(AffixHelper.AFFIXES)) return true;
        int rawKeys = root.getCompound(AffixHelper.AFFIXES).size();
        Map<DynamicHolder<? extends Affix>, AffixInstance> resolved = AffixHelper.getAffixes(stack);
        if (resolved.size() != rawKeys) return false;
        for (DynamicHolder<? extends Affix> holder : resolved.keySet()) {
            if (!holder.isBound()) return false;
        }
        return true;
    }

    public static void weaken(ItemStack stack, double keep) {
        double clamped = Math.max(0.0, Math.min(1.0, keep));
        Map<DynamicHolder<? extends Affix>, AffixInstance> affixes = new LinkedHashMap<>();
        AffixHelper.getAffixes(stack).forEach((affix, instance) ->
                affixes.put(affix, instance.withNewLevel((float) (instance.level() * clamped))));
        AffixHelper.setAffixes(stack, affixes);
    }

    private ReforgeExecution() {}
}
