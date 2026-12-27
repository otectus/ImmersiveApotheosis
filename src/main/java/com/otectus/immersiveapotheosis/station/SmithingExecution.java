package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.AddSocketsRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.ReactiveSmithingRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SmithingRecipe;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Isolated single-execution engine for covered Apotheosis smithing recipes (§3.6).
 * Handles bounded failure wear precomputation, final revalidation, Runic Skills actor scoping,
 * single {@code assemble}, single {@code ReactiveSmithingRecipe#onCraft} before shrinking,
 * {@code onCraftedBy} / {@code awardUsedRecipes}, and level event 1044.
 */
public final class SmithingExecution {

    public record Outcome(boolean ok, StationReason reason, ItemStack output) {
        static Outcome ok(ItemStack out) { return new Outcome(true, StationReason.OK, out); }
        static Outcome fail(StationReason reason) { return new Outcome(false, reason, ItemStack.EMPTY); }
    }

    /**
     * Precomputes bounded optional wear on a detached copy of {@code base} for failed {@code SocketingRecipe} ONLY.
     * Preserves Unbreaking and creative immunity, uses an isolated {@link RandomSource}, and clamps to
     * {@code max(0, maxDamage - 1 - damage)} so an item can NEVER break on failure (§3.6).
     */
    public static int precomputeSocketFailureWear(ItemStack base, ServerPlayer player, UUID txId) {
        if (base.isEmpty() || !base.isDamageableItem() || player.getAbilities().instabuild) return 0;
        int configured = Math.max(0, ServerConfig.get(ServerConfig.SOCKETING_FAILURE_DURABILITY));
        if (configured <= 0) return 0;
        int maxSafe = Math.max(0, base.getMaxDamage() - 1 - base.getDamageValue());
        if (maxSafe <= 0) return 0;

        ItemStack copy = base.copy();
        int beforeDamage = copy.getDamageValue();
        copy.hurt(configured, RandomSource.create(txId.getLeastSignificantBits() ^ 0x50C7E71234L), null);
        int delta = Math.max(0, copy.getDamageValue() - beforeDamage);
        return Math.min(delta, maxSafe);
    }

    /** Applies precomputed bounded failure wear safely without ever breaking {@code base}. */
    public static ItemStack applyBoundedFailureWear(ItemStack base, int wear, @Nullable ServerPlayer player) {
        if (wear <= 0 || base.isEmpty() || !base.isDamageableItem()) return base;
        if (player != null && player.getAbilities().instabuild) return base;
        int maxSafe = Math.max(0, base.getMaxDamage() - 1 - base.getDamageValue());
        int applied = Math.min(wear, maxSafe);
        if (applied <= 0) return base;
        ItemStack worn = base.copy();
        worn.setDamageValue(worn.getDamageValue() + applied);
        return worn;
    }

    /**
     * Revalidates originals, executes {@code assemble} ONCE, runs {@code ReactiveSmithingRecipe#onCraft} ONCE
     * before input shrinkage, awards recipe usage, and emits level event 1044 once (§3.6 steps 2–3).
     */
    public static Outcome executeSingle(StationTransaction.Context txCtx,
                                        StationAdapter adapter,
                                        @Nullable ServerPlayer player,
                                        UUID txId,
                                        StationRecord.Op expectedOp,
                                        @Nullable ResourceLocation expectedRecipeId,
                                        ItemStack originalBase,
                                        ItemStack originalAddition) {
        StationHost host = txCtx.host();
        if (originalBase.isEmpty() || originalAddition.isEmpty()) {
            return Outcome.fail(StationReason.CHANGED);
        }

        // Revalidate exact winning recipe via sorted getRecipesFor (never getRecipeFor).
        Optional<SmithingRoute.Winner> winnerOpt = SmithingRoute.findWinningRecipe(
                host.level(), originalBase, originalAddition, player);
        if (winnerOpt.isEmpty()) return Outcome.fail(StationReason.CHANGED);

        SmithingRoute.Winner winner = winnerOpt.get();
        if (!winner.covered() || !winner.enabled() || winner.op() != expectedOp) {
            return Outcome.fail(StationReason.CHANGED);
        }
        SmithingRecipe recipe = winner.recipe();
        if (expectedRecipeId != null && !expectedRecipeId.equals(recipe.getId())) {
            return Outcome.fail(StationReason.CHANGED);
        }

        // Final destructive-mutation safety checks (§3.6 step 2).
        if ((expectedOp == StationRecord.Op.SOCKET || expectedOp == StationRecord.Op.WITHDRAW)
                && SmithingRoute.hasHiddenOrMalformedGems(originalBase)) {
            return Outcome.fail(StationReason.HIDDEN_GEMS);
        }
        int socketsBefore = SocketHelper.getSockets(originalBase);
        if (expectedOp == StationRecord.Op.ADD) {
            AddSocketsRecipe add = (AddSocketsRecipe) recipe;
            int cap = Math.min(add.getMaxSockets(), SmithingRoute.effectiveJewelryCap(originalBase));
            if (socketsBefore >= cap) return Outcome.fail(StationReason.NO_GAIN);
        } else if (expectedOp == StationRecord.Op.UNNAME) {
            var rarity = AffixHelper.getRarity(originalBase);
            if (!SmithingRoute.hasNonBlankAffixName(originalBase) || rarity == null || !rarity.isBound()) {
                return Outcome.fail(StationReason.NO_NAME);
            }
        } else if (expectedOp == StationRecord.Op.WITHDRAW) {
            if (originalBase.getCount() != 1) return Outcome.fail(StationReason.INVALID_BASE);
            long validGems = SocketHelper.getGems(originalBase).stream()
                    .filter(g -> g.isValid() && !g.gemStack().isEmpty()).count();
            if (validGems <= 0) return Outcome.fail(StationReason.NO_GEMS);
        }

        SimpleContainer inputs = SmithingRoute.detachedInputs(originalBase, originalAddition);
        ItemStack out;

        // Terminal gate MUST be acquired before reward-bearing callbacks (e.g. WithdrawalRecipe#onCraft).
        txCtx.enterIrreversibleHook(txId);
        try (AutoCloseable ignoredActor = RunicSkillsBridge.scope(player);
             AdapterScope ignoredScope = AdapterScope.open(adapter,
                     player != null ? player.getUUID() : new UUID(0L, 0L),
                     host.level().dimension(), host.pos(), expectedOp)) {
            out = recipe.assemble(inputs, host.level().registryAccess());
            if (out.isEmpty() || !out.isItemEnabled(host.level().enabledFeatures())) {
                txCtx.exitIrreversibleHook();
                return Outcome.fail(StationReason.EMPTY_OUTPUT);
            }
            if (expectedOp == StationRecord.Op.ADD && SocketHelper.getSockets(out) <= socketsBefore) {
                txCtx.exitIrreversibleHook();
                return Outcome.fail(StationReason.NO_GAIN);
            }
            if (expectedOp == StationRecord.Op.UNNAME && ItemStack.matches(out, originalBase)) {
                txCtx.exitIrreversibleHook();
                return Outcome.fail(StationReason.NO_NAME);
            }

            // Invoke ReactiveSmithingRecipe.onCraft ONCE BEFORE shrinking while original gem data is still intact!
            if (recipe instanceof ReactiveSmithingRecipe reactive && player != null) {
                reactive.onCraft(inputs, player, out);
            }

            ResultContainer resultTracker = new ResultContainer();
            resultTracker.setRecipeUsed(recipe);
            if (player != null) {
                out.onCraftedBy(host.level(), player, out.getCount());
                resultTracker.awardUsedRecipes(player, List.of(ItemStack.EMPTY, originalBase.copy(), originalAddition.copy()));
            }
        } catch (Exception e) {
            ImmersiveApotheosis.LOGGER.error("Smithing execution failed for {} at {}: {}",
                    recipe.getId(), host.pos(), e.toString());
            throw new IllegalStateException("smithing_execution_failed", e);
        }
        txCtx.exitIrreversibleHook();

        host.level().levelEvent(1044, host.pos(), 0);
        return Outcome.ok(out);
    }

    private SmithingExecution() {}
}
