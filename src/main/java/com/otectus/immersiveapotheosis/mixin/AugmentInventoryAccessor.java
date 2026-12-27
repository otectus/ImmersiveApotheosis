package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = AugmentingTableTile.class, remap = false)
public interface AugmentInventoryAccessor {
    @Accessor("inv")
    InternalItemHandler immersiveapotheosis$inv();
}
