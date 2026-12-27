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
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.socket.gem.UnsocketedGem;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.GemCuttingMenu;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.GemCuttingRecipe;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.PurityUpgradeRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Hands-on four-input Gem Cutting Table adapter (§3.4), adapted to Apotheosis 8.x's data-driven
 * {@link GemCuttingRecipe} registry. Executes {@code recipe.assemble} then {@code recipe.decrementInputs}
 * on one isolated set of copies ONLY on completed Stable/Perfect settlement, fires {@link Apoth.Triggers#GEM_CUTTING}
 * once, refunds a share of actual debited dust on Perfect, and preserves both gems on failure.
 */
public final class GemCuttingStation implements StationAdapter {
    public static final GemCuttingStation INSTANCE = new GemCuttingStation();

    private record BoundCutContext(int recipeIndex, ResourceLocation recipeId, GemCuttingRecipe recipe,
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
        ItemStack main = roleStack(record, StationRecord.Role.GEM);
        ItemStack twin = roleStack(record, StationRecord.Role.TWIN);
        ItemStack dust = roleStack(record, StationRecord.Role.DUST);
        ItemStack mat = roleStack(record, StationRecord.Role.MATERIAL);
        GemCuttingRecipe.CuttingRecipeInput probeInput = CuttingPlan.detachedInput(main, twin, dust, mat);
        List<RecipeHolder<GemCuttingRecipe>> recipes = GemCuttingMenu.getRecipes(host.level());

        return switch (role) {
            case GEM -> {
                if (!existing.isEmpty()) yield DepositPlan.rejected(StationReason.ROLE_FULL);
                boolean anyValid = false;
                for (RecipeHolder<GemCuttingRecipe> rh : recipes) {
                    if (rh.value().isValidBaseItem(probeInput, held)) {
                        anyValid = true;
                        break;
                    }
                }
                if (!anyValid) {
                    UnsocketedGem gi = UnsocketedGem.of(held);
                    if (!gi.isValid()) yield DepositPlan.rejected(StationReason.BAD_GEM);
                    if (gi.isPerfect()) yield DepositPlan.rejected(StationReason.MAX_GEM);
                    yield DepositPlan.rejected(StationReason.NO_RECIPE);
                }
                yield DepositPlan.toRole(StationRecord.Role.GEM, 0, 1);
            }
            case TWIN -> {
                if (!existing.isEmpty()) yield DepositPlan.rejected(StationReason.ROLE_FULL);
                boolean anyValid = false;
                for (RecipeHolder<GemCuttingRecipe> rh : recipes) {
                    if (rh.value().isValidTopItem(probeInput, held)) {
                        anyValid = true;
                        break;
                    }
                }
                if (!anyValid) {
                    yield DepositPlan.rejected(StationReason.BAD_TWIN);
                }
                yield DepositPlan.toRole(StationRecord.Role.TWIN, 0, 1);
            }
            case DUST -> {
                boolean anyValid = false;
                for (RecipeHolder<GemCuttingRecipe> rh : recipes) {
                    if (rh.value().isValidLeftItem(probeInput, held)) {
                        anyValid = true;
                        break;
                    }
                }
                if (!anyValid) yield DepositPlan.rejected(StationReason.WRONG_ITEM);
                yield planStackable(StationRecord.Role.DUST, existing, held, depositAll);
            }
            case MATERIAL -> {
                boolean anyValid = false;
                if (!main.isEmpty()) {
                    UnsocketedGem mainGi = UnsocketedGem.of(main);
                    if (mainGi.isValid() && !mainGi.isPerfect()) {
                        if (CuttingPlan.stockMaterialCost(host.level(), held, mainGi.purity()) > 0) {
                            anyValid = true;
                        }
                    }
                }
                if (!anyValid) {
                    for (RecipeHolder<GemCuttingRecipe> rh : recipes) {
                        GemCuttingRecipe r = rh.value();
                        if (!main.isEmpty() && r instanceof PurityUpgradeRecipe pur) {
                            UnsocketedGem mainGi = UnsocketedGem.of(main);
                            if (mainGi.isValid() && pur.purity() != mainGi.purity()) continue;
                        }
                        if (r.isValidRightItem(probeInput, held)) {
                            anyValid = true;
                            break;
                        }
                    }
                }
                if (!anyValid) yield DepositPlan.rejected(StationReason.INVALID_MATERIAL);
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

        CuttingPlan.Result plan = CuttingPlan.build(host.level(), main, dust, twin, mat);
        if (!plan.valid()) {
            return Quote.unavailable(StationKind.GEM_CUTTING, StationRecord.Op.CUT, plan.reason(), ruleEpoch);
        }

        ResourceLocation key = BuiltInRegistries.ITEM.getKey(main.getItem());
        Quote.Entry entry = new Quote.Entry(
                0, key, plan.nextPurityId(),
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

        CuttingPlan.Result plan = CuttingPlan.build(host.level(), main, dust, twin, mat);
        if (!plan.valid() || plan.recipe() == null || plan.recipeId() == null) {
            return BindResult.fail(plan.reason());
        }
        if (!plan.fingerprint().equals(expectedQuote.fingerprint())) {
            return BindResult.fail(StationReason.CHANGED);
        }

        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, StationRecord.Op.CUT, StationRecord.TxStatus.RESERVED, ruleEpoch,
                false, plan.materialCost(), 0, plan.dustCost(), 0, plan.recipeId(), plan.recipeIndex(),
                ItemStack.EMPTY, plan.failureEntries(), List.of(),
                StationRecord.HookState.NONE, ServerConfig.get(ServerConfig.CUTTING_FAILURE_COST).name(), bypass, 1);

        StationRecord next = before.toBuilder()
                .bumpRevision()
                .phase(StationRecord.Phase.WORKING)
                .tx(tx)
                .build();
        if (!StationTransaction.preflightRecord(next)) return BindResult.fail(StationReason.OVERSIZED);
        host.writeRecord(next);

        BoundCutContext ctx = new BoundCutContext(plan.recipeIndex(), plan.recipeId(), plan.recipe(), plan.fingerprint(), plan.stockUpgrade());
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

        RecipeHolder<GemCuttingRecipe> matchedHolder = null;
        List<RecipeHolder<GemCuttingRecipe>> recipes = GemCuttingMenu.getRecipes(host.level());
        if (tx.recipe() != null) {
            for (RecipeHolder<GemCuttingRecipe> rh : recipes) {
                if (rh.id().equals(tx.recipe())) {
                    matchedHolder = rh;
                    break;
                }
            }
        } else if (tx.choice() >= 0 && tx.choice() < recipes.size()) {
            matchedHolder = recipes.get(tx.choice());
        }

        if (matchedHolder == null) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.RELOADED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }
        GemCuttingRecipe recipe = matchedHolder.value();
        if (transientContext instanceof BoundCutContext bc && !bc.recipeId().equals(matchedHolder.id())) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.RELOADED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }

        // Detached 4-slot ItemStackHandler in Apotheosis's exact slot order: 0=base, 1=top(twin), 2=left(dust), 3=right(material).
        ItemStackHandler inv = new ItemStackHandler(4);
        inv.setStackInSlot(0, mainCopy);
        inv.setStackInSlot(1, twinCopy);
        inv.setStackInSlot(2, dustCopy);
        inv.setStackInSlot(3, matCopy);
        GemCuttingRecipe.CuttingRecipeInput input = new GemCuttingRecipe.CuttingRecipeInput(inv);

        if (!recipe.matches(input, host.level())) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.CHANGED, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }

        // Exact §3.4 order: assemble FIRST, then decrementInputs on the same detached input wrapper!
        ItemStack result = recipe.assemble(input, host.level().registryAccess());
        if (result == null || result.isEmpty() || result.getCount() != 1) {
            StationRecord settled = StationRecovery.settleFrozenInterrupt(host, before);
            host.writeRecord(settled);
            return new SettleResult(true, StationReason.EMPTY_OUTPUT, settled, computeFailureSpent(before, settled), OutcomeBand.FAILED, 0.0, tx.bypass());
        }
        recipe.decrementInputs(input, host.level());

        // Read back remaining stacks from detached inventory. Base slot 0 is consumed (replaced by result in TRAY:0).
        ItemStack twinAfter = inv.getStackInSlot(1);
        ItemStack dustAfter = inv.getStackInSlot(2);
        ItemStack matAfter = inv.getStackInSlot(3);

        int dustDebited = dustBefore - dustAfter.getCount();
        int matDebited = matBefore - matAfter.getCount();
        if (dustDebited < 0 || matDebited < 0) {
            return SettleResult.fail(StationReason.INVALID_DATA);
        }

        // Perfect dust refund (non-bypass only), capped to actual dust debited and matching original dust item!
        int refund = 0;
        if (workResult.band() == OutcomeBand.PERFECT && !tx.bypass() && dustDebited > 0 && !dustTemplate.isEmpty()) {
            refund = Math.min(dustDebited, (int) Math.floor(dustDebited * ServerConfig.get(ServerConfig.CUTTING_PERFECT_DUST_REFUND)));
            if (refund > 0) {
                if (dustAfter.isEmpty()) {
                    dustAfter = dustTemplate.copy();
                    dustAfter.setCount(refund);
                } else {
                    int max = Math.max(1, dustAfter.getMaxStackSize());
                    int addToRole = Math.min(refund, max - dustAfter.getCount());
                    dustAfter.grow(addToRole);
                    refund = addToRole;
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

        b.removeRole(StationRecord.Role.GEM, 0);
        updateOrRemoveRole(b, StationRecord.Role.DUST, dustAfter);
        updateOrRemoveRole(b, StationRecord.Role.TWIN, twinAfter);
        updateOrRemoveRole(b, StationRecord.Role.MATERIAL, matAfter);
        // Place the single upgraded gem strictly in the output tray!
        b.putRole(StationRecord.Role.TRAY, 0, result.copy());

        StationRecord next = b.build();
        host.writeRecord(next);

        if (player != null) {
            Apoth.Triggers.GEM_CUTTING.trigger(player, result.copy());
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

    /** Compatibility stub retained for callers expecting onButton. */
    public static boolean onButton(GemCuttingMenu menu, net.minecraft.world.entity.player.Player player, int id) {
        return false;
    }
}
