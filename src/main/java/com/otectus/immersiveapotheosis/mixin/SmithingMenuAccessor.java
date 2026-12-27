package com.otectus.immersiveapotheosis.mixin;

import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.crafting.SmithingRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SmithingMenu.class)
public interface SmithingMenuAccessor {
    @Accessor("selectedRecipe")
    SmithingRecipe immersiveapotheosis$selectedRecipe();

    @Accessor("selectedRecipe")
    void immersiveapotheosis$setSelectedRecipe(SmithingRecipe recipe);
}
