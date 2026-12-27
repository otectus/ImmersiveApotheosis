package com.otectus.immersiveapotheosis.mixin;

import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/**
 * Typed mutable accessor for {@link SalvagingRecipe#outputs} so Binding Leather conversion preserves
 * recipe subclasses, priority, IDs, and NBT without calling {@code RecipeManager#replaceRecipes} (§4.1 / D12).
 */
@Mixin(value = SalvagingRecipe.class, remap = false)
public interface SalvageOutputsAccessor {
    @Accessor("outputs")
    List<SalvagingRecipe.OutputData> immersiveapotheosis$getRawOutputs();

    @Accessor("outputs")
    @Mutable
    void immersiveapotheosis$setOutputs(List<SalvagingRecipe.OutputData> outputs);
}
