package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge;
import com.otectus.immersiveapotheosis.category.JewelryCategories;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRouter;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.socket.AddSocketsRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketingRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.UnnamingRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.WithdrawalRecipe;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Isolated routing and first-match resolution for the shared {@code minecraft:smithing_table} (§3.6).
 * Preserves vanilla template/trim/upgrade smithing and third-party winning recipes without ever modifying
 * {@link net.minecraft.world.item.crafting.RecipeManager}.
 */
public final class SmithingRoute implements StationRouter.SmithingOptInPredicate {
    public static final SmithingRoute INSTANCE = new SmithingRoute();

    public record Winner(
            SmithingRecipe recipe,
            @Nullable StationRecord.Op op,
            boolean covered,
            boolean enabled
    ) {}

    private SmithingRoute() {}

    /** Maps a covered Apotheosis two-input smithing recipe to its station operation, or {@code null} for unrelated recipes. */
    @Nullable
    public static StationRecord.Op opForRecipe(@Nullable SmithingRecipe recipe) {
        if (recipe == null || !ImmersiveApotheosis.adventureEnabled()) return null;
        if (recipe instanceof SocketingRecipe) return StationRecord.Op.SOCKET;
        if (recipe instanceof AddSocketsRecipe) return StationRecord.Op.ADD;
        if (recipe instanceof WithdrawalRecipe) return StationRecord.Op.WITHDRAW;
        if (recipe instanceof UnnamingRecipe) return StationRecord.Op.UNNAME;
        return null;
    }

    public static boolean isOperationEnabled(@Nullable StationRecord.Op op) {
        return isOperationEnabled(null, op);
    }

    public static boolean isOperationEnabled(@Nullable Level level, @Nullable StationRecord.Op op) {
        if (op == null || !ImmersiveApotheosis.adventureEnabled()) return false;
        if (!RunicSkillsBridge.allowsHandsOnSocketing()) return false;
        return switch (op) {
            case SOCKET -> StationRules.handsOnSocketingEnabled(level);
            case ADD, WITHDRAW, UNNAME -> StationRules.sigilsHandsOnActive(level);
            default -> false;
        };
    }

    /**
     * True iff {@code winningRecipe} from vanilla {@code SmithingMenu#createResult} is a covered Apotheosis
     * two-input recipe whose hands-on mode is active. Suppresses it even if slot 0 holds a stray template
     * that the covered recipe ignored, while NEVER suppressing genuine template-based winners (§3.6).
     */
    public static boolean isSuppressedCoveredMenuWinner(@Nullable SmithingRecipe winningRecipe) {
        return isSuppressedCoveredMenuWinner(null, winningRecipe);
    }

    public static boolean isSuppressedCoveredMenuWinner(@Nullable Level level, @Nullable SmithingRecipe winningRecipe) {
        StationRecord.Op op = opForRecipe(winningRecipe);
        return op != null && isOperationEnabled(level, op);
    }

    // ------------------------------------------------------------------ Opt-in detection on idle smithing table

