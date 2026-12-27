package com.otectus.immersiveapotheosis.client.compat.jei;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.StationHints;
import com.otectus.immersiveapotheosis.client.StationInput;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Separate optional JEI discovery category {@code immersive_apotheosis:station_work} (§4.3).
 * Preserves all upstream Apotheosis JEI categories, registers NO transfer handler, and never predicts random stats.
 */
public final class StationGuideCategory implements IRecipeCategory<StationGuidePage> {
    public static final RecipeType<StationGuidePage> TYPE =
            RecipeType.create(ImmersiveApotheosis.MOD_ID, "station_work", StationGuidePage.class);

    private static final int WIDTH = 166;
    private static final int HEIGHT = 156;

    private final IDrawable background;
    private final IDrawable icon;

    public StationGuideCategory(IGuiHelper guiHelper) {
        this.background = guiHelper.createBlankDrawable(WIDTH, HEIGHT);
        this.icon = guiHelper.createDrawableItemStack(new ItemStack(Adventure.Blocks.REFORGING_TABLE.get()));
    }

    @Override
    public RecipeType<StationGuidePage> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("station.immersive_apotheosis.guide.title");
    }

    @Override
    public IDrawable getBackground() {
        return background;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, StationGuidePage page, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.CATALYST, 6, 4)
                .setStandardSlotBackground()
                .addItemStack(page.catalyst());

        int x = 32;
        for (int i = 0; i < page.inputs().size() && i < 6; i++) {
            builder.addSlot(RecipeIngredientRole.INPUT, x + i * 20, 4)
                    .setStandardSlotBackground()
                    .addItemStack(page.inputs().get(i));
        }
    }

    @Override
    public void draw(StationGuidePage page, IRecipeSlotsView slotsView, GuiGraphics gfx, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        gfx.drawString(font, page.title(), 6, 26, 0xFF3A2C1A, false);

        int y = 39;
        for (Component step : page.steps()) {
            List<FormattedCharSequence> lines = font.split(step, WIDTH - 12);
            for (FormattedCharSequence seq : lines) {
                if (y > HEIGHT - 28) break;
                gfx.drawString(font, seq, 6, y, 0xFF282828, false);
                y += 9;
            }
            y += 2;
        }

        gfx.drawWordWrap(font, page.limitation(), 6, HEIGHT-26, WIDTH-12, 0x555555);
    }
}
