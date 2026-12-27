package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure server-side inspection for the Augmenting Table (§3.5).
 * Reads {@link AugmentingMenu#computeItemAffixes}, forwards protected {@code computeAlternatives}
 * through a private subclass without consuming RNG, and never predicts a reroll outcome.
 */
public final class AugmentQuote {

    /** Server-only subclass strictly exposing Apotheosis's protected static alternatives helper. */
    private static final class AlternativesHelper extends AugmentingMenu {
        private AlternativesHelper(int id, Inventory inv) {
            super(id, inv, net.minecraft.core.BlockPos.ZERO);
        }

        static List<DynamicHolder<? extends Affix>> alternatives(ItemStack stack, AffixInstance target, List<AffixInstance> current) {
            return AugmentingMenu.computeAlternatives(stack, target, current);
        }
    }

    public record Inspection(
            Quote quote,
            List<AffixInstance> affixes,
            int resolvedIndex,
            @Nullable ResourceLocation selectedAffixId,
            StationRecord.Mode mode
    ) {}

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
        if (!sigilStack.isEmpty() && !sigilStack.is(Adventure.Items.SIGIL_OF_ENHANCEMENT.get())) {
            return empty(StationReason.WRONG_ITEM, ruleEpoch);
        }
        int sigilsHave = sigilStack.getCount();
        boolean creative = player.getAbilities().instabuild;

        StationRecord.Selection sel = record.selection();
        StationRecord.Mode mode = sel != null && sel.mode() != StationRecord.Mode.NONE
                ? sel.mode() : StationRecord.Mode.UPGRADE;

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
            int alts = AlternativesHelper.alternatives(target, ai, eligible).size();
            boolean canUpgrade = ai.level() < 1.0F && (creative || sigilsHave >= AugmentingMenu.UPGRADE_COST);
            boolean canReroll = alts > 0 && (creative || sigilsHave >= AugmentingMenu.REROLL_COST);
            boolean avail = mode == StationRecord.Mode.UPGRADE ? canUpgrade : canReroll;
            int sigilCost = mode == StationRecord.Mode.UPGRADE ? AugmentingMenu.UPGRADE_COST : AugmentingMenu.REROLL_COST;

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
                    0, sigilCost, 0, 0, 0,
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
                if (chosen.level() >= 1.0F) reason = StationReason.MAX_LEVEL;
                else if (!creative && sigilsHave < AugmentingMenu.UPGRADE_COST) reason = StationReason.MISSING_SIGIL;
                else { ready = true; reason = StationReason.OK; }
            } else if (mode == StationRecord.Mode.REROLL) {
                int alts = AlternativesHelper.alternatives(target, chosen, eligible).size();
                if (alts <= 0) reason = StationReason.NO_ALTERNATIVE;
                else if (!creative && sigilsHave < AugmentingMenu.REROLL_COST) reason = StationReason.MISSING_SIGIL;
                else { ready = true; reason = StationReason.OK; }
            } else {
                reason = StationReason.INVALID_MODE;
            }
        }

        StationRecord.Op op = mode == StationRecord.Mode.REROLL ? StationRecord.Op.REROLL : StationRecord.Op.UPGRADE;
        int tier = Math.max(0, Math.min(5, rarityHolder.get().ordinal()));
        String fp = mode.id + "|" + (selectedId != null ? selectedId : "NONE") + "|" + resolvedIndex + "|"
                + StationInventory.stackFingerprint(target) + "|"
                + StationInventory.stackFingerprint(sigilStack);

        Quote quote = new Quote(UUID.randomUUID(), StationKind.AUGMENTING, op,
                page, eligible.size(), resolvedIndex >= 0 ? resolvedIndex : StationRecord.NO_SELECTED_ENTRY,
                mode, reason, ruleEpoch, tier, ready, false, fp, pageEntries);

        return new Inspection(quote, eligible, resolvedIndex, selectedId, mode);
    }

    private static Quote.Detail detail(AffixInstance ai, int flags) {
        return new Quote.Detail(ai.affix().getId(), Math.round(ai.level()*1000F),
                flags | (ai.level() >= 1F ? Quote.Detail.FLAG_CAPPED : 0));
    }

    /** The terminal comparison reads only a committed tray item. Never inspect a paid transaction outcome. */
    static Quote tray(StationRecord record, long epoch) {
        var stack = record.findRole(StationRecord.Role.TRAY, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (stack.isEmpty() || !ReforgeExecution.allStoredAffixesResolve(stack))
            return Quote.unavailable(StationKind.AUGMENTING, StationRecord.Op.UPGRADE, StationReason.TRAY_FULL, epoch);
        var affixes = AugmentingMenu.computeItemAffixes(stack);
        var entries = affixes.stream().limit(1).map(first -> new Quote.Entry(0, first.affix().getId(), null,
                0,0,0,0,0,false,0,0,0,0,
                affixes.stream().limit(8).map(ai -> detail(ai, Quote.Detail.FLAG_ROSTER)).toList())).toList();
        return new Quote(new UUID(0,0), StationKind.AUGMENTING, StationRecord.Op.UPGRADE, 0, affixes.size(),
                StationRecord.NO_SELECTED_ENTRY, StationRecord.Mode.NONE, StationReason.TRAY_FULL,
                epoch, 0, false, false, "", entries);
    }

    private static Inspection empty(StationReason reason, long ruleEpoch) {
        return new Inspection(
                Quote.unavailable(StationKind.AUGMENTING, StationRecord.Op.UPGRADE, reason, ruleEpoch),
                List.of(), -1, null, StationRecord.Mode.NONE);
    }

    private AugmentQuote() {}
}
