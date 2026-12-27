package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import dev.shadowsoffire.apotheosis.socket.gem.UnsocketedGem;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.GemCuttingMenu;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.GemCuttingRecipe;
import dev.shadowsoffire.apotheosis.socket.gem.cutting.PurityUpgradeRecipe;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure server-side planner for the four-input Gem Cutting Table (§3.4), adapted to Apotheosis 8.x's
 * data-driven {@link GemCuttingRecipe} registry and {@link Purity} progression.
 */
public final class CuttingPlan {

    public record Result(
            boolean valid,
            StationReason reason,
            int recipeIndex,
            @Nullable ResourceLocation recipeId,
            @Nullable GemCuttingRecipe recipe,
            boolean stockUpgrade,
            int dustCost,
            int materialCost,
            int tier,
            @Nullable ResourceLocation nextPurityId,
            List<StationRecord.FailureEntry> failureEntries,
            String fingerprint
    ) {
        public static Result invalid(StationReason reason) {
            return new Result(false, reason, -1, null, null, false, 0, 0, 0, null, List.of(), "");
        }
    }

    /** Constructs a detached 4-slot {@link GemCuttingRecipe.CuttingRecipeInput} in Apotheosis's exact slot order: 0=base, 1=top(twin), 2=left(dust), 3=right(material). */
    public static GemCuttingRecipe.CuttingRecipeInput detachedInput(ItemStack base, ItemStack twin, ItemStack dust, ItemStack material) {
        ItemStackHandler inv = new ItemStackHandler(4);
        inv.setStackInSlot(0, base.copy());
        inv.setStackInSlot(1, twin.copy());
        inv.setStackInSlot(2, dust.copy());
        inv.setStackInSlot(3, material.copy());
        return new GemCuttingRecipe.CuttingRecipeInput(inv);
    }

    public static ResourceLocation purityId(Purity purity) {
        return ResourceLocation.fromNamespaceAndPath("apotheosis", "purity/" + purity.getSerializedName());
    }

    public static Result build(ServerLevel level, ItemStack main, ItemStack dust, ItemStack twin, ItemStack material) {
        if (main.isEmpty()) return Result.invalid(StationReason.NO_TARGET);

        GemCuttingRecipe.CuttingRecipeInput input = detachedInput(main, twin, dust, material);
        List<RecipeHolder<GemCuttingRecipe>> recipes = GemCuttingMenu.getRecipes(level);
        int matchedIndex = -1;
        RecipeHolder<GemCuttingRecipe> matchedHolder = null;
        for (int i = 0; i < recipes.size(); i++) {
            RecipeHolder<GemCuttingRecipe> rh = recipes.get(i);
            if (rh.value().matches(input, level)) {
                matchedIndex = i;
                matchedHolder = rh;
                break;
            }
        }

        if (matchedHolder == null) {
            return Result.invalid(diagnoseMismatch(level, main, dust, twin, material));
        }

        GemCuttingRecipe matchedRecipe = matchedHolder.value();
        boolean stock = matchedRecipe instanceof PurityUpgradeRecipe;
        int dustCost = 0;
        int matCost = 0;
        int tier = StationRules.tier(main);
        ResourceLocation nextPurityId = null;

        if (matchedRecipe instanceof PurityUpgradeRecipe pur) {
            UnsocketedGem inst = UnsocketedGem.of(main);
            if (!inst.isValid()) {
                return Result.invalid(StationReason.BAD_GEM);
            }
            if (inst.isPerfect()) {
                return Result.invalid(StationReason.MAX_GEM);
            }
            Purity purity = pur.purity();
            Purity next = purity.next();
            if (next == purity) {
                return Result.invalid(StationReason.MAX_GEM);
            }
            nextPurityId = purityId(next);
            tier = Math.max(0, Math.min(5, purity.ordinal()));
            SizedIngredient leftMatch = GemCuttingRecipe.getMatch(dust, pur.left());
            SizedIngredient rightMatch = GemCuttingRecipe.getMatch(material, pur.right());
            if (leftMatch == null) return Result.invalid(StationReason.MISSING_DUST);
            if (rightMatch == null) return Result.invalid(StationReason.INVALID_MATERIAL);
            dustCost = leftMatch.count();
            matCost = rightMatch.count();
            if (dust.getCount() < dustCost) return Result.invalid(StationReason.MISSING_DUST);
            if (material.getCount() < matCost) return Result.invalid(StationReason.MISSING_MATERIAL);
        }

        List<StationRecord.FailureEntry> failures = buildFailureEntries(stock, dustCost, matCost);
        var reg = level.registryAccess();
        String fp = matchedIndex + "|" + matchedHolder.id() + "|"
                + StationInventory.stackFingerprint(main, reg) + "|"
                + StationInventory.stackFingerprint(dust, reg) + "|"
                + StationInventory.stackFingerprint(twin, reg) + "|"
                + StationInventory.stackFingerprint(material, reg);

        return new Result(true, StationReason.OK, matchedIndex, matchedHolder.id(), matchedRecipe, stock,
                dustCost, matCost, tier, nextPurityId, failures, fp);
    }

