package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.station.StationRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;

/**
 * Live-policy, non-modifiable {@link IItemHandler} wrapper interposed on Apotheosis's native station BEs.
 * Evaluates host identity, active mode, busy bit, ownership, protection expiry, and extraction policy on EVERY call
 * (including cached handlers and simulations), and never exposes live internal stacks (§2.3).
 */
public final class StationItemHandler implements IItemHandler {
    private final BlockEntity tile;
    private final IItemHandler delegate;

    public StationItemHandler(BlockEntity tile, IItemHandler delegate) {
        this.tile = tile;
        this.delegate = delegate;
    }

    private StationKind liveKind() {
        if (tile.isRemoved() || tile.getLevel() == null || tile.getLevel().isClientSide) return null;
        return StationHosts.kindOf(tile.getBlockState());
    }

    private boolean isDelegateNativeFallbackAllowed(StationKind kind, ServerLevel level) {
        if (StationTransaction.isBusy(level.dimension(), tile.getBlockPos())) return false;
        return StationRules.isNativeFallbackDrained(level, tile.getBlockPos(), kind);
    }

    private boolean isSalvageOutputExtractionAllowed(StationKind kind, ServerLevel level, int slot) {
        if (kind != StationKind.SALVAGING) return false;
        if (slot < 1 || slot > 6) return false; // Virtual slot 0 is permanently inert!
        if (!ServerConfig.get(ServerConfig.ALLOW_OUTPUT_EXTRACTION)) return false;
        if (StationTransaction.isBusy(level.dimension(), tile.getBlockPos())) return false;
        var hostOpt = StationHosts.resolveExisting(level, tile.getBlockPos());
        if (hostOpt.isEmpty()) return false;
        StationHost host = hostOpt.get();
        StationRecord raw = host.readRecord();
        boolean live = ClaimManager.hasLiveSessionAt(level.dimension(), tile.getBlockPos(), raw.incarnation());
        if (live) return false;
        StationRecord record = StationRecovery.settleIfOrphaned(host, false);
        if (record.isQuarantined() || record.isLockedForWork() || record.phase() == StationRecord.Phase.ARMING) {
            return false;
        }
        // Only unlocked settled OUTPUT (or untouched legacy OUTPUT) with no active owner protection may extract.
        if (record.phase() != StationRecord.Phase.OUTPUT && record.phase() != StationRecord.Phase.EMPTY) {
            return false;
        }
        if (record.owner() != null) {
            if (record.ownerUntil() == 0L || level.getGameTime() < record.ownerUntil()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int getSlots() {
        return delegate.getSlots();
    }

    @Override
    public @NotNull ItemStack getStackInSlot(int slot) {
        StationKind kind = liveKind();
        if (kind == null || !(tile.getLevel() instanceof ServerLevel level)) return ItemStack.EMPTY;
        if (kind == StationKind.SALVAGING && slot == 0) return ItemStack.EMPTY;
        if (isDelegateNativeFallbackAllowed(kind, level)) {
            return delegate.getStackInSlot(slot).copy();
        }
        if (isSalvageOutputExtractionAllowed(kind, level, slot)) {
            return delegate.getStackInSlot(slot).copy();
        }
        return ItemStack.EMPTY;
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        StationKind kind = liveKind();
        if (kind == null || !(tile.getLevel() instanceof ServerLevel level)) return stack;
        if (isDelegateNativeFallbackAllowed(kind, level)) {
            ItemStack remainder = delegate.insertItem(slot, stack.copy(), simulate);
            if (!simulate) tile.setChanged();
            return remainder;
        }
        // Active hands-on hosts NEVER accept automated insertion (including salvage virtual slot 0).
        return stack;
    }

    @Override
    public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) return ItemStack.EMPTY;
        StationKind kind = liveKind();
        if (kind == null || !(tile.getLevel() instanceof ServerLevel level)) return ItemStack.EMPTY;
        if (isDelegateNativeFallbackAllowed(kind, level)) {
            ItemStack out = delegate.extractItem(slot, amount, simulate);
            if (!simulate && !out.isEmpty()) tile.setChanged();
            return out;
        }
        if (isSalvageOutputExtractionAllowed(kind, level, slot)) {
            ItemStack out = delegate.extractItem(slot, amount, simulate);
            if (!simulate && !out.isEmpty()) {
                tile.setChanged();
                // Update record phase/index if salvage output just drained completely.
                StationHosts.resolveExisting(level, tile.getBlockPos()).ifPresent(host -> {
                    StationRecord rec = host.readRecord();
                    if (!host.hasAnyNativeItems() && rec.roles().isEmpty() && host.hasPersistedRecord()) {
                        host.clearRecord();
                        StationIndex.markEmpty(level.dimension(), host.pos());
                    }
                });
            }
            return out;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        return delegate.getSlotLimit(slot);
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        StationKind kind = liveKind();
        if (kind == null || !(tile.getLevel() instanceof ServerLevel level)) return false;
        if (isDelegateNativeFallbackAllowed(kind, level)) {
            return delegate.isItemValid(slot, stack);
        }
        return false;
    }
}
