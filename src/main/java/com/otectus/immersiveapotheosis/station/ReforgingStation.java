package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingRecipe;
import dev.shadowsoffire.apotheosis.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Hands-on adapter shared by Simple Reforging Table and Reforging Table (§3.1 & §3.2).
 */
public final class ReforgingStation implements StationAdapter {
    public static final ReforgingStation SIMPLE = new ReforgingStation(StationKind.SIMPLE_REFORGING);
    public static final ReforgingStation FULL = new ReforgingStation(StationKind.REFORGING);

    private final StationKind kind;

    private ReforgingStation(StationKind kind) {
        this.kind = kind;
    }

    @Override
    public StationKind kind() {
        return kind;
    }

    @Override
    public DepositPlan planDeposit(StationHost host, StationRecord record, ServerPlayer player,
                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        if (record.hasOutputTray()) return DepositPlan.rejected(StationReason.TRAY_FULL);
        if (held.isEmpty()) return DepositPlan.rejected(StationReason.EMPTY_HAND);
        if (!(host.blockEntity() instanceof ReforgingTableTile tile)) {
            return DepositPlan.rejected(StationReason.INCOMPATIBLE);
        }

        return switch (role) {
            case TARGET -> {
                if (record.findRole(StationRecord.Role.TARGET, 0).isPresent()) {
                    yield DepositPlan.rejected(StationReason.ROLE_FULL);
                }
                if (LootCategory.forItem(held).isNone()) {
                    yield DepositPlan.rejected(StationReason.INVALID_BASE);
                }
                yield DepositPlan.toRole(StationRecord.Role.TARGET, 0, 1);
            }
            case MATERIAL -> {
                DynamicHolder<LootRarity> matHolder = RarityRegistry.getMaterialRarity(held.getItem());
                if (matHolder == null || !matHolder.isBound()) {
                    yield DepositPlan.rejected(StationReason.INVALID_MATERIAL);
                }
                try {
                    if (tile.getRecipeFor(matHolder.get()) == null) {
                        // Distinguish table-tier cap (recipe exists for another table) from truly absent recipe.
                        boolean existsOnAnyTable = false;
                        for (RecipeHolder<ReforgingRecipe> rh : host.level().getRecipeManager().getAllRecipesFor(Apoth.RecipeTypes.REFORGING)) {
                            if (rh.value().rarity().equals(matHolder)) {
                                existsOnAnyTable = true;
                                break;
                            }
                        }
                        yield DepositPlan.rejected(existsOnAnyTable ? StationReason.CAP : StationReason.NO_RECIPE);
                    }
                } catch (RuntimeException e) {
                    yield DepositPlan.rejected(StationReason.DISABLED);
                }
                yield planNativeStackable(host, 0, held, depositAll);
            }
            case REBIRTH -> {
                if (!held.is(Apoth.Items.SIGIL_OF_REBIRTH.value())) {
                    yield DepositPlan.rejected(StationReason.WRONG_ITEM);
                }
                yield planNativeStackable(host, 1, held, depositAll);
            }
            default -> DepositPlan.rejected(StationReason.WRONG_ITEM);
        };
    }

    private static DepositPlan planNativeStackable(StationHost host, int slot, ItemStack held, boolean depositAll) {
        ItemStack existing = host.getNativeCopy(slot);
        if (!existing.isEmpty() && !StationInventory.sameItemAndData(existing, held)) {
            return DepositPlan.rejected(StationReason.ROLE_FULL);
        }
        int max = Math.max(1, held.getMaxStackSize());
        int room = max - existing.getCount();
        if (room <= 0) return DepositPlan.rejected(StationReason.ROLE_FULL);
        int move = depositAll ? Math.min(room, held.getCount()) : 1;
        return DepositPlan.toNative(slot, move);
    }

    @Override
    public Quote inspect(StationHost host, StationRecord record, ServerPlayer player, long ruleEpoch) {
        return ReforgeQuote.inspect(host, record, player, ruleEpoch).quote();
    }

    @Override
    public BindResult bind(StationTransaction.Context txCtx, ServerPlayer player, Quote expectedQuote,
                           UUID txId, boolean bypass, long ruleEpoch) {
        return ReforgeExecution.bind(txCtx, player, expectedQuote, txId, bypass, ruleEpoch);
    }

    @Override
    public SettleResult finish(StationTransaction.Context txCtx, @Nullable ServerPlayer player,
                               WorkResult workResult, @Nullable Object transientContext) {
        return ReforgeExecution.finish(txCtx, player, workResult);
    }
}
