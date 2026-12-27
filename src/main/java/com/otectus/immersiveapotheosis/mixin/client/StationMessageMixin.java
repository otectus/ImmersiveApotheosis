package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.client.StationHud;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fold only our own station action bar into its local card. Never clear the vanilla overlay. */
@Mixin(Gui.class)
public abstract class StationMessageMixin {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void immersiveapotheosis$stationNotice(Component message, boolean animate, CallbackInfo ci) {
        if (message.getContents() instanceof TranslatableContents t
                && (t.getKey().startsWith("station.immersive_apotheosis.reason.")
                || t.getKey().startsWith("station.immersive_apotheosis.guide."))
                && StationHud.notice(message)) ci.cancel();
    }
}
