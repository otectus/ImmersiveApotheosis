package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * No-tick BlockEntity attached to Gem Cutting Table and vanilla Smithing Table.
 * Persists station data strictly in ForgeData under {@link StationRecord#NBT_KEY}, exposes no item capability,
 * and never leaks private station state into update tags or creative pick-block items.
 */
public class StationBlockEntity extends BlockEntity {

    public StationBlockEntity(BlockPos pos, BlockState state) {
        super(StationBlockEntities.STATION.get(), pos, state);
    }

    @Override
    public CompoundTag getUpdateTag() {
        return new CompoundTag();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return null;
    }

    @Override
    public void saveToItem(ItemStack stack) {
        super.saveToItem(stack);
        stripStationFromItem(stack);
    }

    /** Strips private station records from any BlockEntityTag copied onto an item (e.g. creative Ctrl+PickBlock). */
    public static void stripStationFromItem(ItemStack stack) {
        CompoundTag root = stack.getTag();
        if (root == null || !root.contains("BlockEntityTag", CompoundTag.TAG_COMPOUND)) return;
        CompoundTag beTag = root.getCompound("BlockEntityTag");
        if (!beTag.contains("ForgeData", CompoundTag.TAG_COMPOUND)) return;
        CompoundTag forgeData = beTag.getCompound("ForgeData");
        if (!forgeData.contains(StationRecord.NBT_KEY)) return;
        forgeData.remove(StationRecord.NBT_KEY);
        if (forgeData.isEmpty()) beTag.remove("ForgeData");
        if (beTag.size() == 1 && beTag.contains("id")) {
            root.remove("BlockEntityTag");
            if (root.isEmpty()) stack.setTag(null);
        }
    }
}
