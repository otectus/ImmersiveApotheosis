package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.category.JewelryCategories;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Leaves enabled Immersive Jewelry pieces owned by the active Jewelry bridge out of ApothicCurios's hook dispatch
 * (§4.1 / D13). Leaves unrelated curios and disabled/unowned pieces completely untouched. Optional target.
 */
@Pseudo
@Mixin(targets = "daripher.apothiccurios.ApothicCuriosMod", remap = false)
public abstract class ApothicCuriosMixin {

    @Inject(method = "getEquippedCurios", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void immersiveapotheosis$excludeJewelry(LivingEntity entity, CallbackInfoReturnable<List<ItemStack>> cir) {
        if (!BridgeBootstrap.active("immersive_jewelry")) return;
        List<ItemStack> curios = cir.getReturnValue();
        if (curios == null || curios.isEmpty()) return;
        boolean anyOwned = false;
        for (ItemStack s : curios) {
            JewelryCategories.Form form = JewelryCategories.formOf(s);
            if (form != null && form.enabled()) {
                anyOwned = true;
                break;
            }
        }
        if (!anyOwned) return;
        cir.setReturnValue(curios.stream().filter(s -> {
            JewelryCategories.Form form = JewelryCategories.formOf(s);
            return form == null || !form.enabled();
        }).toList());
    }
}
