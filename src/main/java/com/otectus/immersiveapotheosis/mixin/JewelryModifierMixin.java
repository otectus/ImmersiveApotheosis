package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.category.JewelryCategories;
import dev.shadowsoffire.apotheosis.AdventureEvents;
import dev.shadowsoffire.apothic_attributes.modifiers.StackAttributeModifiersEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Scopes Apotheosis's own {@code AdventureEvents#affixModifiers} to skip Immersive Jewelry items
 * (whose proxy slot group is {@code ALObjects.EquipmentSlotGroups.LEGS}), so unrelated mods' stack
 * attribute modifiers remain untouched while {@code WornAffixes} / {@code ApotheosisJewelryEffect}
 * applies scaled, capped modifiers through Immersive Jewelry's worn slots (§4.1 / D13).
 */
@Mixin(value = AdventureEvents.class, remap = false)
public abstract class JewelryModifierMixin {

    @Inject(method = "affixModifiers", at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$skipJewelryProxySlot(StackAttributeModifiersEvent event, CallbackInfo ci) {
        if (JewelryCategories.formOf(event.getItemStack()) != null) {
            ci.cancel();
        }
    }
}
