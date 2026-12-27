package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.mixin.SalvagingMenuInvoker;
import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Hands-on Salvaging Table adapter (§3.3).
 * Replaces batch inputs with immutable per-output SalvageRange descriptors at BINDING,
 * packs results into the six native output slots plus OVERFLOW tray, and preserves Apotheosis's
 * native {@code SalvagingMenu#giveItem} callback strictly on explicit overflow handoff.
 */
public final class SalvagingStation implements StationAdapter {
    public static final SalvagingStation INSTANCE = new SalvagingStation();
    public static final int INPUTS = 12;
    public static final int OUTPUTS_FROM = 12;
    public static final int OUTPUTS_TO = 18;

    private record ShortContext(List<SalvagePlan.LiveDescriptor> liveDescriptors, boolean shortVariant, boolean bypass) {}

    private SalvagingStation() {}

    @Override
    public StationKind kind() {
        return StationKind.SALVAGING;
    }

    @Override
    public DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        if (role != StationRecord.Role.BATCH) return DepositPlan.rejected(StationReason.WRONG_ITEM);
        if (host.hasAnyNativeItems() || record.hasOutputTray()) {
            return DepositPlan.rejected(StationReason.TRAY_FULL);
        }
        if (held.isEmpty()) return DepositPlan.rejected(StationReason.EMPTY_HAND);
        ItemStack single = held.copy();
        single.setCount(1);
        if (SalvagingMenu.findMatch(host.level(), single) == null) {
            return DepositPlan.rejected(StationReason.NO_RECIPE);
        }
        int freeIdx = firstFreeBatchIndex(record);
        if (freeIdx < 0) return DepositPlan.rejected(StationReason.ROLE_FULL);
        return DepositPlan.toRole(StationRecord.Role.BATCH, freeIdx, 1);
    }

    private static int firstFreeBatchIndex(StationRecord record) {
        boolean[] used = new boolean[StationRecord.MAX_SALVAGE_SOURCES];
        for (StationRecord.RoleEntry e : record.rolesOf(StationRecord.Role.BATCH)) {
            if (e.index() >= 0 && e.index() < used.length) used[e.index()] = true;
        }
        for (int i = 0; i < used.length; i++) if (!used[i]) return i;
        return -1;
    }

    @Override
    public Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.phase() == StationRecord.Phase.OUTPUT || host.hasAnyNativeItems() || record.hasOutputTray()) {
            return Quote.unavailable(StationKind.SALVAGING, StationRecord.Op.SALVAGE, StationReason.TRAY_FULL, ruleEpoch);
        }
        List<StationRecord.RoleEntry> batch = record.rolesOf(StationRecord.Role.BATCH);
        SalvagePlan.Result plan = SalvagePlan.build(host.level(), batch);
        if (!plan.valid()) {
            return Quote.unavailable(StationKind.SALVAGING, StationRecord.Op.SALVAGE, plan.reason(), ruleEpoch);
        }

        List<Quote.Detail> details = new ArrayList<>();
        for (StationRecord.SalvageRange sr : plan.ranges()) {
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(sr.stack().getItem());
            if (id != null) {
                details.add(new Quote.Detail(id, Math.min(1000, sr.max()), 0));
            }
        }
        int page = record.selection() != null ? Math.floorMod(record.selection().page(), batch.size()) : 0;
        ItemStack focused = batch.get(page).stack();
        ResourceLocation focusedKey = ForgeRegistries.ITEMS.getKey(focused.getItem());
        if (focusedKey == null) focusedKey = new ResourceLocation("minecraft", "air");

        Quote.Entry entry = new Quote.Entry(
                page, focusedKey, null,
                0, 0, 0, 0, 0, true,
                plan.embeddedGems(), batch.size(), plan.totalMin(), plan.totalMax(), details);

        return new Quote(UUID.randomUUID(), StationKind.SALVAGING, StationRecord.Op.SALVAGE,
                page, batch.size(), page, StationRecord.Mode.NONE, StationReason.OK,
                ruleEpoch, plan.maxTier(), true, plan.shortVariant(), plan.fingerprint(), List.of(entry));
    }

    @Override
    public BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                           UUID txId, boolean bypass, long ruleEpoch) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        if (host.hasAnyNativeItems() || before.hasOutputTray()) {
            return BindResult.fail(StationReason.TRAY_FULL);
        }
        List<StationRecord.RoleEntry> batch = before.rolesOf(StationRecord.Role.BATCH);
        SalvagePlan.Result plan = SalvagePlan.build(host.level(), batch);
        if (!plan.valid()) return BindResult.fail(plan.reason());
        if (!plan.fingerprint().equals(expectedQuote.fingerprint())) {
            return BindResult.fail(StationReason.CHANGED);
        }

        // Replace accepted units with immutable SalvageRange descriptors atomically (never both inputs and outputs!).
        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, StationRecord.Op.SALVAGE, StationRecord.TxStatus.RESERVED, ruleEpoch,
                false, 0, 0, 0, 0, null, 0, ItemStack.EMPTY, List.of(), plan.ranges(),
                StationRecord.HookState.NONE, "MIN_ON_ABORT", bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .removeAllRoles(StationRecord.Role.BATCH)
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();

        if (!StationTransaction.preflightRecord(next)) {
            return BindResult.fail(StationReason.OVERSIZED);
        }
        host.writeRecord(next);

        ShortContext ctx = (plan.shortVariant() || bypass)
                ? new ShortContext(plan.liveDescriptors(), plan.shortVariant(), bypass)
                : null;
        return BindResult.bound(next, plan.maxTier(), plan.shortVariant(), ctx, new int[4]);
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

        List<ItemStack> outputs;
        if (transientContext instanceof ShortContext sc && (sc.bypass() || (sc.shortVariant() && workResult.complete()))) {
            outputs = SalvagePlan.evaluateNativeRandom(sc.liveDescriptors(), host.level().random);
        } else if (transientContext instanceof ShortContext sc && sc.shortVariant() && !workResult.complete()) {
            outputs = SalvagePlan.evaluateMinimum(tx.ranges());
        } else {
            outputs = SalvagePlan.evaluatePerformed(tx.ranges(), workResult.score());
        }

        StationInventory.PackResult packed = StationInventory.packIntoCopies(
                host.copyNativeSlots(), outputs, host.nativeSlotCount());
        if (packed.overflow().size() > StationRecord.MAX_RESULT_STACKS) {
            return SettleResult.fail(StationReason.OVERSIZED);
        }

        // Commit 6 native output slots once, queue surplus into OVERFLOW roles.
        for (int i = 0; i < packed.nativeSlots().size(); i++) {
            host.setNative(i, packed.nativeSlots().get(i));
        }

        StationRecord.Builder b = before.toBuilder()
                .bumpRevision()
                .tx(null)
                .selection(null)
                .lastTx(tx.id(), workResult.complete() ? "completed" : "interrupted");

        int overflowIdx = nextFreeOverflowIndex(before);
        for (ItemStack extra : packed.overflow()) {
            b.putRole(StationRecord.Role.OVERFLOW, overflowIdx++, extra);
        }
        boolean hasAnyOutput = host.hasAnyNativeItems() || !packed.overflow().isEmpty() || before.hasOutputTray();
        b.phase(hasAnyOutput ? StationRecord.Phase.OUTPUT : StationRecord.Phase.EMPTY);
        if (!hasAnyOutput) b.owner(null).ownerUntil(0L);

        StationRecord next = b.build();
        if (next.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
            host.clearRecord();
        } else {
            host.writeRecord(next);
        }
        host.level().playSound(null, host.pos(), SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 1.0F, 0.9F);

        return new SettleResult(true, StationReason.OK, next, new int[4], workResult.band(), workResult.score(), tx.bypass());
    }

    /**
     * Explicit crouch-use on the overflow lip: detaches OVERFLOW stacks once before entering the native
     * {@code SalvagingMenu#giveItem} callback (preserving Runic Skills' salvage bonus hook without double payout, §3.3).
     */
    @Override
    public StationReason handleOverflow(StationTransaction.Context txCtx, ServerPlayer player) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        List<StationRecord.RoleEntry> overflow = before.rolesOf(StationRecord.Role.OVERFLOW);
        if (overflow.isEmpty()) return StationReason.EMPTY_OUTPUT;

        List<ItemStack> detached = new ArrayList<>(overflow.size());
        for (StationRecord.RoleEntry e : overflow) {
            if (!e.stack().isEmpty()) detached.add(e.copyStack());
        }

        // Clear ownership of overflow entries BEFORE invoking any external callback!
        StationRecord.Builder b = before.toBuilder()
                .bumpRevision()
                .removeAllRoles(StationRecord.Role.OVERFLOW);
        boolean stillHasOut = host.hasAnyNativeItems() || !b.rolesView().isEmpty();
        b.phase(stillHasOut ? StationRecord.Phase.OUTPUT : StationRecord.Phase.EMPTY);
        if (!stillHasOut) b.owner(null).ownerUntil(0L);
        StationRecord cleared = b.build();
        if (cleared.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
            host.clearRecord();
        } else {
            host.writeRecord(cleared);
        }

        UUID opId = UUID.randomUUID();
        txCtx.enterIrreversibleHook(opId);
        try (AdapterScope ignored = AdapterScope.open(this, player.getUUID(), host.level().dimension(), host.pos(), StationRecord.Op.SALVAGE)) {
            // Transient server-only native menu with zero inputs; never opened or closed via removed().
            SalvagingMenu ephemeral = new SalvagingMenu(0, player.getInventory(), host.pos());
            for (ItemStack stack : detached) {
                ((SalvagingMenuInvoker) ephemeral).immersiveapotheosis$giveItem(player, stack);
            }
        }
        txCtx.exitIrreversibleHook();
        player.inventoryMenu.broadcastChanges();
        return StationReason.OK;
    }

    private static int nextFreeOverflowIndex(StationRecord record) {
        int next = 0;
        for (StationRecord.RoleEntry e : record.rolesOf(StationRecord.Role.OVERFLOW)) {
            if (e.index() >= next) next = e.index() + 1;
        }
        return next;
    }

    /** Temporary legacy bridge hook until Phase 4C deletes SalvagingMenuMixin. */
    public static boolean onButton(SalvagingMenu menu, net.minecraft.world.entity.player.Player player) {
        return false;
    }
}
