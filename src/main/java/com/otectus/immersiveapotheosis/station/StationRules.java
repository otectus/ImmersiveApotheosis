package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemItem;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** Shared station rules: active hands-on policy, native drain checks, and stack tier resolution. */
public final class StationRules {

    /**
     * Whether {@code kind} is currently controlled by the 1.2.0 hands-on in-world framework.
     * Gated on Adventure module, config switch, retrofit availability, Runic Skills scope compatibility,
     * and a registered adapter.
     */
    public static boolean handsOnActive(StationKind kind) {
        if (kind == null || !ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(kind)) return false;
        if (StationController.adapter(kind) == null) return false;
        if (kind == StationKind.SOCKETING) {
            return handsOnSocketingEnabled() || sigilsHandsOnActive();
        }
        return ServerConfig.isEnabled(kind);
    }

    /** True iff hands-on gem socketing on the smithing table is currently active. */
    public static boolean handsOnSocketingEnabled() {
        if (!ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(StationKind.SOCKETING)) return false;
        if (StationController.adapter(StationKind.SOCKETING) == null) return false;
        if (!RunicSkillsBridge.allowsHandsOnSocketing()) return false;
        return ServerConfig.isEnabled(StationKind.SOCKETING);
    }

    /** True iff hands-on sigil operations (Add Sockets, Withdrawal, Unnaming) on the smithing table are active. */
    public static boolean sigilsHandsOnActive() {
        if (!ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(StationKind.SOCKETING)) return false;
        if (StationController.adapter(StationKind.SOCKETING) == null) return false;
        if (!RunicSkillsBridge.allowsHandsOnSocketing()) return false;
        return ServerConfig.sigilsEnabled();
    }

    /**
     * True iff {@code kind} is disabled by config AND the physical block at {@code pos} has no pending
     * custom station state (so native behavior / fallback may run unobstructed).
     */
    public static boolean isNativeFallbackDrained(ServerLevel level, BlockPos pos, StationKind kind) {
        if (handsOnActive(kind)) return false;
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty() || !hostOpt.get().hasPersistedRecord()) return true;
        StationRecord record = hostOpt.get().readRecord();
        if (record.isQuarantined() || record.isLockedForWork() || record.phase() == StationRecord.Phase.ARMING) {
            return false;
        }
        return record.roles().isEmpty() && record.tx() == null;
    }

    /** The stack's rarity ordinal clamped to 0..5 for physical work difficulty, or 0 if unranked. */
    public static int tier(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        if (stack.getItem() instanceof GemItem) {
            DynamicHolder<?> rarity = GemInstance.unsocketed(stack).rarity();
            return rarity.isBound() ? ordinal(rarity) : 0;
        }
        DynamicHolder<?> rarity = AffixHelper.getRarity(stack);
        return rarity != null && rarity.isBound() ? ordinal(rarity) : 0;
    }

    public static int ordinal(DynamicHolder<?> holder) {
        return holder != null && holder.isBound()
                && holder.get() instanceof dev.shadowsoffire.apotheosis.adventure.loot.LootRarity r
                ? Math.max(0, Math.min(5, r.ordinal()))
                : 0;
    }

    private StationRules() {}
}
