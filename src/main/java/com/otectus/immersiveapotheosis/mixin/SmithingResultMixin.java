package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.station.SmithingRoute;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Closes the alternate vanilla {@link SmithingMenu} path for covered Apotheosis two-input recipes BEFORE
 * {@link SmithingRecipe#assemble} runs (§3.6 step 4).
 * Leaves ordinary vanilla upgrades, armor trims, Apotheosis Malice/Supremacy, and third-party winning recipes completely untouched.
 */
@Mixin(SmithingMenu.class)
public abstract class SmithingResultMixin extends ItemCombinerMenu {
    @Shadow @Final private Level level;
    @Shadow @Nullable private RecipeHolder<SmithingRecipe> selectedRecipe;

    @Unique private long immersiveapotheosis$lastHintTick = Long.MIN_VALUE;

    protected SmithingResultMixin(@Nullable MenuType<?> type, int id, Inventory inv, ContainerLevelAccess access) {
        super(type, id, inv, access);
    }

    @Inject(
            method = "createResult",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/crafting/SmithingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"
            ),
            cancellable = true,
            locals = LocalCapture.CAPTURE_FAILHARD
    )
    private void immersiveapotheosis$suppressCoveredWinner(CallbackInfo ci,
                                                           SmithingRecipeInput input,
                                                           List<RecipeHolder<SmithingRecipe>> list,
                                                           RecipeHolder<SmithingRecipe> recipeHolder) {
        if (recipeHolder == null || !SmithingRoute.isSuppressedCoveredMenuWinner(this.level, recipeHolder.value())) return;

        this.selectedRecipe = null;
        this.resultSlots.setRecipeUsed(null);
        this.resultSlots.setItem(0, ItemStack.EMPTY);

        if (!this.level.isClientSide && this.player instanceof ServerPlayer sp) {
            long now = this.level.getGameTime();
            if (now - this.immersiveapotheosis$lastHintTick >= 10L) {
                this.immersiveapotheosis$lastHintTick = now;
                boolean hasTemplate = !this.inputSlots.getItem(0).isEmpty();
                String key = hasTemplate
                        ? "station.immersive_apotheosis.guide.socketing.remove_template"
                        : "station.immersive_apotheosis.guide.socketing.place";
                sp.displayClientMessage(Component.translatable(key), true);
            }
        }
        ci.cancel();
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void immersiveapotheosis$guardStaleCoveredPickup(Player player, boolean present, CallbackInfoReturnable<Boolean> cir) {
        if (this.selectedRecipe != null && SmithingRoute.isSuppressedCoveredMenuWinner(this.level, this.selectedRecipe.value())) {
            this.selectedRecipe = null;
            this.resultSlots.setRecipeUsed(null);
            this.resultSlots.setItem(0, ItemStack.EMPTY);
            cir.setReturnValue(false);
        }
    }
}
