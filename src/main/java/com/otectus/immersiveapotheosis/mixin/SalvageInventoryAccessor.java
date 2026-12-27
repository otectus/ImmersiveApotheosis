package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = SalvagingTableTile.class, remap = false)
public interface SalvageInventoryAccessor {
    @Accessor("output")
    InternalItemHandler immersiveapotheosis$output();
}
