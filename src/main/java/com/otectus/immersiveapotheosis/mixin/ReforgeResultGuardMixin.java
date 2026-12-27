package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.session.AdapterScope;
import com.otectus.immersiveapotheosis.station.StationRules;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Server-side guard on {@code ReforgingResultSlot#mayPickup}, resolving Simple vs Full Reforging from the bound tile.
 * Allows pickup only when drained in native fallback or inside an authorized {@link AdapterScope} (§4.2).
 */
@Mixin(value = ReforgingMenu.ReforgingResultSlot.class, remap = false)
public abstract class ReforgeResultGuardMixin {

    @Unique
    private ReforgingMenu immersiveapotheosis$menu;

    @Inject(method = "<init>", at = @At("TAIL"), remap = false)
    private void immersiveapotheosis$captureMenu(ReforgingMenu menu, IItemHandler itemHandler, int index, int xPosition, int yPosition, CallbackInfo ci) {
        this.immersiveapotheosis$menu = menu;
    }

    @Inject(method = {"mayPickup", "m_8010_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$guardReforgePickup(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (!(player instanceof ServerPlayer sp) || immersiveapotheosis$menu == null) return;
        BlockEntityMenuAccessor acc = (BlockEntityMenuAccessor) (Object) immersiveapotheosis$menu;
        BlockPos pos = acc.immersiveapotheosis$pos();
        BlockEntity tile = acc.immersiveapotheosis$tile();
        ServerLevel level = sp.serverLevel();
        StationKind kind = tile != null ? StationHosts.kindOf(tile.getBlockState()) : StationHosts.kindOf(level.getBlockState(pos));
        if (kind == null) return;
        if (!StationRules.isNativeFallbackDrained(level, pos, kind)
                && !AdapterScope.isAuthorizedForHost(sp.getUUID(), level.dimension(), pos)) {
            cir.setReturnValue(false);
        }
    }
}
