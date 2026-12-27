package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.socket.AddSocketsRecipe;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.SocketedGems;
import dev.shadowsoffire.apotheosis.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.socket.gem.GemItem;
import dev.shadowsoffire.apotheosis.socket.gem.UnsocketedGem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure server-side inspection for hands-on Socketing and Sigils on {@code minecraft:smithing_table} (§3.6).
 * Evaluates only {@code matches} via {@link SmithingRoute#findWinningRecipe}; never invokes {@code assemble}.
 */
public final class SmithingPlan {

    public record Inspection(
            Quote quote,
            @Nullable RecipeHolder<SmithingRecipe> recipeHolder,
            @Nullable StationRecord.Op op,
            int socketsBefore,
            int socketsAfter,
            int firstEmptySocket,
            int occupiedSockets
    ) {
        @Nullable
        public SmithingRecipe recipe() {
            return recipeHolder != null ? recipeHolder.value() : null;
        }

        @Nullable
        public ResourceLocation recipeId() {
            return recipeHolder != null ? recipeHolder.id() : null;
        }
    }

    public static Inspection inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        if (record.hasOutputTray()) {
            return unavailable(StationRecord.Op.SOCKET, StationReason.TRAY_FULL, ruleEpoch);
        }

        ItemStack base = record.findRole(StationRecord.Role.BASE, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        ItemStack addition = record.findRole(StationRecord.Role.ADDITION, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);

        if (base.isEmpty() && addition.isEmpty()) {
            return unavailable(StationRecord.Op.SOCKET, StationReason.NO_TARGET, ruleEpoch);
        }
        if (base.isEmpty()) {
            StationRecord.Op guessed = guessOpFromAddition(host, addition);
            return unavailable(guessed, StationReason.NO_TARGET, ruleEpoch);
        }
        if (addition.isEmpty()) {
            return unavailable(StationRecord.Op.SOCKET, StationReason.WRONG_ITEM, ruleEpoch);
        }

        Optional<SmithingRoute.Winner> winnerOpt = SmithingRoute.findWinningRecipe(host.level(), base, addition, player);
        if (winnerOpt.isEmpty()) {
            return diagnoseNoMatch(host, base, addition, ruleEpoch);
        }

        SmithingRoute.Winner winner = winnerOpt.get();
        if (!winner.covered()) {
            return unavailable(StationRecord.Op.SOCKET, StationReason.NO_RECIPE, ruleEpoch);
        }
        if (!winner.enabled() || winner.op() == null) {
            return unavailable(winner.op() != null ? winner.op() : StationRecord.Op.SOCKET, StationReason.DISABLED, ruleEpoch);
        }

        StationRecord.Op op = winner.op();
        SmithingRecipe recipe = winner.recipe();
        ResourceLocation recipeId = winner.recipeId();

        int socketsBefore = SocketHelper.getSockets(base);
        SocketedGems gems = SocketHelper.getGems(base);
        int occupied = (int) gems.stream().filter(g -> g.isValid() && !g.gemStack().isEmpty()).count();
        int firstEmpty = SocketHelper.hasEmptySockets(base) ? SocketHelper.getFirstEmptySocket(base) : -1;
        int socketsAfter = socketsBefore;

        // Operation-specific safety & no-op validation (§3.6).
        StationReason reject = null;
        if ((op == StationRecord.Op.SOCKET || op == StationRecord.Op.WITHDRAW)
                && SmithingRoute.hasHiddenOrMalformedGems(base)) {
            reject = StationReason.HIDDEN_GEMS;
        } else if (op == StationRecord.Op.SOCKET) {
            if (!SocketHelper.hasEmptySockets(base) || firstEmpty < 0) {
                reject = StationReason.NO_SOCKET;
            }
        } else if (op == StationRecord.Op.ADD) {
            AddSocketsRecipe addRecipe = (AddSocketsRecipe) recipe;
            int cap = Math.min(addRecipe.getMaxSockets(), SmithingRoute.effectiveJewelryCap(base));
            if (socketsBefore >= cap) {
                reject = StationReason.NO_GAIN;
            } else {
                socketsAfter = socketsBefore + 1;
            }
        } else if (op == StationRecord.Op.WITHDRAW) {
            if (base.getCount() != 1) {
                reject = StationReason.INVALID_BASE;
            } else if (occupied <= 0) {
                reject = StationReason.NO_GEMS;
            }
        } else if (op == StationRecord.Op.UNNAME) {
            var rarity = AffixHelper.getRarity(base);
            if (!SmithingRoute.hasNonBlankAffixName(base) || rarity == null || !rarity.isBound()) {
                reject = StationReason.NO_NAME;
            }
        }

        // Build owner-private structured Quote details (socket occupancy, recipe ID, effective counts).
        List<Quote.Detail> details = new ArrayList<>();
        details.add(new Quote.Detail(recipeId, socketsBefore, 0));
        if (op == StationRecord.Op.SOCKET && firstEmpty >= 0) {
            ResourceLocation addId = BuiltInRegistries.ITEM.getKey(addition.getItem());
            details.add(new Quote.Detail(addId, firstEmpty, 0));
        } else if (op == StationRecord.Op.WITHDRAW) {
            for (int i = 0; i < gems.size(); i++) {
                GemInstance gi = gems.get(i);
                if (gi.isValid() && gi.gem().isBound()) {
                    details.add(new Quote.Detail(gi.gem().getId(), i, 0));
                }
            }
        }

        int tier = op == StationRecord.Op.SOCKET ? StationRules.tier(addition) : StationRules.tier(base);
        ResourceLocation rarityId = resolveRarityId(op == StationRecord.Op.SOCKET ? addition : base);
        boolean ready = reject == null;
        StationReason reason = ready ? StationReason.OK : reject;

        // Encode firstEmpty non-negatively for bounded VarInt wire safety: 0 = none, 1..16 = 1-based slot index.
        int wireFirstEmpty = firstEmpty < 0 ? 0 : firstEmpty + 1;
        Quote.Entry entry = new Quote.Entry(
                0, recipeId, rarityId,
                0, 0, 0, 0, 0,
                ready, socketsAfter, occupied, wireFirstEmpty, socketsBefore, details);

        var reg = host.level().registryAccess();
        String fp = op.id + "|" + recipeId + "|" + socketsBefore + "|" + socketsAfter + "|" + firstEmpty + "|"
                + StationInventory.stackFingerprint(base, reg) + "|" + StationInventory.stackFingerprint(addition, reg);

        Quote quote = new Quote(UUID.randomUUID(), StationKind.SOCKETING, op,
                0, 1, 0, StationRecord.Mode.NONE, reason, ruleEpoch, tier, ready, false, fp, List.of(entry));

        return new Inspection(quote, winner.holder(), op, socketsBefore, socketsAfter, firstEmpty, occupied);
    }

    private static Inspection diagnoseNoMatch(StationHost host, ItemStack base, ItemStack addition, long ruleEpoch) {
        StationRecord.Op guessed = guessOpFromAddition(host, addition);
        if (addition.getItem() instanceof GemItem) {
            UnsocketedGem gi = UnsocketedGem.of(addition);
            if (!gi.isValid()) return unavailable(StationRecord.Op.SOCKET, StationReason.BAD_GEM, ruleEpoch);
            if (SmithingRoute.hasHiddenOrMalformedGems(base)) {
                return unavailable(StationRecord.Op.SOCKET, StationReason.HIDDEN_GEMS, ruleEpoch);
            }
            if (!SocketHelper.hasEmptySockets(base)) {
                return unavailable(StationRecord.Op.SOCKET, StationReason.NO_SOCKET, ruleEpoch);
            }
            return unavailable(StationRecord.Op.SOCKET, StationReason.INVALID_BASE, ruleEpoch);
        }
        if (addition.is(Apoth.Items.SIGIL_OF_WITHDRAWAL.value())) {
            if (SmithingRoute.hasHiddenOrMalformedGems(base)) {
                return unavailable(StationRecord.Op.WITHDRAW, StationReason.HIDDEN_GEMS, ruleEpoch);
            }
            return unavailable(StationRecord.Op.WITHDRAW, StationReason.NO_GEMS, ruleEpoch);
        }
        if (addition.is(Apoth.Items.SIGIL_OF_UNNAMING.value())) {
            return unavailable(StationRecord.Op.UNNAME, StationReason.NO_NAME, ruleEpoch);
        }
        for (RecipeHolder<SmithingRecipe> holder : host.level().getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            if (holder.value() instanceof AddSocketsRecipe add && add.getInput().test(addition)) {
                int sockets = SocketHelper.getSockets(base);
                if (sockets >= add.getMaxSockets()) {
                    return unavailable(StationRecord.Op.ADD, StationReason.NO_GAIN, ruleEpoch);
                }
                return unavailable(StationRecord.Op.ADD, StationReason.INVALID_BASE, ruleEpoch);
            }
        }
        return unavailable(guessed, StationReason.NO_RECIPE, ruleEpoch);
    }

    private static StationRecord.Op guessOpFromAddition(StationHost host, ItemStack addition) {
        if (addition.getItem() instanceof GemItem) return StationRecord.Op.SOCKET;
        if (addition.is(Apoth.Items.SIGIL_OF_WITHDRAWAL.value())) return StationRecord.Op.WITHDRAW;
        if (addition.is(Apoth.Items.SIGIL_OF_UNNAMING.value())) return StationRecord.Op.UNNAME;
        for (RecipeHolder<SmithingRecipe> holder : host.level().getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            if (holder.value() instanceof AddSocketsRecipe add && add.getInput().test(addition)) {
                return StationRecord.Op.ADD;
            }
        }
        return StationRecord.Op.SOCKET;
    }

    @Nullable
    private static ResourceLocation resolveRarityId(ItemStack stack) {
        if (stack.getItem() instanceof GemItem) {
            UnsocketedGem gi = UnsocketedGem.of(stack);
            return gi.isValid() ? CuttingPlan.purityId(gi.purity()) : null;
        }
        var r = AffixHelper.getRarity(stack);
        return r != null && r.isBound() ? r.getId() : null;
    }

    private static Inspection unavailable(StationRecord.Op op, StationReason reason, long ruleEpoch) {
        return new Inspection(
                Quote.unavailable(StationKind.SOCKETING, op, reason, ruleEpoch),
                null, op, 0, 0, -1, 0);
    }

    private SmithingPlan() {}
}
