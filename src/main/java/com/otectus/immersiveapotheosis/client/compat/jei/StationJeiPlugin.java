package com.otectus.immersiveapotheosis.client.compat.jei;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.world.StationKind;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.socket.AddSocketsRecipe;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Optional client-only JEI discovery plugin (§4.3).
 * Isolated under {@code client/compat/jei/}; never loaded on dedicated servers or when JEI is absent.
 * Registers NO recipe transfer handler and leaves all upstream Apotheosis JEI categories untouched.
 */
@JeiPlugin
public final class StationJeiPlugin implements IModPlugin {
    private static final ResourceLocation UID = ImmersiveApotheosis.id("jei_plugin");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if (!ImmersiveApotheosis.adventureEnabled()) return;
        registration.addRecipeCategories(new StationGuideCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        if (!ImmersiveApotheosis.adventureEnabled()) return;

        List<StationGuidePage> pages = new ArrayList<>();
        pages.add(page(StationKind.SIMPLE_REFORGING, false,
                new ItemStack(Adventure.Blocks.SIMPLE_REFORGING_TABLE.get()),
                List.of(new ItemStack(Items.IRON_SWORD), new ItemStack(Adventure.Items.COMMON_MATERIAL.get()),
                        new ItemStack(Adventure.Items.SIGIL_OF_REBIRTH.get()))));

        pages.add(page(StationKind.REFORGING, false,
                new ItemStack(Adventure.Blocks.REFORGING_TABLE.get()),
                List.of(new ItemStack(Items.DIAMOND_SWORD),
                        new ItemStack(Adventure.Items.RARE_MATERIAL.get()),
                        new ItemStack(Adventure.Items.SIGIL_OF_REBIRTH.get()))));

        pages.add(page(StationKind.SALVAGING, false,
                new ItemStack(Adventure.Blocks.SALVAGING_TABLE.get()),
                List.of(new ItemStack(Adventure.Items.GEM.get()))));

        pages.add(page(StationKind.GEM_CUTTING, false,
                new ItemStack(Adventure.Blocks.GEM_CUTTING_TABLE.get()),
                List.of(new ItemStack(Adventure.Items.GEM.get()), new ItemStack(Adventure.Items.GEM.get()),
                        new ItemStack(Adventure.Items.GEM_DUST.get()),
                        new ItemStack(Adventure.Items.RARE_MATERIAL.get()))));

        pages.add(page(StationKind.AUGMENTING, false,
                new ItemStack(Adventure.Blocks.AUGMENTING_TABLE.get()),
                List.of(new ItemStack(Items.NETHERITE_SWORD), new ItemStack(Adventure.Items.SIGIL_OF_ENHANCEMENT.get()))));

        pages.add(page(StationKind.SOCKETING, false,
                new ItemStack(Blocks.SMITHING_TABLE),
                List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Adventure.Items.GEM.get()))));

        // Sigils & live pack AddSocketsRecipe subpage on Smithing Table (§4.3).
        List<ItemStack> sigilInputs = new ArrayList<>();
        sigilInputs.add(new ItemStack(Adventure.Items.SIGIL_OF_SOCKETING.get()));
        sigilInputs.add(new ItemStack(Adventure.Items.SIGIL_OF_WITHDRAWAL.get()));
        sigilInputs.add(new ItemStack(Adventure.Items.SIGIL_OF_UNNAMING.get()));
        for (ItemStack extra : liveAddSocketIngredients()) {
            if (sigilInputs.size() >= 6) break;
            boolean dup = sigilInputs.stream().anyMatch(s -> ItemStack.isSameItem(s, extra));
            if (!dup) sigilInputs.add(extra);
        }
        pages.add(new StationGuidePage(
                StationKind.SOCKETING, true,
                Component.translatable("station.immersive_apotheosis.guide.sigils"),
                new ItemStack(Blocks.SMITHING_TABLE),
                sigilInputs,
                List.of(
                        Component.translatable("station.immersive_apotheosis.guide.socketing.place"),
                        Component.translatable("station.immersive_apotheosis.guide.optional_recipe"),
                        Component.translatable("station.immersive_apotheosis.guide.no_transfer")
                ),
                Component.translatable("station.immersive_apotheosis.action.ordinary_smithing")));

        registration.addRecipes(StationGuideCategory.TYPE, pages);
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (!ImmersiveApotheosis.adventureEnabled()) return;
        registration.addRecipeCatalysts(StationGuideCategory.TYPE,
                new ItemStack(Adventure.Blocks.SIMPLE_REFORGING_TABLE.get()),
                new ItemStack(Adventure.Blocks.REFORGING_TABLE.get()),
                new ItemStack(Adventure.Blocks.SALVAGING_TABLE.get()),
                new ItemStack(Adventure.Blocks.GEM_CUTTING_TABLE.get()),
                new ItemStack(Adventure.Blocks.AUGMENTING_TABLE.get()),
                new ItemStack(Blocks.SMITHING_TABLE));
    }

    private static StationGuidePage page(StationKind kind, boolean sigils, ItemStack catalyst, List<ItemStack> inputs) {
        return new StationGuidePage(
                kind, sigils,
                Component.translatable(kind.translationKey()),
                catalyst,
                inputs,
                List.of(
                        Component.translatable("station.immersive_apotheosis.guide." + kind.id + ".place"),
                        Component.translatable("station.immersive_apotheosis.guide." + kind.id + ".work"),
                        Component.translatable("station.immersive_apotheosis.guide." + kind.id + ".collect")
                ),
                Component.translatable("station.immersive_apotheosis.guide.no_transfer"));
    }

    private static List<ItemStack> liveAddSocketIngredients() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        Set<ItemStack> found = new LinkedHashSet<>();
        for (SmithingRecipe recipe : mc.level.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            if (recipe instanceof AddSocketsRecipe add) {
                for (ItemStack s : add.getInput().getItems()) {
                    if (!s.isEmpty()) found.add(s.copy());
                }
            }
        }
        return List.copyOf(found);
    }
}
