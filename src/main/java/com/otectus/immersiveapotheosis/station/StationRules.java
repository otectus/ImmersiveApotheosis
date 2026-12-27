package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.GemItem;
import dev.shadowsoffire.apotheosis.socket.gem.UnsocketedGem;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/** Shared station rules: active hands-on policy, native drain checks, and stack tier resolution. */
public final class StationRules {

    /** Optional client-side live rule reader backed by {@code RulesS2C}, registered without importing client classes. */
    public interface ClientRuleOverlay {
        boolean isSynced();
        boolean isEnabled(StationKind kind);
        boolean handsOnSigils();
    }

    @Nullable private static volatile ClientRuleOverlay clientRuleOverlay;

    public static void setClientRuleOverlay(@Nullable ClientRuleOverlay overlay) {
        clientRuleOverlay = overlay;
    }

    /**
     * Whether {@code kind} is currently controlled by the 1.2.0 hands-on in-world framework.
     * Gated on Adventure module, config switch, retrofit availability, Runic Skills scope compatibility,
     * and a registered adapter.
     */
    public static boolean handsOnActive(StationKind kind) {
        return handsOnActive(null, kind);
    }

    /** Level-aware rule check: uses live-synced {@code RulesS2C} on connected clients after config reloads. */
    public static boolean handsOnActive(@Nullable Level level, StationKind kind) {
        if (kind == null || !ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(kind)) return false;
        if (StationController.adapter(kind) == null) return false;
        if (kind == StationKind.SOCKETING) {
            return handsOnSocketingEnabled(level) || sigilsHandsOnActive(level);
        }
        if (level != null && level.isClientSide) {
            ClientRuleOverlay overlay = clientRuleOverlay;
            if (overlay != null && overlay.isSynced()) {
                return overlay.isEnabled(kind);
            }
        }
        return ServerConfig.isEnabled(kind);
    }

    /** True iff hands-on gem socketing on the smithing table is currently active. */
    public static boolean handsOnSocketingEnabled() {
        return handsOnSocketingEnabled(null);
    }

    public static boolean handsOnSocketingEnabled(@Nullable Level level) {
        if (!ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(StationKind.SOCKETING)) return false;
        if (StationController.adapter(StationKind.SOCKETING) == null) return false;
        if (!RunicSkillsBridge.allowsHandsOnSocketing()) return false;
        if (level != null && level.isClientSide) {
            ClientRuleOverlay overlay = clientRuleOverlay;
            if (overlay != null && overlay.isSynced()) {
                return overlay.isEnabled(StationKind.SOCKETING);
            }
        }
        return ServerConfig.isEnabled(StationKind.SOCKETING);
    }

    /** True iff hands-on sigil operations (Add Sockets, Withdrawal, Unnaming) on the smithing table are active. */
    public static boolean sigilsHandsOnActive() {
        return sigilsHandsOnActive(null);
    }

    public static boolean sigilsHandsOnActive(@Nullable Level level) {
        if (!ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationHosts.retrofitAvailable(StationKind.SOCKETING)) return false;
        if (StationController.adapter(StationKind.SOCKETING) == null) return false;
        if (!RunicSkillsBridge.allowsHandsOnSocketing()) return false;
        if (level != null && level.isClientSide) {
            ClientRuleOverlay overlay = clientRuleOverlay;
            if (overlay != null && overlay.isSynced()) {
                return overlay.handsOnSigils();
            }
        }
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

    /** The stack's rarity/purity rank clamped to 0..5 for physical work difficulty, or 0 if unranked. */
    public static int tier(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        if (stack.getItem() instanceof GemItem) {
            UnsocketedGem gem = UnsocketedGem.of(stack);
            return gem.isValid() ? Math.max(0, Math.min(5, gem.purity().ordinal())) : 0;
        }
        DynamicHolder<?> rarity = AffixHelper.getRarity(stack);
        return rarity != null && rarity.isBound() ? ordinal(rarity) : 0;
    }

    public static int ordinal(DynamicHolder<?> holder) {
        if (holder == null || !holder.isBound() || !(holder.get() instanceof LootRarity r)) {
            return 0;
        }
        return ordinalOf(r);
    }

    public static int ordinalOf(LootRarity rarity) {
        if (rarity == null) return 0;
        List<LootRarity> sorted = RarityRegistry.getSortedRarities();
        int idx = sorted.indexOf(rarity);
        return idx >= 0 ? Math.max(0, Math.min(5, idx)) : 0;
    }

    private StationRules() {}
}
