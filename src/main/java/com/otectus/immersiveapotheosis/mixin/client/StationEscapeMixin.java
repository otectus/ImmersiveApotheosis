package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.client.StationInput;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Scopes Escape before pause menu while operating or focused on a station (§2.4). */
@Mixin(KeyboardHandler.class)
public abstract class StationEscapeMixin {

    @Redirect(
            method = "keyPress",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;pauseGame(Z)V")
    )
    private void immersiveapotheosis$interceptEscape(Minecraft mc, boolean pauseOnly) {
        if (!StationInput.consumeEscape(GLFW.GLFW_PRESS)) {
            mc.pauseGame(pauseOnly);
        }
    }
}
