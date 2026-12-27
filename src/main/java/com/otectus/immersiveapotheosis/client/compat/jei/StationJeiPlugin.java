package com.otectus.immersiveapotheosis.client.compat.jei;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.world.StationKind;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.socket.AddSocketsRecipe;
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
import net.minecraft.world.item.crafting.RecipeHolder;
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
                new ItemStack(Apoth.Blocks.SIMPLE_REFORGING_TABLE.value()),
                List.of(new ItemStack(Items.IRON_SWORD), new ItemStack(Apoth.Items.MYSTERIOUS_SCRAP_METAL.value()),
                        new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value()))));

        pages.add(page(StationKind.REFORGING, false,
                new ItemStack(Apoth.Blocks.REFORGING_TABLE.value()),
                List.of(new ItemStack(Items.DIAMOND_SWORD),
                        new ItemStack(Apoth.Items.LUMINOUS_CRYSTAL_SHARD.value()),
                        new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value()))));

        pages.add(page(StationKind.SALVAGING, false,
                new ItemStack(Apoth.Blocks.SALVAGING_TABLE.value()),
                List.of(new ItemStack(Apoth.Items.GEM.value()))));

        pages.add(page(StationKind.GEM_CUTTING, false,
                new ItemStack(Apoth.Blocks.GEM_CUTTING_TABLE.value()),
                List.of(new ItemStack(Apoth.Items.GEM.value()), new ItemStack(Apoth.Items.GEM.value()),
                        new ItemStack(Apoth.Items.GEM_DUST.value()),
                        new ItemStack(Apoth.Items.LUMINOUS_CRYSTAL_SHARD.value()))));

        pages.add(page(StationKind.AUGMENTING, false,
                new ItemStack(Apoth.Blocks.AUGMENTING_TABLE.value()),
                List.of(new ItemStack(Items.NETHERITE_SWORD), new ItemStack(Apoth.Items.SIGIL_OF_ENHANCEMENT.value()))));

        pages.add(page(StationKind.SOCKETING, false,
                new ItemStack(Blocks.SMITHING_TABLE),
                List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Apoth.Items.GEM.value()))));

        // Sigils & live pack AddSocketsRecipe subpage on Smithing Table (§4.3).
        List<ItemStack> sigilInputs = new ArrayList<>();
        sigilInputs.add(new ItemStack(Apoth.Items.SIGIL_OF_SOCKETING.value()));
        sigilInputs.add(new ItemStack(Apoth.Items.SIGIL_OF_WITHDRAWAL.value()));
        sigilInputs.add(new ItemStack(Apoth.Items.SIGIL_OF_UNNAMING.value()));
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
                new ItemStack(Apoth.Blocks.SIMPLE_REFORGING_TABLE.value()),
                new ItemStack(Apoth.Blocks.REFORGING_TABLE.value()),
                new ItemStack(Apoth.Blocks.SALVAGING_TABLE.value()),
                new ItemStack(Apoth.Blocks.GEM_CUTTING_TABLE.value()),
                new ItemStack(Apoth.Blocks.AUGMENTING_TABLE.value()),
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
        for (RecipeHolder<SmithingRecipe> holder : mc.level.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            if (holder.value() instanceof AddSocketsRecipe add) {
                for (ItemStack s : add.getInput().getItems()) {
                    if (!s.isEmpty()) found.add(s.copy());
                }
            }
        }
        return List.copyOf(found);
    }
}
