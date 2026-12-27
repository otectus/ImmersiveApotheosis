package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.station.StationRules;
import com.otectus.immersiveapotheosis.world.StationKind;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Server-side final guard on native Apotheosis menu buttons while the corresponding hands-on station is active
 * (or while custom state remains undrained). Allows only our scoped synchronous adapter calls or drained fallback (§4.2).
 */
@Mixin(value = {SalvagingMenu.class, GemCuttingMenu.class, AugmentingMenu.class}, remap = false)
public abstract class NativeMenuGuardMixin {

    @Inject(method = {"clickMenuButton", "m_6366_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$guardNativeButton(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        if (!(player instanceof ServerPlayer sp)) return;
        ServerLevel level = sp.serverLevel();
        Object self = this;

        if (self instanceof SalvagingMenu) {
            BlockPos pos = ((BlockEntityMenuAccessor) self).immersiveapotheosis$pos();
            if (!StationRules.isNativeFallbackDrained(level, pos, StationKind.SALVAGING)
                    && !AdapterScope.isAuthorizedForHost(sp.getUUID(), level.dimension(), pos)) {
                cir.setReturnValue(false);
            }
        } else if (self instanceof AugmentingMenu) {
            BlockPos pos = ((BlockEntityMenuAccessor) self).immersiveapotheosis$pos();
            if (!StationRules.isNativeFallbackDrained(level, pos, StationKind.AUGMENTING)
                    && !AdapterScope.isAuthorizedForHost(sp.getUUID(), level.dimension(), pos)) {
                cir.setReturnValue(false);
            }
        } else if (self instanceof GemCuttingMenu) {
            if (StationRules.handsOnActive(StationKind.GEM_CUTTING)) {
                cir.setReturnValue(false);
            }
        }
    }
}
