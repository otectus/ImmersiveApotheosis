package com.otectus.immersiveapotheosis.world;

import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Short-lived server handle bound to one resolved station block entity.
 * Never persisted across ticks or stored in saved data.
 */
public final class StationHost {
    private final StationKind kind;
    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockState state;
    private final BlockEntity be;
    @Nullable private final InternalItemHandler nativeHandler;

    public StationHost(StationKind kind, ServerLevel level, BlockPos pos, BlockState state,
                       BlockEntity be, @Nullable InternalItemHandler nativeHandler) {
        this.kind = kind;
        this.level = level;
        this.pos = pos.immutable();
        this.state = state;
        this.be = be;
        this.nativeHandler = nativeHandler;
    }

    public StationKind kind() { return kind; }
    public ServerLevel level() { return level; }
    public BlockPos pos() { return pos; }
    public BlockState state() { return state; }
    public BlockEntity blockEntity() { return be; }
    @Nullable public InternalItemHandler nativeHandler() { return nativeHandler; }

    public int nativeSlotCount() {
        return nativeHandler == null ? 0 : nativeHandler.getSlots();
    }

    public ItemStack getNativeCopy(int slot) {
        if (nativeHandler == null || slot < 0 || slot >= nativeHandler.getSlots()) return ItemStack.EMPTY;
        return nativeHandler.getStackInSlot(slot).copy();
    }

    public List<ItemStack> copyNativeSlots() {
        int count = nativeSlotCount();
        List<ItemStack> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) out.add(getNativeCopy(i));
        return out;
    }

    public void setNative(int slot, ItemStack stack) {
        if (nativeHandler == null || slot < 0 || slot >= nativeHandler.getSlots()) {
            throw new IllegalArgumentException("Invalid native slot " + slot + " for " + kind);
        }
        nativeHandler.setStackInSlot(slot, stack == null ? ItemStack.EMPTY : stack.copy());
        markDirty();
    }

    public boolean hasAnyNativeItems() {
        for (int i = 0; i < nativeSlotCount(); i++) {
            if (!nativeHandler.getStackInSlot(i).isEmpty()) return true;
        }
        return false;
    }

    public boolean hasPersistedRecord() {
        return be.getPersistentData().contains(StationRecord.NBT_KEY);
    }

    public StationRecord readRecord() {
        CompoundTag data = be.getPersistentData();
        if (!data.contains(StationRecord.NBT_KEY)) {
            return deriveUntouchedLegacyRecord();
        }
        CompoundTag raw = data.getCompound(StationRecord.NBT_KEY);
        return StationCodec.load(raw, kind, level.getGameTime(), level.registryAccess());
    }

    private StationRecord deriveUntouchedLegacyRecord() {
        byte facing = defaultFacing();
        StationRecord empty = StationRecord.empty(kind, facing);
        if (!hasAnyNativeItems()) return empty;
        StationRecord.Phase derived = (kind == StationKind.SALVAGING)
                ? StationRecord.Phase.OUTPUT
                : StationRecord.Phase.STAGED;
        return empty.toBuilder().phase(derived).build();
    }

    public byte defaultFacing() {
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction d = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            return directionToFacingByte(d);
        }
        return 2; // South default
    }

    public static byte directionToFacingByte(Direction dir) {
        return switch (dir) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 2;
        };
    }

    public static Direction facingByteToDirection(byte facing) {
        return switch (facing & 3) {
            case 0 -> Direction.NORTH;
            case 1 -> Direction.EAST;
            case 2 -> Direction.SOUTH;
            case 3 -> Direction.WEST;
            default -> Direction.SOUTH;
        };
    }

    public boolean writeRecord(StationRecord record) {
        CompoundTag encoded = StationCodec.save(record, level.registryAccess());
        if (StationCodec.estimateSizeBytes(encoded) > StationRecord.MAX_RECORD_BYTES) {
            return false;
        }
        be.getPersistentData().put(StationRecord.NBT_KEY, encoded);
        markDirty();
        return true;
    }

    public void clearRecord() {
        be.getPersistentData().remove(StationRecord.NBT_KEY);
        markDirty();
    }

    public void markDirty() {
        be.setChanged();
    }

    public boolean isValidPhysical() {
        return !be.isRemoved() && be.getLevel() == level && be.getBlockPos().equals(pos)
                && StationHosts.kindOf(level.getBlockState(pos)) == kind;
    }

    public boolean isBusy() {
        return StationTransaction.isBusy(level.dimension(), pos);
    }
}
