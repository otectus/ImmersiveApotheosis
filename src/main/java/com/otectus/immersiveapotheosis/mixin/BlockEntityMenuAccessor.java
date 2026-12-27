package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.placebo.menu.BlockEntityMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = BlockEntityMenu.class, remap = false)
public interface BlockEntityMenuAccessor {
    @Accessor("pos")
    BlockPos immersiveapotheosis$pos();

    @Accessor("tile")
    BlockEntity immersiveapotheosis$tile();
}
