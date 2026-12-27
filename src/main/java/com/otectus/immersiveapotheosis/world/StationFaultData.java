package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Per-dimension saved evidence archive for quarantined station records whose host block was unavoidably destroyed.
 * Never acts as a second live inventory or spawns competing drops.
 */
public final class StationFaultData extends SavedData {
    public static final String DATA_KEY = "immersive_apotheosis_faults";
    private static final int MAX_ENTRIES = 256;

    public static final SavedData.Factory<StationFaultData> FACTORY =
            new SavedData.Factory<>(StationFaultData::new, StationFaultData::load);

    public record Entry(UUID txId, BlockPos pos, String kind, CompoundTag raw, String reason, long gameTime) {
        public Entry {
            pos = pos.immutable();
            raw = raw == null ? new CompoundTag() : raw.copy();
            reason = reason == null ? "fault" : reason;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public static StationFaultData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_KEY);
    }

    public static StationFaultData load(CompoundTag tag, HolderLookup.Provider registries) {
        return load(tag);
    }

    public static StationFaultData load(CompoundTag tag) {
        StationFaultData data = new StationFaultData();
        if (tag.contains("Entries", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Entries", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                UUID txId = e.hasUUID("TxId") ? e.getUUID("TxId") : new UUID(0L, 0L);
                BlockPos pos = BlockPos.of(e.getLong("Pos"));
                String kind = e.getString("Kind");
                CompoundTag raw = e.getCompound("Raw");
                String reason = e.getString("Reason");
                long time = e.getLong("GameTime");
                data.entries.add(new Entry(txId, pos, kind, raw, reason, time));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag ct = new CompoundTag();
            ct.putUUID("TxId", e.txId());
            ct.putLong("Pos", e.pos().asLong());
            ct.putString("Kind", e.kind());
            ct.put("Raw", e.raw().copy());
            ct.putString("Reason", e.reason());
            ct.putLong("GameTime", e.gameTime());
            list.add(ct);
        }
        tag.put("Entries", list);
        return tag;
    }

    public void recordFault(@Nullable UUID txId, BlockPos pos, StationKind kind, CompoundTag raw, String reason, long gameTime) {
        UUID id = txId != null ? txId : UUID.randomUUID();
        // Idempotent by transaction ID + position
        for (Entry existing : entries) {
            if (existing.txId().equals(id) && existing.pos().equals(pos)) return;
        }
        if (entries.size() >= MAX_ENTRIES) {
            entries.remove(0);
        }
        entries.add(new Entry(id, pos, kind.id, raw, reason, gameTime));
        setDirty();
    }

    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }
}
