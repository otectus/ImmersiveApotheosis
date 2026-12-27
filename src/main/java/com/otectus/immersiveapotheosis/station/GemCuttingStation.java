package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.advancements.AdvancementTriggers;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingMenu;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Hands-on four-input Gem Cutting Table adapter (§3.4).
 * Executes {@code recipe.getResult} then {@code recipe.decrementInputs} on one isolated set of copies
 * ONLY on completed Stable/Perfect settlement, fires {@code AdvancementTriggers.GEM_CUT} once,
 * refunds a share of actual debited dust on Perfect, and preserves both gems on failure.
 */
public final class GemCuttingStation implements StationAdapter {
    public static final GemCuttingStation INSTANCE = new GemCuttingStation();

    private record BoundCutContext(int recipeIndex, GemCuttingMenu.GemCuttingRecipe recipe,
                                   String fingerprint, boolean stock) {}

    private GemCuttingStation() {}

    @Override
    public StationKind kind() {
        return StationKind.GEM_CUTTING;
    }

    @Override
    public DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        if (record.hasOutputTray()) return DepositPlan.rejected(StationReason.TRAY_FULL);
        if (held.isEmpty()) return DepositPlan.rejected(StationReason.EMPTY_HAND);

        ItemStack existing = record.findRole(role, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        return switch (role) {
            case GEM -> {
                if (!existing.isEmpty()) yield DepositPlan.rejected(StationReason.ROLE_FULL);
                GemInstance gi = GemInstance.unsocketed(held);
                if (!gi.isValidUnsocketed()) yield DepositPlan.rejected(StationReason.BAD_GEM);
                if (!GemCuttingMenu.isValidMainGem(held)) yield DepositPlan.rejected(StationReason.MAX_GEM);
                yield DepositPlan.toRole(StationRecord.Role.GEM, 0, 1);
            }
            case TWIN -> {
                if (!existing.isEmpty()) yield DepositPlan.rejected(StationReason.ROLE_FULL);
                GemInstance gi = GemInstance.unsocketed(held);
                if (!gi.isValidUnsocketed()) yield DepositPlan.rejected(StationReason.BAD_TWIN);
                ItemStack main = record.findRole(StationRecord.Role.GEM, 0).map(StationRecord.RoleEntry::stack).orElse(ItemStack.EMPTY);
                if (!main.isEmpty()) {
                    GemInstance mainGi = GemInstance.unsocketed(main);
                    if (!gi.gem().equals(mainGi.gem()) || !gi.rarity().equals(mainGi.rarity())) {
                        yield DepositPlan.rejected(StationReason.BAD_TWIN);
                    }
                }
                yield DepositPlan.toRole(StationRecord.Role.TWIN, 0, 1);
            }
            case DUST -> {
                if (!held.is(Adventure.Items.GEM_DUST.get())) yield DepositPlan.rejected(StationReason.WRONG_ITEM);
                yield planStackable(StationRecord.Role.DUST, existing, held, depositAll);
            }
            case MATERIAL -> {
                var matRarity = RarityRegistry.getMaterialRarity(held.getItem());
                if (matRarity == null || !matRarity.isBound()) yield DepositPlan.rejected(StationReason.INVALID_MATERIAL);
                ItemStack main = record.findRole(StationRecord.Role.GEM, 0).map(StationRecord.RoleEntry::stack).orElse(ItemStack.EMPTY);
                if (!main.isEmpty()) {
                    GemInstance mainGi = GemInstance.unsocketed(main);
                    if (mainGi.isValidUnsocketed() && mainGi.rarity().isBound()
                            && CuttingPlan.stockMaterialCost(held, mainGi.rarity().get()) < 0) {
                        // Allow custom non-stock recipes only if one actually accepts this material.
                        boolean customMatch = false;
                        ItemStack dust = roleStack(record, StationRecord.Role.DUST);
                        ItemStack twin = roleStack(record, StationRecord.Role.TWIN);
                        for (GemCuttingMenu.GemCuttingRecipe r : GemCuttingMenu.RECIPES) {
                            if (!(r instanceof GemCuttingMenu.RarityUpgrade) && r.matches(main, dust, twin, held)) {
                                customMatch = true;
                                break;
                            }
                        }
                        if (!customMatch) yield DepositPlan.rejected(StationReason.INVALID_MATERIAL);
                    }
                }
                yield planStackable(StationRecord.Role.MATERIAL, existing, held, depositAll);
            }
            default -> DepositPlan.rejected(StationReason.WRONG_ITEM);
        };
    }

