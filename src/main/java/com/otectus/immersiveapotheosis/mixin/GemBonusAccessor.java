package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.bonus.GemBonus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** Typed accessor for {@link Gem#bonusMap}, eliminating reflection in {@code JewelryGemBonuses} (§4.1 / D13). */
@Mixin(value = Gem.class, remap = false)
public interface GemBonusAccessor {
    @Accessor("bonusMap")
    Map<LootCategory, GemBonus> immersiveapotheosis$bonusMap();
}
