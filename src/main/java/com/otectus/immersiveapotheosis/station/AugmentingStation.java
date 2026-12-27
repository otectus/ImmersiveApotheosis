package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingMenu;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Hands-on Augmenting Table adapter (§3.5).
 * Executes native {@code AugmentingMenu#clickMenuButton(player, (index << 1) | modeBit)} exactly once at BINDING,
 * honors Apotheosis 8.x's configured sigil + XP costs, seals the changed item in {@code Tx.Outcome}
 * (omitted from view packets until settlement), and guarantees delivery of the paid item even on interruption.
 */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class AugmentingStation implements StationAdapter {
    public static final AugmentingStation INSTANCE = new AugmentingStation();

    private AugmentingStation() {}

    /** Suppresses Apotheosis's premature completion sound during bind() so climax audio fires at finish(). */
    @SubscribeEvent
    public static void onPlayLevelSound(PlayLevelSoundEvent event) {
        if (event.getLevel() != null && !event.getLevel().isClientSide() && AdapterScope.isSuppressingBindSound()) {
            event.setCanceled(true);
        }
    }

    @Override
    public StationKind kind() {
        return StationKind.AUGMENTING;
    }

    @Override
    public DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        if (record.hasOutputTray()) return DepositPlan.rejected(StationReason.TRAY_FULL);
        if (held.isEmpty()) return DepositPlan.rejected(StationReason.EMPTY_HAND);

        return switch (role) {
            case TARGET -> {
                if (record.findRole(StationRecord.Role.TARGET, 0).isPresent()) {
                    yield DepositPlan.rejected(StationReason.ROLE_FULL);
                }
                if (!AffixHelper.hasAffixes(held)) {
                    yield DepositPlan.rejected(StationReason.NO_AFFIX);
                }
                if (!ReforgeExecution.allStoredAffixesResolve(held)) {
                    yield DepositPlan.rejected(StationReason.INVALID_DATA);
                }
                if (AugmentingMenu.computeItemAffixes(held).isEmpty()) {
                    yield DepositPlan.rejected(StationReason.NO_AFFIX);
                }
                yield DepositPlan.toRole(StationRecord.Role.TARGET, 0, 1);
            }
            case ENHANCEMENT -> {
                if (!held.is(Apoth.Items.SIGIL_OF_ENHANCEMENT.value())) {
                    yield DepositPlan.rejected(StationReason.WRONG_ITEM);
                }
                ItemStack existing = host.getNativeCopy(0);
                if (!existing.isEmpty() && !StationInventory.sameItemAndData(existing, held)) {
                    yield DepositPlan.rejected(StationReason.ROLE_FULL);
                }
                int room = Math.max(1, held.getMaxStackSize()) - existing.getCount();
                if (room <= 0) yield DepositPlan.rejected(StationReason.ROLE_FULL);
                int move = depositAll ? Math.min(room, held.getCount()) : 1;
                yield DepositPlan.toNative(0, move);
            }
            default -> DepositPlan.rejected(StationReason.WRONG_ITEM);
        };
    }

    @Override
    public Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.phase() == StationRecord.Phase.OUTPUT && player.getUUID().equals(record.owner()))
            return AugmentQuote.tray(record, ruleEpoch);
        return AugmentQuote.inspect(host, record, player, ruleEpoch).quote();
    }

    @Override
    public BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                           UUID txId, boolean bypass, long ruleEpoch) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        AugmentQuote.Inspection fresh = AugmentQuote.inspect(host, before, player, ruleEpoch);
        if (!fresh.quote().ready()) {
            return BindResult.fail(fresh.quote().reason());
        }
        if (!fresh.quote().fingerprint().equals(expectedQuote.fingerprint())) {
            return BindResult.fail(StationReason.CHANGED);
        }

        int idx = fresh.resolvedIndex();
        if (idx < 0 || idx >= fresh.affixes().size() || idx > (Integer.MAX_VALUE >> 1)) {
            return BindResult.fail(StationReason.NO_CHOICE);
        }
        int modeBit = fresh.mode() == StationRecord.Mode.REROLL ? AugmentingMenu.REROLL : AugmentingMenu.UPGRADE;
        int expectedCost = fresh.sigilCost();
        int expectedPoints = fresh.pointsCost();
        int buttonId = (idx << 1) | modeBit;

        ItemStack original = before.findRole(StationRecord.Role.TARGET, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (original.isEmpty()) return BindResult.fail(StationReason.NO_TARGET);

        int sigilsBefore = host.getNativeCopy(0).getCount();
        boolean creative = player.getAbilities().instabuild;

        ItemStack changedItem;
        boolean clicked;
        txCtx.enterIrreversibleHook(txId);
        try (AdapterScope ignored = AdapterScope.open(this, player.getUUID(),
                host.level().dimension(), host.pos(), fresh.quote().op())) {
            // Transient server-only AugmentingMenu; slot 1 already references real AugmentingTableTile.inv[0].
            // Never call removed()!
            AugmentingMenu menu = new AugmentingMenu(0, player.getInventory(), host.pos());
            menu.getSlot(0).set(original.copy());
            clicked = menu.clickMenuButton(player, buttonId);
            changedItem = menu.getMainItem().copy();
        }
        txCtx.exitIrreversibleHook();

        host.markDirty();
        int sigilsSpent = Math.max(0, sigilsBefore - host.getNativeCopy(0).getCount());
        if (!clicked || changedItem.isEmpty()) {
            throw new IllegalStateException("augment_native_button_failed");
        }
        if (!creative && sigilsSpent != expectedCost) {
            throw new IllegalStateException("augment_sigil_delta_mismatch: " + sigilsSpent + "/" + expectedCost);
        }

        int pointsSpent = creative ? 0 : expectedPoints;
        // Seal paid result strictly in Tx.Outcome; omit from view packets until settlement (§3.5 step 4).
        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, fresh.quote().op(), StationRecord.TxStatus.PAID, ruleEpoch,
                true, 0, sigilsSpent, 0, pointsSpent, fresh.selectedAffixId(), idx,
                changedItem, List.of(), List.of(),
                StationRecord.HookState.RETURNED, "DELIVER_PAID", bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .removeRole(StationRecord.Role.TARGET, 0)
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();
        if (!StationTransaction.preflightRecord(next)) {
            throw new IllegalStateException("oversized_paid_augment");
        }
        host.writeRecord(next);

        return BindResult.bound(next, fresh.quote().tier(), false, null, new int[]{0, sigilsSpent, 0, pointsSpent});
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

        // Paid native augment result is ALWAYS guaranteed, even on failure/interruption (§3.5 step 5).
        ItemStack out = tx.copyOutcome();
        StationRecord.Builder b = before.toBuilder()
                .bumpRevision()
                .tx(null)
                .selection(null)
                .lastTx(tx.id(), workResult.complete() ? "completed" : "interrupted")
                .phase(out.isEmpty() ? StationRecord.Phase.EMPTY : StationRecord.Phase.OUTPUT);
        if (!out.isEmpty()) {
            b.putRole(StationRecord.Role.TRAY, 0, out);
        }
        StationRecord next = b.build();
        host.writeRecord(next);

        if (workResult.complete()) {
            boolean reroll = tx.op() == StationRecord.Op.REROLL;
            host.level().playSound(null, host.pos(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.85F, reroll ? 1.15F : 0.95F);
            host.level().playSound(null, host.pos(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.BLOCKS, 0.40F, reroll ? 1.25F : 1.05F);
        } else {
            host.level().playSound(null, host.pos(), SoundEvents.STONE_HIT, SoundSource.BLOCKS, 0.75F, 0.75F);
        }

        return new SettleResult(true, StationReason.OK, next, new int[]{0, tx.sigils(), 0, tx.points()},
                workResult.band(), workResult.score(), tx.bypass());
    }
}