    private static DepositPlan planStackable(StationRecord.Role role, ItemStack existing, ItemStack held, boolean depositAll) {
        int maxStack = Math.max(1, held.getMaxStackSize());
        if (!existing.isEmpty() && !StationInventory.sameItemAndData(existing, held)) {
            return DepositPlan.rejected(StationReason.ROLE_FULL);
        }
        int room = maxStack - existing.getCount();
        if (room <= 0) return DepositPlan.rejected(StationReason.ROLE_FULL);
        int move = depositAll ? Math.min(room, held.getCount()) : 1;
        return DepositPlan.toRole(role, 0, move);
    }

    @Override
    public Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.hasOutputTray()) {
            return Quote.unavailable(StationKind.GEM_CUTTING, StationRecord.Op.CUT, StationReason.TRAY_FULL, ruleEpoch);
        }
        ItemStack main = roleStack(record, StationRecord.Role.GEM);
        ItemStack dust = roleStack(record, StationRecord.Role.DUST);
        ItemStack twin = roleStack(record, StationRecord.Role.TWIN);
        ItemStack mat = roleStack(record, StationRecord.Role.MATERIAL);

        CuttingPlan.Result plan = CuttingPlan.build(main, dust, twin, mat);
        if (!plan.valid()) {
            return Quote.unavailable(StationKind.GEM_CUTTING, StationRecord.Op.CUT, plan.reason(), ruleEpoch);
        }

        ResourceLocation key = ForgeRegistries.ITEMS.getKey(main.getItem());
        if (key == null) key = new ResourceLocation("apotheosis", "gem");
        Quote.Entry entry = new Quote.Entry(
                0, key, plan.nextRarityId(),
                plan.materialCost(), 0, plan.dustCost(), 0, 0,
                true, 0, 0, 0, 0, List.of());

        return new Quote(UUID.randomUUID(), StationKind.GEM_CUTTING, StationRecord.Op.CUT,
                0, 1, 0, StationRecord.Mode.NONE, StationReason.OK,
                ruleEpoch, plan.tier(), true, false, plan.fingerprint(), List.of(entry));
    }

    @Override
    public BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                           UUID txId, boolean bypass, long ruleEpoch) {
        StationHost host = txCtx.host();
        StationRecord before = txCtx.before();
        if (before.hasOutputTray()) return BindResult.fail(StationReason.TRAY_FULL);

        ItemStack main = roleStack(before, StationRecord.Role.GEM);
        ItemStack dust = roleStack(before, StationRecord.Role.DUST);
        ItemStack twin = roleStack(before, StationRecord.Role.TWIN);
        ItemStack mat = roleStack(before, StationRecord.Role.MATERIAL);

        CuttingPlan.Result plan = CuttingPlan.build(main, dust, twin, mat);
        if (!plan.valid()) return BindResult.fail(plan.reason());
        if (!plan.fingerprint().equals(expectedQuote.fingerprint())) {
            return BindResult.fail(StationReason.CHANGED);
        }

        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, StationRecord.Op.CUT, StationRecord.TxStatus.RESERVED, ruleEpoch,
                false, plan.materialCost(), 0, plan.dustCost(), 0, null, plan.recipeIndex(),
                ItemStack.EMPTY, plan.failureEntries(), List.of(),
                StationRecord.HookState.NONE, ServerConfig.get(ServerConfig.CUTTING_FAILURE_COST).name(), bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();
        if (!StationTransaction.preflightRecord(next)) return BindResult.fail(StationReason.OVERSIZED);
        host.writeRecord(next);

        BoundCutContext ctx = new BoundCutContext(plan.recipeIndex(), plan.recipe(), plan.fingerprint(), plan.stockUpgrade());
        return BindResult.bound(next, plan.tier(), false, ctx, new int[4]);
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

        // Failure (Frayed or lower, or incomplete timeout): keep both gems, consume frozen failure subset.
        if (!workResult.complete() || !workResult.band().grantsFull()) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            // Put back into STAGED instead of RECOVERY for an interactive normal failure by the live owner.
            if (settled.phase() == StationRecord.Phase.RECOVERY && player != null) {
                settled = settled.toBuilder().phase(StationRecord.Phase.STAGED).build();
            }
            host.writeRecord(settled);
            int[] spent = computeFailureSpent(before, settled);
            host.level().playSound(null, host.pos(), SoundEvents.STONE_HIT, SoundSource.BLOCKS, 0.8F, 0.7F);
            return new SettleResult(true, StationReason.OK, settled, spent, workResult.band(), workResult.score(), tx.bypass());
        }

        // Stable or Perfect: revalidate the exact recipe entry & all four locked roles, then execute on detached copies!
        ItemStack mainCopy = roleStack(before, StationRecord.Role.GEM);
        ItemStack dustCopy = roleStack(before, StationRecord.Role.DUST);
        ItemStack twinCopy = roleStack(before, StationRecord.Role.TWIN);
        ItemStack matCopy = roleStack(before, StationRecord.Role.MATERIAL);
        int dustBefore = dustCopy.getCount();
        int matBefore = matCopy.getCount();
        ItemStack dustTemplate = dustCopy.copy();
        if (!dustTemplate.isEmpty()) dustTemplate.setCount(1);

        int idx = tx.choice();
        List<GemCuttingMenu.GemCuttingRecipe> recipes = GemCuttingMenu.RECIPES;
        if (idx < 0 || idx >= recipes.size()) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.RELOADED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }
        GemCuttingMenu.GemCuttingRecipe recipe = recipes.get(idx);
        if (transientContext instanceof BoundCutContext bc && bc.recipe() != recipe) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.RELOADED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }
        if (!recipe.matches(mainCopy, dustCopy, twinCopy, matCopy)) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.CHANGED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }

        // Exact §3.4 order: getResult FIRST, then decrementInputs on the same detached copies!
        ItemStack result = recipe.getResult(mainCopy, dustCopy, twinCopy, matCopy);
        if (result == null || result.isEmpty() || result.getCount() != 1) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.EMPTY_OUTPUT, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }
        recipe.decrementInputs(mainCopy, dustCopy, twinCopy, matCopy);

        int dustDebited = dustBefore - dustCopy.getCount();
        int matDebited = matBefore - matCopy.getCount();
        if (dustDebited < 0 || matDebited < 0) {
            return SettleResult.fail(StationReason.INVALID_DATA);
        }

        // Perfect dust refund (non-bypass only), capped to actual dust debited and matching original dust item!
        int refund = 0;
        if (workResult.band() == OutcomeBand.PERFECT && !tx.bypass() && dustDebited > 0 && !dustTemplate.isEmpty()) {
            refund = Math.min(dustDebited, (int) Math.floor(dustDebited * ServerConfig.get(ServerConfig.CUTTING_PERFECT_DUST_REFUND)));
            if (refund > 0) {
                if (dustCopy.isEmpty()) {
                    dustCopy = dustTemplate.copy();
                    dustCopy.setCount(refund);
                } else {
                    int max = Math.max(1, dustCopy.getMaxStackSize());
                    int addToRole = Math.min(refund, max - dustCopy.getCount());
                    dustCopy.grow(addToRole);
                    refund = addToRole; // surplus impossible since dustBefore <= maxStackSize and refund <= dustDebited
                }
            }
        }
        int netDustSpent = Math.max(0, dustDebited - refund);

        StationRecord.Builder b = before.toBuilder()
                .bumpRevision()
                .tx(null)
                .selection(null)
                .lastTx(tx.id(), "completed")
                .phase(StationRecord.Phase.OUTPUT);

        updateOrRemoveRole(b, StationRecord.Role.GEM, mainCopy);
        updateOrRemoveRole(b, StationRecord.Role.DUST, dustCopy);
        updateOrRemoveRole(b, StationRecord.Role.TWIN, twinCopy);
        updateOrRemoveRole(b, StationRecord.Role.MATERIAL, matCopy);
        // Place the single upgraded gem strictly in the output tray!
        b.putRole(StationRecord.Role.TRAY, 0, result.copy());

        StationRecord next = b.build();
        host.writeRecord(next);

        if (player != null) {
            var rarityHolder = AffixHelper.getRarity(result);
            if (rarityHolder != null && rarityHolder.isBound()) {
                AdvancementTriggers.GEM_CUT.trigger(player, result.copy(), rarityHolder.getId());
            }
        }
        host.level().playSound(null, host.pos(), SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.BLOCKS, 1.0F,
                1.5F + 0.35F * (1.0F - 2.0F * host.level().random.nextFloat()));

        return new SettleResult(true, StationReason.OK, next,
                new int[]{matDebited, 0, netDustSpent, 0}, workResult.band(), workResult.score(), tx.bypass());
    }

    private static void updateOrRemoveRole(StationRecord.Builder b, StationRecord.Role role, ItemStack stack) {
        if (stack.isEmpty()) b.removeRole(role, 0);
        else b.putRole(role, 0, stack);
    }

    private static ItemStack roleStack(StationRecord record, StationRecord.Role role) {
        return record.findRole(role, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
    }

    static int[] computeFailureSpent(StationRecord before, StationRecord after) {
        int matSpent = Math.max(0, roleStack(before, StationRecord.Role.MATERIAL).getCount()
                - roleStack(after, StationRecord.Role.MATERIAL).getCount());
        int dustSpent = Math.max(0, roleStack(before, StationRecord.Role.DUST).getCount()
                - roleStack(after, StationRecord.Role.DUST).getCount());
        return new int[]{matSpent, 0, dustSpent, 0};
    }

    /** Temporary legacy bridge stub until Phase 4C deletes GemCuttingMenuMixin. */
    public static boolean onButton(GemCuttingMenu menu, net.minecraft.world.entity.player.Player player, int id) {
        return false;
    }
}