    /** Finds the matching {@link PurityUpgradeRecipe} for a gem's purity, or null if absent/disabled by datapack. */
    @Nullable
    public static PurityUpgradeRecipe findPurityRecipe(ServerLevel level, Purity purity) {
        for (RecipeHolder<GemCuttingRecipe> rh : GemCuttingMenu.getRecipes(level)) {
            if (rh.value() instanceof PurityUpgradeRecipe pur && pur.purity() == purity) {
                return pur;
            }
        }
        return null;
    }

    /** Returns the required stack count of {@code material} for {@code purity}, or -1 if unsupported. */
    public static int stockMaterialCost(ServerLevel level, ItemStack material, Purity purity) {
        if (material.isEmpty()) return -1;
        PurityUpgradeRecipe pur = findPurityRecipe(level, purity);
        if (pur == null) return -1;
        for (SizedIngredient si : pur.right()) {
            if (si.ingredient().test(material)) {
                return si.count();
            }
        }
        return -1;
    }

    private static List<StationRecord.FailureEntry> buildFailureEntries(boolean stock, int dustCost, int matCost) {
        List<StationRecord.FailureEntry> list = new ArrayList<>();
        // Both gems ALWAYS survive failure.
        list.add(new StationRecord.FailureEntry(StationRecord.Role.GEM, 0, StationRecord.FailureAction.KEEP, 0, ItemStack.EMPTY));
        list.add(new StationRecord.FailureEntry(StationRecord.Role.TWIN, 0, StationRecord.FailureAction.KEEP, 0, ItemStack.EMPTY));
        if (!stock) return List.copyOf(list);

        ServerConfig.CuttingFailureCost policy = ServerConfig.get(ServerConfig.CUTTING_FAILURE_COST);
        if ((policy == ServerConfig.CuttingFailureCost.BOTH || policy == ServerConfig.CuttingFailureCost.DUST) && dustCost > 0) {
            list.add(new StationRecord.FailureEntry(StationRecord.Role.DUST, 0, StationRecord.FailureAction.CONSUME, dustCost, ItemStack.EMPTY));
        }
        if ((policy == ServerConfig.CuttingFailureCost.BOTH || policy == ServerConfig.CuttingFailureCost.MATERIALS) && matCost > 0) {
            list.add(new StationRecord.FailureEntry(StationRecord.Role.MATERIAL, 0, StationRecord.FailureAction.CONSUME, matCost, ItemStack.EMPTY));
        }
        return List.copyOf(list);
    }

    private static StationReason diagnoseMismatch(ServerLevel level, ItemStack main, ItemStack dust, ItemStack twin, ItemStack material) {
        UnsocketedGem mainInst = UnsocketedGem.of(main);
        if (!mainInst.isValid()) return StationReason.BAD_GEM;
        if (mainInst.isPerfect()) return StationReason.MAX_GEM;

        Purity purity = mainInst.purity();
        PurityUpgradeRecipe pur = findPurityRecipe(level, purity);
        if (pur == null) return StationReason.NO_RECIPE;

        if (twin.isEmpty()) return StationReason.BAD_TWIN;
        UnsocketedGem twinInst = UnsocketedGem.of(twin);
        if (!twinInst.isValid() || !twinInst.gem().equals(mainInst.gem()) || twinInst.purity() != mainInst.purity()) {
            return StationReason.BAD_TWIN;
        }

        if (dust.isEmpty()) return StationReason.MISSING_DUST;
        SizedIngredient leftMatch = null;
        for (SizedIngredient si : pur.left()) {
            if (si.ingredient().test(dust)) {
                leftMatch = si;
                break;
            }
        }
        if (leftMatch == null) {
            return dust.is(Apoth.Items.GEM_DUST.value()) ? StationReason.MISSING_DUST : StationReason.WRONG_ITEM;
        }
        if (dust.getCount() < leftMatch.count()) return StationReason.MISSING_DUST;

        if (material.isEmpty()) return StationReason.MISSING_MATERIAL;
        int neededMat = stockMaterialCost(level, material, purity);
        if (neededMat < 0) return StationReason.INVALID_MATERIAL;
        if (material.getCount() < neededMat) return StationReason.MISSING_MATERIAL;
        return StationReason.NO_RECIPE;
    }

    private CuttingPlan() {}
}
