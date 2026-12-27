package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.world.StationRouter;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep Diegesis' packet bookkeeping, then yield only the hits owned by the station router. */
@Pseudo
@Mixin(targets = "com.pockyl.diegesis.impl.client.DiegesisClientRuntime", remap = false)
abstract class DiegesisSmithingMixin {
    private static final String MOTIONS = "Lcom/pockyl/diegesis/impl/client/motion/Motions;get()Lcom/pockyl/diegesis/impl/client/motion/Motions;";

    // Both Forge listeners run at LOWEST. A null answer lets the normal event and packet proceed.
    @Inject(method = "onUseBlock", at = @At(value = "INVOKE", target = MOTIONS, ordinal = 0), cancellable = true, require = 0)
    private static void immersiveApotheosis$yieldUse(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                                    CallbackInfoReturnable<InteractionResult> callback) {
        if (StationRouter.claimsClientSmithing(player, hand, hit)) callback.setReturnValue(null);
    }

    // The game-mode RETURN hook can independently start a focus session even if Forge was cancelled.
    @Inject(method = "afterUseBlock", at = @At(value = "INVOKE", target = MOTIONS, ordinal = 0), cancellable = true, require = 0)
    private static void immersiveApotheosis$yieldFocus(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                                      InteractionResult result, CallbackInfo callback) {
        if (StationRouter.claimsClientSmithing(player, hand, hit)) callback.cancel();
    }
}
