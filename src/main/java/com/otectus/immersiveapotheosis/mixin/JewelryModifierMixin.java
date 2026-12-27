package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.category.JewelryCategories;
import dev.shadowsoffire.apotheosis.adventure.AdventureEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Scopes Apotheosis's own {@code AdventureEvents#affixModifiers} to skip the unused {@link EquipmentSlot#LEGS}
 * proxy slot for Immersive Jewelry pieces, replacing the blanket {@code event.clearModifiers()} in
 * {@code JewelryRules} so unrelated mods' LEGS modifiers remain intact (§4.1 / D13).
 */
@Mixin(value = AdventureEvents.class, remap = false)
public abstract class JewelryModifierMixin {

    @Inject(method = "affixModifiers", at = @At("HEAD"), cancellable = true, remap = false)
    private void immersiveapotheosis$skipJewelryProxySlot(ItemAttributeModifierEvent event, CallbackInfo ci) {
        if (event.getSlotType() == EquipmentSlot.LEGS && JewelryCategories.formOf(event.getItemStack()) != null) {
            ci.cancel();
        }
    }
}
