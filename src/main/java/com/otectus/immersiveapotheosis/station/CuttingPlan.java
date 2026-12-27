package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingMenu;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure server-side planner for the four-input Gem Cutting Table (§3.4).
 * Always preserves Apotheosis API order: main, dust, twin, material.
 */
public final class CuttingPlan {

    public record Result(
            boolean valid,
            StationReason reason,
            int recipeIndex,
            @Nullable GemCuttingMenu.GemCuttingRecipe recipe,
            boolean stockUpgrade,
            int dustCost,
            int materialCost,
            int tier,
            @Nullable ResourceLocation nextRarityId,
            List<StationRecord.FailureEntry> failureEntries,
            String fingerprint
    ) {
        public static Result invalid(StationReason reason) {
            return new Result(false, reason, -1, null, false, 0, 0, 0, null, List.of(), "");
        }
    }

    public static Result build(ItemStack main, ItemStack dust, ItemStack twin, ItemStack material) {
        if (main.isEmpty()) return Result.invalid(StationReason.NO_TARGET);

        // Iterate the live GemCuttingMenu.RECIPES list in exact order (§3.4).
        List<GemCuttingMenu.GemCuttingRecipe> recipes = GemCuttingMenu.RECIPES;
        int matchedIndex = -1;
        GemCuttingMenu.GemCuttingRecipe matchedRecipe = null;
        for (int i = 0; i < recipes.size(); i++) {
            GemCuttingMenu.GemCuttingRecipe r = recipes.get(i);
            if (r.matches(main, dust, twin, material)) {
                matchedIndex = i;
                matchedRecipe = r;
                break;
            }
        }

        // If no recipe matched, compute exact actionable diagnostic reason for the player.
        if (matchedRecipe == null) {
            return Result.invalid(diagnoseMismatch(main, dust, twin, material));
        }

        boolean stock = matchedRecipe instanceof GemCuttingMenu.RarityUpgrade;
        int dustCost = 0;
        int matCost = 0;
        int tier = StationRules.tier(main);
        ResourceLocation nextRarity = null;

        if (stock) {
            GemInstance inst = GemInstance.unsocketed(main);
            if (!inst.isValidUnsocketed() || !inst.rarity().isBound()) {
                return Result.invalid(StationReason.BAD_GEM);
            }
            LootRarity gemRarity = inst.rarity().get();
            LootRarity nextRarityObj = gemRarity.next();
            if (nextRarityObj == null || nextRarityObj == gemRarity) {
                return Result.invalid(StationReason.MAX_GEM);
            }
            nextRarity = RarityRegistry.INSTANCE.getKey(nextRarityObj);
            dustCost = GemCuttingMenu.getDustCost(gemRarity);
            matCost = stockMaterialCost(material, gemRarity);
            if (matCost <= 0) return Result.invalid(StationReason.INVALID_MATERIAL);
            if (dust.getCount() < dustCost) return Result.invalid(StationReason.MISSING_DUST);
            if (material.getCount() < matCost) return Result.invalid(StationReason.MISSING_MATERIAL);
        }

        List<StationRecord.FailureEntry> failures = buildFailureEntries(stock, dustCost, matCost);
        String fp = matchedIndex + "|" + matchedRecipe.getClass().getName() + "|"
                + StationInventory.stackFingerprint(main) + "|"
                + StationInventory.stackFingerprint(dust) + "|"
                + StationInventory.stackFingerprint(twin) + "|"
                + StationInventory.stackFingerprint(material);

        return new Result(true, StationReason.OK, matchedIndex, matchedRecipe, stock,
                dustCost, matCost, tier, nextRarity, failures, fp);
    }

    /**
     * Exact boundary-safe material cost matching Apotheosis's RarityUpgrade (§3.4):
     * same rarity = 3, next = 1, prev = 9. Compares actual holders in this exact order.
     */
    public static int stockMaterialCost(ItemStack material, LootRarity gemRarity) {
        if (material.isEmpty()) return -1;
        DynamicHolder<LootRarity> matHolder = RarityRegistry.getMaterialRarity(material.getItem());
        if (matHolder == null || !matHolder.isBound()) return -1;
        LootRarity matRarity = matHolder.get();
        if (matRarity == gemRarity) return GemCuttingMenu.STD_MAT_COST;
        LootRarity next = gemRarity.next();
        if (next != null && next != gemRarity && matRarity == next) {
            return GemCuttingMenu.NEXT_MAT_COST;
        }
        LootRarity prev = gemRarity.prev();
        if (prev != null && prev != gemRarity && matRarity == prev) {
            return GemCuttingMenu.PREV_MAT_COST;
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

    private static StationReason diagnoseMismatch(ItemStack main, ItemStack dust, ItemStack twin, ItemStack material) {
        GemInstance mainInst = GemInstance.unsocketed(main);
        if (!mainInst.isValidUnsocketed() || !mainInst.rarity().isBound()) return StationReason.BAD_GEM;
        LootRarity gemRarity = mainInst.rarity().get();
        if (!GemCuttingMenu.isValidMainGem(main)) return StationReason.MAX_GEM;
        if (twin.isEmpty()) return StationReason.BAD_TWIN;
        GemInstance twinInst = GemInstance.unsocketed(twin);
        if (!twinInst.isValidUnsocketed() || !twinInst.gem().equals(mainInst.gem()) || !twinInst.rarity().equals(mainInst.rarity())) {
            return StationReason.BAD_TWIN;
        }
        int neededDust = GemCuttingMenu.getDustCost(gemRarity);
        if (dust.isEmpty() || !dust.is(Adventure.Items.GEM_DUST.get()) || dust.getCount() < neededDust) {
            return StationReason.MISSING_DUST;
        }
        int neededMat = stockMaterialCost(material, gemRarity);
        if (material.isEmpty()) return StationReason.MISSING_MATERIAL;
        if (neededMat < 0) return StationReason.INVALID_MATERIAL;
        if (material.getCount() < neededMat) return StationReason.MISSING_MATERIAL;
        return StationReason.NO_RECIPE;
    }

    private CuttingPlan() {}
}
