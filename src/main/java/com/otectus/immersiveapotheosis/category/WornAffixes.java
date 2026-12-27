package com.otectus.immersiveapotheosis.category;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.station.SmithingRoute;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketedGems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single authoritative resolution of what a worn jewelry piece's Apotheosis data does (§4.1 / D13):
 * active affixes (checked for support at the capped rarity!), unsupported-at-cap affixes, dormant affixes,
 * hook-only active affixes, effective socket count, hidden-gem flag, valid gems, and scaled attribute modifiers.
 *
 * <p>The worn effect, the client tooltip, and tests all read this single resolver.
 */
public record WornAffixes(
        ItemStack piece,
        LootCategory category,
        List<AffixInstance> active,
        List<AffixInstance> dormant,
        List<AffixInstance> unsupported,
        SocketedGems gems,
        @Nullable LootRarity rarityCap,
        int effectiveSockets,
        boolean hasHiddenGems
) {
    private static final Set<String> WARNED_UNKNOWN_CAP = ConcurrentHashMap.newKeySet();
    private static final Set<String> WARNED_UNSUPPORTED = ConcurrentHashMap.newKeySet();

    public record Mod(Attribute attribute, double amount, AttributeModifier.Operation operation) {}

    /** Empty for anything that is not enabled jewelry, or jewelry with neither affixes, gems, nor hidden gems. */
    public static Optional<WornAffixes> of(ItemStack stack) {
        if (!ImmersiveApotheosis.adventureEnabled()) return Optional.empty();
        JewelryCategories.Form form = JewelryCategories.formOf(stack);
        if (form == null || !form.enabled() || !stack.hasTag()) return Optional.empty();
        LootCategory category = JewelryCategories.categories().get(form);
        if (category == null) return Optional.empty();

        ItemStack piece = stack.copy();
        int effectiveSockets = SocketHelper.getSockets(piece);
        SocketedGems gems = SocketHelper.getGems(piece);
        boolean hiddenGems = SmithingRoute.hasHiddenOrMalformedGems(piece);
        List<AffixInstance> all = new ArrayList<>(AffixHelper.getAffixes(piece).values());
        if (all.isEmpty() && gems.streamValidGems().findAny().isEmpty() && !hiddenGems) {
            return Optional.empty();
        }

        all.sort(Comparator.comparing((AffixInstance a) -> a.affix().isBound() ? a.affix().get().getType().ordinal() : Integer.MAX_VALUE)
                .thenComparing(a -> a.affix().getId().toString()));
        int limit = Math.min(all.size(), Math.max(0, ServerConfig.get(ServerConfig.JEWELRY_MAX_ACTIVE_AFFIXES)));
        LootRarity cap = cap();
        LootRarity capped = null;

        List<AffixInstance> active = new ArrayList<>(limit);
        List<AffixInstance> unsupported = new ArrayList<>();
        for (AffixInstance original : all.subList(0, limit)) {
            AffixInstance candidate = original;
            if (cap != null && original.rarity().isBound() && original.rarity().get().ordinal() > cap.ordinal()) {
                candidate = new AffixInstance(original.affix(), original.stack(), RarityRegistry.INSTANCE.holder(cap), original.level());
                capped = cap;
            }
            if (!candidate.isValid()) {
                unsupported.add(original);
                continue;
            }
            LootRarity effectiveRarity = candidate.rarity().get();
            // Verify affix actually supports this item/category at the capped rarity (§4.1 / D13).
            if (!candidate.affix().get().canApplyTo(piece, category, effectiveRarity)) {
                unsupported.add(original);
                String warnKey = candidate.affix().getId() + "@" + RarityRegistry.INSTANCE.getKey(effectiveRarity);
                if (WARNED_UNSUPPORTED.add(warnKey)) {
                    ImmersiveApotheosis.LOGGER.warn(
                            "Suppressing jewelry affix {} at capped rarity {}: affix does not support that rarity",
                            candidate.affix().getId(), RarityRegistry.INSTANCE.getKey(effectiveRarity));
                }
                continue;
            }
            active.add(candidate);
        }

        List<AffixInstance> dormant = List.copyOf(all.subList(limit, all.size()));
        return Optional.of(new WornAffixes(
                piece, category, List.copyOf(active), dormant, List.copyOf(unsupported),
                gems, capped, effectiveSockets, hiddenGems));
    }

    /** The configured rarity cap, or null when the configured id is not a registered Apotheosis rarity (warns once). */
    @Nullable
    static LootRarity cap() {
        String raw = ServerConfig.get(ServerConfig.JEWELRY_MAX_RARITY);
        if (raw == null || raw.isBlank()) return null;
        ResourceLocation id = ResourceLocation.tryParse(raw);
        LootRarity rarity = id == null ? null : RarityRegistry.INSTANCE.getValue(id);
        if (rarity == null && !RarityRegistry.INSTANCE.getValues().isEmpty() && WARNED_UNKNOWN_CAP.add(raw)) {
            ImmersiveApotheosis.LOGGER.warn("Configured jewelry.maxRarity '{}' is not a registered Apotheosis rarity; cap inactive", raw);
        }
        return rarity;
    }

    /** Every attribute modifier the piece grants when worn, already scaled by the jewelry multipliers. */
    public List<Mod> modifiers() {
        double affixScale = ServerConfig.get(ServerConfig.JEWELRY_AFFIX_VALUE_MULTIPLIER);
        double gemScale = ServerConfig.get(ServerConfig.JEWELRY_GEM_VALUE_MULTIPLIER);
        List<Mod> out = new ArrayList<>();
        for (AffixInstance a : active) {
            a.addModifiers(EquipmentSlot.LEGS, (attribute, m) -> out.add(new Mod(attribute, m.getAmount() * affixScale, m.getOperation())));
        }
        gems.addModifiers(category, EquipmentSlot.LEGS, (attribute, m) -> out.add(new Mod(attribute, m.getAmount() * gemScale, m.getOperation())));
        return out;
    }

    /** Active affixes that emit no attribute modifiers (hook-only effects such as combat/damage/break/arrow triggers). */
    public List<AffixInstance> hookOnlyActive() {
        List<AffixInstance> out = new ArrayList<>();
        for (AffixInstance a : active) {
            AtomicBoolean hasMod = new AtomicBoolean(false);
            a.addModifiers(EquipmentSlot.LEGS, (attr, mod) -> hasMod.set(true));
            if (!hasMod.get()) {
                out.add(a);
            }
        }
        return List.copyOf(out);
    }
}
