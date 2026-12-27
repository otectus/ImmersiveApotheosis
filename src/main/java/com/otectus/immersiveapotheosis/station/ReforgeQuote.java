package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingMenu;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingRecipe;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.util.ApothMiscUtil;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import dev.shadowsoffire.placebo.util.EnchantmentUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Pure server-side reforge offer inspection shared by Simple and Full Reforging Tables (§3.1 & §3.2).
 * Uses a short-lived server-only {@link ReforgingMenu} bound to the real tile's native supply slots,
 * computes exact spendable XP separately from Placebo's fractional-term bug, and never consumes or opens a UI.
 */
public final class ReforgeQuote {

    public record Inspection(
            Quote quote,
            int persistedSeed,
            @Nullable ResourceLocation recipeId,
            ItemStack[] offeredStacks,
            int[] matCosts,
            int[] sigilCosts,
            int[] levelCosts,
            int[] pointCosts
    ) {}

    public static Inspection inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.hasOutputTray()) {
            return empty(host, StationReason.TRAY_FULL, ruleEpoch);
        }
        if (!(host.blockEntity() instanceof ReforgingTableTile tile)) {
            return empty(host, StationReason.INCOMPATIBLE, ruleEpoch);
        }

        ItemStack target = record.findRole(StationRecord.Role.TARGET, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (target.isEmpty()) return empty(host, StationReason.NO_TARGET, ruleEpoch);
        if (LootCategory.forItem(target).isNone()) return empty(host, StationReason.INVALID_BASE, ruleEpoch);

        ItemStack matStack = host.getNativeCopy(0);
        ItemStack sigilStack = host.getNativeCopy(1);
        if (matStack.isEmpty()) return empty(host, StationReason.MISSING_MATERIAL, ruleEpoch);

        DynamicHolder<LootRarity> matRarityHolder = RarityRegistry.getMaterialRarity(matStack.getItem());
        if (matRarityHolder == null || !matRarityHolder.isBound()) {
            return empty(host, StationReason.INVALID_MATERIAL, ruleEpoch);
        }
        LootRarity matRarity = matRarityHolder.get();

        ReforgingRecipe recipe;
        try {
            recipe = tile.getRecipeFor(matRarity);
        } catch (RuntimeException e) {
            ImmersiveApotheosis.LOGGER.warn("Reforging table at {} failed recipe lookup in loaded datapack: {}", host.pos(), e.toString());
            return empty(host, StationReason.DISABLED, ruleEpoch);
        }
        if (recipe == null) {
            boolean existsOnAnyTable = false;
            for (RecipeHolder<ReforgingRecipe> rh : host.level().getRecipeManager().getAllRecipesFor(Apoth.RecipeTypes.REFORGING)) {
                if (rh.value().rarity().equals(matRarityHolder)) {
                    existsOnAnyTable = true;
                    break;
                }
            }
            return empty(host, existsOnAnyTable ? StationReason.CAP : StationReason.NO_RECIPE, ruleEpoch);
        }

        ResourceLocation recipeId = findRecipeId(host, recipe, RarityRegistry.INSTANCE.getKey(matRarity));
        if (recipe.matCost() < 0 || recipe.sigilCost() < 0 || recipe.levelCost() < 0) {
            return empty(host, StationReason.INVALID_DATA, ruleEpoch);
        }
        if (recipe.matCost() > 85 || recipe.sigilCost() > 85 || recipe.levelCost() > 85) {
            ImmersiveApotheosis.LOGGER.warn("Reforging recipe {} has costs exceeding native byte sync range", recipeId);
        }
        if (!sigilStack.isEmpty() && !sigilStack.is(Apoth.Items.SIGIL_OF_REBIRTH.value())) {
            return empty(host, StationReason.WRONG_ITEM, ruleEpoch);
        }

        // Construct short-lived server-only ReforgingMenu (slots 1 & 2 already reference real tile.inv[0..1]).
        ItemStack[] offered = new ItemStack[]{ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
        int[] matCosts = new int[3];
        int[] sigilCosts = new int[3];
        int[] levelCosts = new int[3];
        int[] pointCosts = new int[3];
        boolean[] available = new boolean[3];
        StationReason[] reasons = new StationReason[3];

        int persistedSeed;
        try (AdapterScope ignored = AdapterScope.open(ReforgeQuote.class, player.getUUID(),
                host.level().dimension(), host.pos(), StationRecord.Op.REFORGE)) {
            ReforgingMenu menu = new ReforgingMenu(0, player.getInventory(), host.pos());
            Slot inputSlot = menu.getSlot(0);
            if (!inputSlot.mayPlace(target.copy())) {
                return empty(host, StationReason.INVALID_BASE, ruleEpoch);
            }
            inputSlot.set(target.copy());
            if (!menu.getSlot(3).hasItem()) {
                menu.slotsChanged(new SimpleContainer(0));
            }
            persistedSeed = player.getPersistentData().getInt(ReforgingMenu.REFORGE_SEED);
            if (persistedSeed == 0) {
                return empty(host, StationReason.STALE, ruleEpoch);
            }

            long spendablePoints = actualSpendablePoints(player);
            boolean creative = player.getAbilities().instabuild;

            for (int i = 0; i < 3; i++) {
                Slot resultSlot = menu.getSlot(3 + i);
                ItemStack offer = resultSlot.getItem().copy();
                offered[i] = offer;

                long mLong = (long) recipe.matCost() * (i + 1L);
                long sLong = (long) recipe.sigilCost() * (i + 1L);
                long lLong = (long) recipe.levelCost() * (i + 1L);
                if (mLong > Integer.MAX_VALUE || sLong > Integer.MAX_VALUE || lLong > Integer.MAX_VALUE) {
                    reasons[i] = StationReason.INVALID_DATA;
                    continue;
                }
                int mCost = menu.getMatCost(i);
                int sCost = menu.getSigilCost(i);
                int lCost = menu.getLevelCost(i);
                int pCost = ApothMiscUtil.getExpCostForSlot(lCost, i);
                matCosts[i] = Math.max(0, mCost);
                sigilCosts[i] = Math.max(0, sCost);
                levelCosts[i] = Math.max(0, lCost);
                pointCosts[i] = Math.max(0, pCost);

                if (offer.isEmpty() || mCost < 0 || sCost < 0 || lCost < 0 || pCost < 0) {
                    reasons[i] = StationReason.INVALID_DATA;
                } else if (!creative && matStack.getCount() < mCost) {
                    reasons[i] = StationReason.MISSING_MATERIAL;
                } else if (!creative && sigilStack.getCount() < sCost) {
                    reasons[i] = StationReason.MISSING_SIGIL;
                } else if (!creative && player.experienceLevel < lCost) {
                    reasons[i] = StationReason.LOW_LEVEL;
                } else if (!creative && spendablePoints < pCost) {
                    reasons[i] = StationReason.LOW_POINTS;
                } else if (!resultSlot.mayPickup(player)) {
                    reasons[i] = StationReason.DENIED;
                } else {
                    available[i] = true;
                    reasons[i] = StationReason.OK;
                }
            }
        } catch (RuntimeException e) {
            ImmersiveApotheosis.LOGGER.warn("Reforge inspection failed at {}: {}", host.pos(), e.toString());
            return empty(host, StationReason.NO_RECIPE, ruleEpoch);
        }

        ResourceLocation rarityId = RarityRegistry.INSTANCE.getKey(matRarity);
        ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(target.getItem());

        List<Quote.Entry> entries = new ArrayList<>(3);
        for (int i = 0; i < 3; i++) {
            ItemStack offer = offered[i];
            int sockets = offer.isEmpty() ? 0 : SocketHelper.getSockets(offer);
            List<Quote.Detail> details = new ArrayList<>();
            if (!offer.isEmpty()) {
                List<AffixInstance> affixes = new ArrayList<>(AffixHelper.getAffixes(offer).values());
                affixes.sort(Comparator.comparing(a -> a.affix().getId().toString()));
                for (AffixInstance ai : affixes) {
                    details.add(new Quote.Detail(ai.affix().getId(),
                            (int) Math.round(Math.max(0F, Math.min(1F, ai.level())) * 1000F), 0));
                }
            }
            entries.add(new Quote.Entry(
                    i, itemKey, rarityId,
                    matCosts[i], sigilCosts[i], 0, levelCosts[i], pointCosts[i],
                    available[i], sockets, 0, 0, 0, details));
        }

        int selected = record.selection() != null ? record.selection().choice() : StationRecord.NO_SELECTED_ENTRY;
        boolean validSel = selected >= 0 && selected < 3;
        boolean ready = validSel && available[selected];
        StationReason topReason = !validSel ? StationReason.NO_CHOICE : reasons[selected];
        int tier = StationRules.ordinalOf(matRarity);

        var reg = host.level().registryAccess();
        String fp = persistedSeed + "|" + recipeId + "|" + selected + "|"
                + StationInventory.stackFingerprint(target, reg) + "|"
                + StationInventory.stackFingerprint(matStack, reg) + "|"
                + StationInventory.stackFingerprint(sigilStack, reg) + "|"
                + (validSel ? StationInventory.stackFingerprint(offered[selected], reg) : "NONE");

        Quote quote = new Quote(UUID.randomUUID(), host.kind(), StationRecord.Op.REFORGE,
                0, 3, validSel ? selected : StationRecord.NO_SELECTED_ENTRY,
                StationRecord.Mode.NONE, topReason, ruleEpoch, tier, ready, false, fp, entries);

        return new Inspection(quote, persistedSeed, recipeId, offered, matCosts, sigilCosts, levelCosts, pointCosts);
    }

    @Nullable
    private static ResourceLocation findRecipeId(StationHost host, ReforgingRecipe target, @Nullable ResourceLocation fallback) {
        for (RecipeHolder<ReforgingRecipe> rh : host.level().getRecipeManager().getAllRecipesFor(Apoth.RecipeTypes.REFORGING)) {
            if (rh.value() == target || rh.value().equals(target)) {
                return rh.id();
            }
        }
        return fallback;
    }

    /**
     * Exact spendable XP points from completed levels + fractional bar progress, avoiding
     * Placebo's {@code EnchantmentUtils#getExperience} next-level-total fractional inflation (§3.1 step 4).
     */
    public static long actualSpendablePoints(ServerPlayer player) {
        int completed = EnchantmentUtils.getTotalExperienceForLevel(player.experienceLevel);
        int inBar = Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
        return Math.max(0L, (long) completed + Math.max(0, inBar));
    }

    private static Inspection empty(StationHost host, StationReason reason, long ruleEpoch) {
        Quote q = Quote.unavailable(host.kind(), StationRecord.Op.REFORGE, reason, ruleEpoch);
        return new Inspection(q, 0, null, new ItemStack[]{ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY},
                new int[3], new int[3], new int[3], new int[3]);
    }

    private ReforgeQuote() {}
}
