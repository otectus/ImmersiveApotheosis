package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.client.StationCache;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableTile;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses Apotheosis's idle client sound/sparks on an occupied reforging table (§2.1). */
@Mixin(value = ReforgingTableTile.class, remap = false)
public abstract class ReforgeIdleMixin {

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$suppressIdleEffects(Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        if (level != null && StationCache.isSuppressingNativeArt(level, pos)) {
            ci.cancel();
        }
    }
}
