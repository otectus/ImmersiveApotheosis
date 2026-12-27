package com.otectus.immersiveapotheosis.client.compat.jei;

import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Immutable page descriptor for the optional JEI hands-on station guide tab (§4.3). */
public record StationGuidePage(
        StationKind kind,
        boolean sigilsSubpage,
        Component title,
        ItemStack catalyst,
        List<ItemStack> inputs,
        List<Component> steps,
        Component limitation
) {
    public StationGuidePage {
        inputs = List.copyOf(inputs);
        steps = List.copyOf(steps);
    }
}
