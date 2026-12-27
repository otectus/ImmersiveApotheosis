package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.world.StationBlockEntity;
import com.otectus.immersiveapotheosis.world.StationHosts;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents creative Ctrl+PickBlock (or any BlockEntity#saveToItem copy) from leaking private
 * {@code immersive_apotheosis:station} receipts onto an item stack on native or retrofit hosts.
 */
@Mixin(BlockEntity.class)
public abstract class StationPickBlockMixin {

    @Inject(method = "saveToItem", at = @At("RETURN"))
    private void immersiveapotheosis$stripPrivateStationData(ItemStack stack, HolderLookup.Provider registries, CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (StationHosts.isStationBlockEntity(self)) {
            StationBlockEntity.stripStationFromItem(stack);
        }
    }
}
