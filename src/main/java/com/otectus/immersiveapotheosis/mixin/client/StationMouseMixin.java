package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.client.StationInput;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Redirects ONLY the final LocalPlayer.turn call inside MouseHandler.turnPlayer while focused (§2.4). */
@Mixin(MouseHandler.class)
public abstract class StationMouseMixin {

    @Redirect(
            method = "turnPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V")
    )
    private void immersiveapotheosis$redirectStationMouse(LocalPlayer player, double dx, double dy) {
        if (!StationInput.consumeMouseTurn(dx, dy)) {
            player.turn(dx, dy);
        }
    }
}
