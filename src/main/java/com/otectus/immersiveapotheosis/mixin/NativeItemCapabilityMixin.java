package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.world.StationItemHandler;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableTile;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Interposes {@link StationItemHandler} on Apotheosis's three native station BlockEntities'
 * {@code getCapability(ITEM_HANDLER, side)} overrides (including {@code null} side), leaving unrelated
 * capabilities intact and invalidating cleanly whenever the native capability invalidates (§2.3).
 */
@Mixin(value = {ReforgingTableTile.class, SalvagingTableTile.class, AugmentingTableTile.class}, remap = false)
public abstract class NativeItemCapabilityMixin {

    @Unique
    private LazyOptional<IItemHandler> immersiveapotheosis$wrappedCap;
    @Unique
    private LazyOptional<?> immersiveapotheosis$observedNative;

    @Inject(method = "getCapability", at = @At("RETURN"), cancellable = true, remap = false)
    private <T> void immersiveapotheosis$wrapItemCapability(Capability<T> cap, Direction side,
                                                            CallbackInfoReturnable<LazyOptional<T>> cir) {
        if (cap != ForgeCapabilities.ITEM_HANDLER) return;
        LazyOptional<T> nativeOpt = cir.getReturnValue();
        if (nativeOpt == null || !nativeOpt.isPresent()) return;

        BlockEntity self = (BlockEntity) (Object) this;
        if (immersiveapotheosis$wrappedCap == null
                || !immersiveapotheosis$wrappedCap.isPresent()
                || immersiveapotheosis$observedNative != nativeOpt) {
            if (immersiveapotheosis$wrappedCap != null) {
                immersiveapotheosis$wrappedCap.invalidate();
            }
            IItemHandler raw = (IItemHandler) nativeOpt.orElseThrow(IllegalStateException::new);
            StationItemHandler wrapped = new StationItemHandler(self, raw);
            LazyOptional<IItemHandler> next = LazyOptional.of(() -> wrapped);
            nativeOpt.addListener(ignored -> next.invalidate());
            immersiveapotheosis$observedNative = nativeOpt;
            immersiveapotheosis$wrappedCap = next;
        }
        cir.setReturnValue(immersiveapotheosis$wrappedCap.cast());
    }
}
