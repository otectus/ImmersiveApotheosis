package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.AdventureConfig;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.Affix;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import dev.shadowsoffire.placebo.util.EnchantmentUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure server-side inspection for the Augmenting Table (§3.5), adapted to Apotheosis 8.x's
 * {@link AdventureConfig} sigil + XP level costs, {@link AugmentingMenu#canAugment}, and
 * player-aware {@code computeAlternatives(Player, ItemStack, AffixInstance)}.
 */
public final class AugmentQuote {

    /** Server-only subclass strictly exposing Apotheosis's protected static alternatives helper. */
    private static final class AlternativesHelper extends AugmentingMenu {
        private AlternativesHelper(int id, Inventory inv) {
            super(id, inv, net.minecraft.core.BlockPos.ZERO);
        }

        static List<DynamicHolder<Affix>> alternatives(Player player, ItemStack stack, AffixInstance target) {
            return AugmentingMenu.computeAlternatives(player, stack, target);
        }
    }

    public record Inspection(
            Quote quote,
            List<AffixInstance> affixes,
            int resolvedIndex,
            @Nullable ResourceLocation selectedAffixId,
            StationRecord.Mode mode,
            int sigilCost,
            int levelCost,
            int pointsCost
    ) {}

    public static int sigilCostFor(StationRecord.Mode mode) {
        return Math.max(0, mode == StationRecord.Mode.REROLL
                ? AdventureConfig.rerollSigilCost
                : AdventureConfig.upgradeSigilCost);
    }

    public static int levelCostFor(StationRecord.Mode mode) {
        return Math.max(0, mode == StationRecord.Mode.REROLL
                ? AdventureConfig.rerollLevelCost
                : AdventureConfig.upgradeLevelCost);
    }

    public static int pointsCostFor(StationRecord.Mode mode) {
        int levels = levelCostFor(mode);
        return levels > 0 ? Math.max(0, EnchantmentUtils.getTotalExperienceForLevel(levels)) : 0;
    }

    public static Inspection inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.hasOutputTray()) {
            return empty(StationReason.TRAY_FULL, ruleEpoch);
        }
        ItemStack target = record.findRole(StationRecord.Role.TARGET, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (target.isEmpty()) return empty(StationReason.NO_TARGET, ruleEpoch);

        if (!AffixHelper.hasAffixes(target)) return empty(StationReason.NO_AFFIX, ruleEpoch);
        if (!ReforgeExecution.allStoredAffixesResolve(target)) return empty(StationReason.INVALID_DATA, ruleEpoch);
        var rarityHolder = AffixHelper.getRarity(target);
        if (rarityHolder == null || !rarityHolder.isBound()) return empty(StationReason.INVALID_DATA, ruleEpoch);

        List<AffixInstance> eligible = AugmentingMenu.computeItemAffixes(target);
        if (eligible.isEmpty()) return empty(StationReason.NO_AFFIX, ruleEpoch);

        ItemStack sigilStack = host.getNativeCopy(0);
        if (!sigilStack.isEmpty() && !sigilStack.is(Apoth.Items.SIGIL_OF_ENHANCEMENT.value())) {
            return empty(StationReason.WRONG_ITEM, ruleEpoch);
        }
        int sigilsHave = sigilStack.getCount();
        boolean creative = player.getAbilities().instabuild;
        long spendablePoints = ReforgeQuote.actualSpendablePoints(player);

        StationRecord.Selection sel = record.selection();
        StationRecord.Mode mode = sel != null && sel.mode() != StationRecord.Mode.NONE
                ? sel.mode() : StationRecord.Mode.UPGRADE;

        int upgradeSigils = sigilCostFor(StationRecord.Mode.UPGRADE);
        int upgradeLevels = levelCostFor(StationRecord.Mode.UPGRADE);
        int upgradePoints = pointsCostFor(StationRecord.Mode.UPGRADE);
        int rerollSigils = sigilCostFor(StationRecord.Mode.REROLL);
        int rerollLevels = levelCostFor(StationRecord.Mode.REROLL);
        int rerollPoints = pointsCostFor(StationRecord.Mode.REROLL);

        int modeSigils = mode == StationRecord.Mode.REROLL ? rerollSigils : upgradeSigils;
        int modeLevels = mode == StationRecord.Mode.REROLL ? rerollLevels : upgradeLevels;
        int modePoints = mode == StationRecord.Mode.REROLL ? rerollPoints : upgradePoints;

        // Resolve selected affix ID independently of page; fall back to selection choice index if ID unset.
        int resolvedIndex = -1;
        ResourceLocation wantedId = sel != null ? sel.affix() : null;
        if (wantedId != null) {
            for (int i = 0; i < eligible.size(); i++) {
                if (eligible.get(i).affix().getId().equals(wantedId)) {
                    resolvedIndex = i;
                    break;
                }
            }
        } else if (sel != null && sel.choice() >= 0 && sel.choice() < eligible.size()) {
            resolvedIndex = sel.choice();
        }
        int totalPages = Math.max(1, (eligible.size() + 2) / 3);
        int page = sel != null ? Math.floorMod(sel.page(), totalPages) : (resolvedIndex >= 0 ? resolvedIndex / 3 : 0);

        int from = page * 3;
        int to = Math.min(eligible.size(), from + 3);
        List<Quote.Entry> pageEntries = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            AffixInstance ai = eligible.get(i);
            int alts = AlternativesHelper.alternatives(player, target, ai).size();
            boolean canUpgrade = AugmentingMenu.canAugment(ai)
                    && (creative || (sigilsHave >= upgradeSigils && player.experienceLevel >= upgradeLevels && spendablePoints >= upgradePoints));
            boolean canReroll = alts > 0
                    && (creative || (sigilsHave >= rerollSigils && player.experienceLevel >= rerollLevels && spendablePoints >= rerollPoints));
            boolean avail = mode == StationRecord.Mode.UPGRADE ? canUpgrade : canReroll;

            List<Quote.Detail> details = new ArrayList<>();
            details.add(detail(ai, i == resolvedIndex ? Quote.Detail.FLAG_SELECTED : 0));
            // Keep the selection visible when browsing a different page. Only the owner sees this list.
            if (i == from && resolvedIndex >= 0) {
                if (resolvedIndex != i) details.add(detail(eligible.get(resolvedIndex), Quote.Detail.FLAG_SELECTED));
                for (int j = 0; j < eligible.size() && details.size() < 8; j++) {
                    if (j != i && j != resolvedIndex) details.add(detail(eligible.get(j), Quote.Detail.FLAG_ROSTER));
                }
            }

            pageEntries.add(new Quote.Entry(
                    i, ai.affix().getId(), rarityHolder.getId(),
                    0, modeSigils, 0, modeLevels, modePoints,
                    avail, 0, alts, 0, 0, details));
        }

        boolean ready = false;
        StationReason reason;
        ResourceLocation selectedId = null;
        if (resolvedIndex < 0 || resolvedIndex >= eligible.size()) {
            reason = StationReason.NO_CHOICE;
        } else {
            AffixInstance chosen = eligible.get(resolvedIndex);
            selectedId = chosen.affix().getId();
            if (mode == StationRecord.Mode.UPGRADE) {
                if (!AugmentingMenu.canAugment(chosen)) reason = StationReason.MAX_LEVEL;
                else if (!creative && sigilsHave < upgradeSigils) reason = StationReason.MISSING_SIGIL;
                else if (!creative && player.experienceLevel < upgradeLevels) reason = StationReason.LOW_LEVEL;
                else if (!creative && spendablePoints < upgradePoints) reason = StationReason.LOW_POINTS;
                else { ready = true; reason = StationReason.OK; }
            } else if (mode == StationRecord.Mode.REROLL) {
                int alts = AlternativesHelper.alternatives(player, target, chosen).size();
                if (alts <= 0) reason = StationReason.NO_ALTERNATIVE;
                else if (!creative && sigilsHave < rerollSigils) reason = StationReason.MISSING_SIGIL;
                else if (!creative && player.experienceLevel < rerollLevels) reason = StationReason.LOW_LEVEL;
                else if (!creative && spendablePoints < rerollPoints) reason = StationReason.LOW_POINTS;
                else { ready = true; reason = StationReason.OK; }
            } else {
                reason = StationReason.INVALID_MODE;
            }
        }

        StationRecord.Op op = mode == StationRecord.Mode.REROLL ? StationRecord.Op.REROLL : StationRecord.Op.UPGRADE;
        int tier = StationRules.ordinal(rarityHolder);
        var reg = host.level().registryAccess();
        String fp = mode.id + "|" + (selectedId != null ? selectedId : "NONE") + "|" + resolvedIndex
                + "|" + modeSigils + "|" + modeLevels + "|"
                + StationInventory.stackFingerprint(target, reg) + "|"
                + StationInventory.stackFingerprint(sigilStack, reg);

        Quote quote = new Quote(UUID.randomUUID(), StationKind.AUGMENTING, op,
                page, eligible.size(), resolvedIndex >= 0 ? resolvedIndex : StationRecord.NO_SELECTED_ENTRY,
                mode, reason, ruleEpoch, tier, ready, false, fp, pageEntries);

        return new Inspection(quote, eligible, resolvedIndex, selectedId, mode, modeSigils, modeLevels, modePoints);
    }

    private static Quote.Detail detail(AffixInstance ai, int flags) {
        boolean capped = !AugmentingMenu.canAugment(ai);
        return new Quote.Detail(ai.affix().getId(), Math.round(ai.level() * 1000F),
                flags | (capped ? Quote.Detail.FLAG_CAPPED : 0));
    }

    /** The terminal comparison reads only a committed tray item. Never inspect a paid transaction outcome. */
    static Quote tray(StationRecord record, long epoch) {
        var stack = record.findRole(StationRecord.Role.TRAY, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (stack.isEmpty() || !ReforgeExecution.allStoredAffixesResolve(stack))
            return Quote.unavailable(StationKind.AUGMENTING, StationRecord.Op.UPGRADE, StationReason.TRAY_FULL, epoch);
        var affixes = AugmentingMenu.computeItemAffixes(stack);
        var entries = affixes.stream().limit(1).map(first -> new Quote.Entry(0, first.affix().getId(), null,
                0, 0, 0, 0, 0, false, 0, 0, 0, 0,
                affixes.stream().limit(8).map(ai -> detail(ai, Quote.Detail.FLAG_ROSTER)).toList())).toList();
        return new Quote(new UUID(0, 0), StationKind.AUGMENTING, StationRecord.Op.UPGRADE, 0, affixes.size(),
                StationRecord.NO_SELECTED_ENTRY, StationRecord.Mode.NONE, StationReason.TRAY_FULL,
                epoch, 0, false, false, "", entries);
    }

    private static Inspection empty(StationReason reason, long ruleEpoch) {
        return new Inspection(
                Quote.unavailable(StationKind.AUGMENTING, StationRecord.Op.UPGRADE, reason, ruleEpoch),
                List.of(), -1, null, StationRecord.Mode.NONE, 0, 0, 0);
    }

    private AugmentQuote() {}
}
