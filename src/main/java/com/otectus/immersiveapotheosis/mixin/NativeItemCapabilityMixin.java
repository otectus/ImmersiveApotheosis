package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.world.StationItemHandler;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableTile;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Interposes {@link StationItemHandler} on Apotheosis's three native station BlockEntities'
 * capability provider accessors ({@code getInventory} on Reforging/Augmenting and {@code getItemHandler}
 * on Salvaging), leaving menus (which access {@code inv}/{@code output} directly) and unrelated
 * capabilities intact (§2.3).
 */
@Mixin(value = {ReforgingTableTile.class, SalvagingTableTile.class, AugmentingTableTile.class}, remap = false)
public abstract class NativeItemCapabilityMixin {

    @Unique
    private StationItemHandler immersiveapotheosis$wrappedHandler;
    @Unique
    private IItemHandler immersiveapotheosis$observedNative;

    @Inject(method = {"getInventory", "getItemHandler"}, at = @At("RETURN"), cancellable = true, remap = false, require = 1)
    private void immersiveapotheosis$wrapItemCapability(CallbackInfoReturnable<IItemHandler> cir) {
        IItemHandler raw = cir.getReturnValue();
        if (raw == null) return;
        if (raw instanceof StationItemHandler) return;

        BlockEntity self = (BlockEntity) (Object) this;
        if (immersiveapotheosis$wrappedHandler == null || immersiveapotheosis$observedNative != raw) {
            immersiveapotheosis$observedNative = raw;
            immersiveapotheosis$wrappedHandler = new StationItemHandler(self, raw);
        }
        cir.setReturnValue(immersiveapotheosis$wrappedHandler);
    }
}
