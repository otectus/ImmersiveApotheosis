package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ReforgingTableTile.class, remap = false)
public interface ReforgeInventoryAccessor {
    @Accessor("inv")
    InternalItemHandler immersiveapotheosis$inv();
}
