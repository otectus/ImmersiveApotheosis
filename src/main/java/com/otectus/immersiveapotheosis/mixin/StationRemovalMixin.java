package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Narrow HEAD hook on {@code BlockStateBase#onRemove} for the six exact station hosts on the server side.
 * Settles any bound transaction once and drops only custom station roles before native {@code onRemove} drops native slots.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class StationRemovalMixin {

    @Inject(method = "onRemove", at = @At("HEAD"))
    private void immersiveapotheosis$onHostRemove(Level level, BlockPos pos, BlockState newState, boolean isMoving, CallbackInfo ci) {
        if (level.isClientSide || !(level instanceof ServerLevel serverLevel)) return;
        BlockState oldState = (BlockState) (Object) this;
        if (oldState.getBlock() == newState.getBlock()) return;
        StationKind kind = StationHosts.kindOf(oldState);
        if (kind == null) return;
        StationRecovery.onHostRemoved(serverLevel, pos, oldState, newState, kind, isMoving);
    }
}
