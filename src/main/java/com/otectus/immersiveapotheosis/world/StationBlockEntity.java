package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * No-tick BlockEntity attached to Gem Cutting Table and vanilla Smithing Table.
 * Persists station data strictly in NeoForgeData under {@link StationRecord#NBT_KEY}, exposes no item capability,
 * and never leaks private station state into update tags or creative pick-block items.
 */
public class StationBlockEntity extends BlockEntity {

    public StationBlockEntity(BlockPos pos, BlockState state) {
        super(StationBlockEntities.STATION.get(), pos, state);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return new CompoundTag();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return null;
    }

    @Override
    public void saveToItem(ItemStack stack, HolderLookup.Provider registries) {
        super.saveToItem(stack, registries);
        stripStationFromItem(stack);
    }

    /** Strips private station records from any BlockEntityData component copied onto an item (e.g. creative Ctrl+PickBlock). */
    public static void stripStationFromItem(ItemStack stack) {
        CustomData custom = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (custom == null) return;
        CompoundTag beTag = custom.copyTag();
        boolean changed = false;
        for (String dataKey : new String[] { "NeoForgeData", "ForgeData" }) {
            if (beTag.contains(dataKey, CompoundTag.TAG_COMPOUND)) {
                CompoundTag persistent = beTag.getCompound(dataKey);
                if (persistent.contains(StationRecord.NBT_KEY)) {
                    persistent.remove(StationRecord.NBT_KEY);
                    changed = true;
                    if (persistent.isEmpty()) {
                        beTag.remove(dataKey);
                    }
                }
            }
        }
        if (!changed) return;
        if (beTag.isEmpty() || (beTag.size() == 1 && beTag.contains("id"))) {
            stack.remove(DataComponents.BLOCK_ENTITY_DATA);
        } else {
            stack.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(beTag));
        }
    }
}
