package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable server-computed private inspection quote for a station owner.
 * Contains no live stacks, player identifiers, loot seeds, or raw NBT.
 */
public record Quote(
        UUID quoteId,
        StationKind kind,
        StationRecord.Op op,
        int page,
        int totalEntries,
        int selectedIndex,
        StationRecord.Mode mode,
        StationReason reason,
        long ruleEpoch,
        int tier,
        boolean ready,
        boolean shortVariant,
        String fingerprint,
        List<Entry> entries
) {
    public record Detail(ResourceLocation id, int valuePermille, int flags) {
        public static final int FLAG_CAPPED = 1;
        public static final int FLAG_DORMANT = 2;
        public static final int FLAG_SELECTED = 4;
        public static final int FLAG_ROSTER = 8;
        public Detail {
            Objects.requireNonNull(id, "id");
            valuePermille = Math.max(0, Math.min(1000, valuePermille));
        }
    }

    public record Entry(
            int index,
            ResourceLocation key,
            @Nullable ResourceLocation rarity,
            int matCost,
            int sigilCost,
            int dustCost,
            int requiredLevel,
            int pointsCost,
            boolean available,
            int sockets,
            int alternatives,
            int minYield,
            int maxYield,
            List<Detail> details
    ) {
        public Entry {
            Objects.requireNonNull(key, "key");
            index = Math.max(0, index);
            matCost = Math.max(0, matCost);
            sigilCost = Math.max(0, sigilCost);
            dustCost = Math.max(0, dustCost);
            requiredLevel = Math.max(0, requiredLevel);
            pointsCost = Math.max(0, pointsCost);
            sockets = Math.max(0, Math.min(16, sockets));
            alternatives = Math.max(0, alternatives);
            minYield = Math.max(0, minYield);
            maxYield = Math.max(0, maxYield);
            details = details == null ? List.of() : List.copyOf(details);
        }
    }

    public Quote {
        Objects.requireNonNull(quoteId, "quoteId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(op, "op");
        mode = mode == null ? StationRecord.Mode.NONE : mode;
        reason = reason == null ? StationReason.OK : reason;
        fingerprint = fingerprint == null ? "" : fingerprint;
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    public static Quote unavailable(StationKind kind, StationRecord.Op op, StationReason reason, long ruleEpoch) {
        return new Quote(new UUID(0L, 0L), kind, op, 0, 0, StationRecord.NO_SELECTED_ENTRY,
                StationRecord.Mode.NONE, reason, ruleEpoch, 0, false, false, "", List.of());
    }

    @Nullable
    public Entry selectedEntry() {
        if (selectedIndex == StationRecord.NO_SELECTED_ENTRY) return null;
        for (Entry e : entries) {
            if (e.index() == selectedIndex) return e;
        }
        return null;
    }
}