    @Override
    public boolean isOptInAddition(Level level, ItemStack stack) {
        if (stack.isEmpty() || !ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationRules.handsOnActive(level, StationKind.SOCKETING)) return false;

        if (StationRules.handsOnSocketingEnabled(level) && stack.getItem() instanceof GemItem) {
            return true;
        }
        if (StationRules.sigilsHandsOnActive(level)) {
            if (stack.is(Adventure.Items.SIGIL_OF_WITHDRAWAL.get())
                    || stack.is(Adventure.Items.SIGIL_OF_UNNAMING.get())) {
                return true;
            }
            for (SmithingRecipe recipe : level.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
                if (recipe instanceof AddSocketsRecipe add && add.getInput().test(stack)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean isOptInBase(Level level, ItemStack stack) {
        if (stack.isEmpty() || !ImmersiveApotheosis.adventureEnabled()) return false;
        if (!StationRules.handsOnActive(level, StationKind.SOCKETING)) return false;
        if (!LootCategory.forItem(stack).isNone()) return true;
        if (SocketHelper.getSockets(stack) > 0) return true;
        if (AffixHelper.hasAffixes(stack)) return true;
        return hasAffixName(stack);
    }

    // ------------------------------------------------------------------ Sorted first-match lookup (never getRecipeFor)

    /**
     * Builds a detached {@code SimpleContainer(3)} of {@code [EMPTY, base(1), addition(1)]} and returns the exact
     * first recipe from {@code RecipeManager.getRecipesFor(RecipeType.SMITHING, ...)}, matching {@code SmithingMenu#createResult}.
     * Never calls {@code assemble}.
     */
    public static Optional<Winner> findWinningRecipe(Level level, ItemStack base, ItemStack addition,
                                                     @Nullable ServerPlayer actor) {
        if (base.isEmpty() || addition.isEmpty() || !ImmersiveApotheosis.adventureEnabled()) {
            return Optional.empty();
        }
        SimpleContainer container = detachedInputs(base, addition);
        List<SmithingRecipe> matches;
        try (AutoCloseable ignored = RunicSkillsBridge.scope(actor)) {
            matches = level.getRecipeManager().getRecipesFor(RecipeType.SMITHING, container, level);
        } catch (Exception e) {
            ImmersiveApotheosis.LOGGER.warn("Smithing recipe match scope failed: {}", e.toString());
            return Optional.empty();
        }
        if (matches.isEmpty()) return Optional.empty();

        SmithingRecipe first = matches.get(0);
        StationRecord.Op op = opForRecipe(first);
        boolean covered = op != null;
        boolean enabled = covered && isOperationEnabled(level, op);
        return Optional.of(new Winner(first, op, covered, enabled));
    }

    public static SimpleContainer detachedInputs(ItemStack base, ItemStack addition) {
        SimpleContainer container = new SimpleContainer(3);
        container.setItem(0, ItemStack.EMPTY);
        ItemStack b = base.copy();
        b.setCount(1);
        ItemStack a = addition.copy();
        a.setCount(1);
        container.setItem(1, b);
        container.setItem(2, a);
        return container;
    }

    // ------------------------------------------------------------------ Safety & data integrity helpers (§3.6)

    /**
     * Detects malformed raw embedded gem NBT or stored non-empty gem entries exceeding the native valid
     * {@link SocketHelper#getGems} list (e.g. hidden behind a lowered socket cap or removed gem pack).
     */
    public static boolean hasHiddenOrMalformedGems(ItemStack base) {
        if (base.isEmpty()) return false;
        CompoundTag afx = base.getTagElement(SocketHelper.AFFIX_DATA);
        if (afx == null || !afx.contains(SocketHelper.GEMS)) return false;

        if (afx.getTagType(SocketHelper.GEMS) != Tag.TAG_LIST) {
            return true;
        }
        Tag raw = afx.get(SocketHelper.GEMS);
        if (!(raw instanceof ListTag rawList)) return true;
        if (!rawList.isEmpty() && rawList.getElementType() != Tag.TAG_COMPOUND) {
            return true;
        }

        int rawNonEmpty = 0;
        for (int i = 0; i < rawList.size(); i++) {
            Tag entry = rawList.get(i);
            if (!(entry instanceof CompoundTag ct)) return true;
            if (ct.isEmpty()) continue;
            ItemStack parsed = ItemStack.of(ct);
            if (!parsed.isEmpty()) {
                rawNonEmpty++;
            } else if (ct.contains("id")) {
                // Non-air/malformed item ID that failed to resolve to a real item stack.
                String id = ct.getString("id");
                if (!id.isEmpty() && !id.equals("minecraft:air")) {
                    return true;
                }
            }
        }

        int validCount = (int) SocketHelper.getGems(base).stream()
                .filter(g -> g.isValid() && !g.gemStack().isEmpty())
                .count();
        return rawNonEmpty > validCount;
    }

    public static int effectiveJewelryCap(ItemStack base) {
        if (JewelryCategories.formOf(base) != null && ServerConfig.get(ServerConfig.JEWELRY_ENABLED)) {
            return Math.max(0, ServerConfig.get(ServerConfig.JEWELRY_MAX_SOCKETS));
        }
        return Integer.MAX_VALUE;
    }

    public static boolean hasAffixName(ItemStack base) {
        if (base.isEmpty()) return false;
        CompoundTag afx = base.getTagElement(AffixHelper.AFFIX_DATA);
        return afx != null && afx.contains(AffixHelper.NAME, Tag.TAG_STRING);
    }

    /** Returns true if an affix name exists AND is not already blanked to UnnamingRecipe's empty placeholder. */
    public static boolean hasNonBlankAffixName(ItemStack base) {
        if (!hasAffixName(base)) return false;
        CompoundTag afx = base.getTagElement(AffixHelper.AFFIX_DATA);
        if (afx == null) return false;
        String raw = afx.getString(AffixHelper.NAME);
        if (raw.isEmpty()) return false;
        // UnnamingRecipe sets translate:"%2$s" with empty args ["",""].
        return !(raw.contains("\"%2$s\"") && raw.contains("\"with\":[\"\",\"\"]"));
    }
}
