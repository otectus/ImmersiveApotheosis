package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.station.SmithingRoute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * Narrowly guards stale covered results during shift-click quick-move on {@link SmithingMenu} ONLY (§3.6 step 4).
 * Never interferes with AnvilMenu, ordinary template smithing, or non-result slots.
 */
@Mixin(ItemCombinerMenu.class)
public abstract class SmithingQuickMoveMixin extends AbstractContainerMenu {
    @Shadow @Final protected ResultContainer resultSlots;

    @Shadow public abstract int getResultSlot();

    protected SmithingQuickMoveMixin(@Nullable MenuType<?> type, int id) {
        super(type, id);
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void immersiveapotheosis$guardStaleCoveredQuickMove(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (!((Object) this instanceof SmithingMenu smithing)) return;
        if (index != this.getResultSlot()) return;

        RecipeHolder<SmithingRecipe> selected = ((SmithingMenuAccessor) smithing).immersiveapotheosis$selectedRecipe();
        if (selected != null && SmithingRoute.isSuppressedCoveredMenuWinner(player != null ? player.level() : null, selected.value())) {
            ((SmithingMenuAccessor) smithing).immersiveapotheosis$setSelectedRecipe(null);
            this.resultSlots.setRecipeUsed(null);
            this.resultSlots.setItem(0, ItemStack.EMPTY);
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }
}
