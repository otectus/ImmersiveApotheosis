package com.otectus.immersiveapotheosis.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.otectus.immersiveapotheosis.client.StationCache;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTileRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses Apotheosis's floating star-cube while our hands-on scene owns an occupied augmenting table (§2.1). */
@Mixin(value = AugmentingTableTileRenderer.class, remap = false)
public abstract class AugmentRenderMixin {

    @Inject(method = "render(Ldev/shadowsoffire/apotheosis/adventure/affix/augmenting/AugmentingTableTile;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$suppressCube(AugmentingTableTile tile, float partialTicks, PoseStack pose,
                                                  MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (tile.getLevel() != null && StationCache.isSuppressingNativeArt(tile.getLevel(), tile.getBlockPos())) {
            ci.cancel();
        }
    }
}
