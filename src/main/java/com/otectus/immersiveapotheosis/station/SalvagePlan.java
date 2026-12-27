package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.Performance;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure server-side planning for batch dismantling on the Salvaging Table (§3.3).
 * Snapshots every per-unit output range independently (preserving tags, zero minima, and repeated outputs).
 */
public final class SalvagePlan {

    public record LiveDescriptor(ItemStack unitCopy, SalvagingRecipe.OutputData outputData,
                                 StationRecord.SalvageRange range) {}

    public record Result(
            boolean valid,
            StationReason reason,
            List<StationRecord.SalvageRange> ranges,
            List<LiveDescriptor> liveDescriptors,
            int totalMin,
            int totalMax,
            int maxTier,
            int embeddedGems,
            boolean shortVariant,
            String fingerprint
    ) {
        public static Result invalid(StationReason reason) {
            return new Result(false, reason, List.of(), List.of(), 0, 0, 0, 0, false, "");
        }
    }

    public static Result build(ServerLevel level, List<StationRecord.RoleEntry> batchEntries) {
        if (batchEntries.isEmpty()) return Result.invalid(StationReason.NO_TARGET);
        if (batchEntries.size() > StationRecord.MAX_SALVAGE_SOURCES) {
            return Result.invalid(StationReason.ROLE_FULL);
        }

        List<StationRecord.SalvageRange> ranges = new ArrayList<>();
        List<LiveDescriptor> live = new ArrayList<>();
        StringBuilder fp = new StringBuilder();
        int totalMin = 0;
        int totalMax = 0;
        int maxTier = 0;
        int embeddedGems = 0;
        int estimatedMaxStacks = 0;

        for (int srcIdx = 0; srcIdx < batchEntries.size(); srcIdx++) {
            StationRecord.RoleEntry entry = batchEntries.get(srcIdx);
            ItemStack unit = entry.copyStack();
            if (unit.isEmpty() || unit.getCount() != 1) {
                return Result.invalid(StationReason.INVALID_DATA);
            }
            SalvagingRecipe recipe = SalvagingMenu.findMatch(level, unit);
            if (recipe == null) {
                // Stale or removed recipe in a mixed batch disables the seal until removed; never deletes the item.
                return Result.invalid(StationReason.NO_RECIPE);
            }
            fp.append(entry.index()).append(':').append(recipe.getId()).append(':')
                    .append(StationInventory.stackFingerprint(unit)).append(';');
            maxTier = Math.max(maxTier, StationRules.tier(unit));
            embeddedGems += (int) SocketHelper.getGems(unit).streamValidGems().count();

            List<SalvagingRecipe.OutputData> outputs = recipe.getOutputs();
            for (int ord = 0; ord < outputs.size(); ord++) {
                SalvagingRecipe.OutputData od = outputs.get(ord);
                ItemStack outStack = od.getStack().copy();
                if (outStack.isEmpty()) continue;
                int[] bounds = SalvagingMenu.getSalvageCounts(od, unit);
                int min = Math.max(0, bounds[0]);
                int max = Math.max(min, bounds[1]);
                if (ranges.size() >= StationRecord.MAX_OUTPUT_DESCRIPTORS) {
                    return Result.invalid(StationReason.OVERSIZED);
                }
                StationRecord.SalvageRange sr = new StationRecord.SalvageRange(outStack, min, max, srcIdx, ord);
                ranges.add(sr);
                live.add(new LiveDescriptor(unit.copy(), od, sr));
                totalMin += min;
                totalMax += max;
                int maxStackSize = Math.max(1, outStack.getMaxStackSize());
                estimatedMaxStacks += (max + maxStackSize - 1) / maxStackSize;
            }
        }

        if (ranges.isEmpty() || totalMax <= 0) {
            return Result.invalid(StationReason.EMPTY_OUTPUT);
        }
        if (estimatedMaxStacks > StationRecord.MAX_RESULT_STACKS) {
            return Result.invalid(StationReason.OVERSIZED);
        }

        int threshold = ServerConfig.get(ServerConfig.SALVAGE_MIN_OUTPUTS);
        boolean shortVariant = ServerConfig.get(ServerConfig.SHORT_SALVAGE)
                && threshold > 0
                && totalMax < threshold;

        return new Result(true, StationReason.OK, List.copyOf(ranges), List.copyOf(live),
                totalMin, totalMax, maxTier, embeddedGems, shortVariant, fp.toString());
    }

    /** Evaluates full-work performed yields using {@link Performance#yieldCount} per independent descriptor. */
    public static List<ItemStack> evaluatePerformed(List<StationRecord.SalvageRange> ranges, double score) {
        List<ItemStack> out = new ArrayList<>();
        for (StationRecord.SalvageRange r : ranges) {
            int count = Performance.yieldCount(r.min(), r.max(), score);
            if (count > 0 && !r.stack().isEmpty()) {
                ItemStack s = r.copyStack();
                s.setCount(count);
                out.add(s);
            }
        }
        return out;
    }

    /** Evaluates short-sever or bypass yields using native {@link SalvagingMenu#getSalvageCount} once per descriptor. */
    public static List<ItemStack> evaluateNativeRandom(List<LiveDescriptor> live, RandomSource random) {
        List<ItemStack> out = new ArrayList<>();
        for (LiveDescriptor d : live) {
            int count = SalvagingMenu.getSalvageCount(d.outputData(), d.unitCopy(), random);
            if (count > 0 && !d.range().stack().isEmpty()) {
                ItemStack s = d.range().copyStack();
                s.setCount(count);
                out.add(s);
            }
        }
        return out;
    }

    /** Evaluates frozen minimum return on interruption/abort without requiring live recipes or RNG. */
    public static List<ItemStack> evaluateMinimum(List<StationRecord.SalvageRange> ranges) {
        List<ItemStack> out = new ArrayList<>();
        for (StationRecord.SalvageRange r : ranges) {
            if (r.min() > 0 && !r.stack().isEmpty()) {
                ItemStack s = r.copyStack();
                s.setCount(r.min());
                out.add(s);
            }
        }
        return out;
    }

    private SalvagePlan() {}
}
