package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Exact registry-object host resolution for all six station kinds.
 * Never matches by namespace, superclass, or substring, and never overwrites a foreign BE or pending NBT.
 */
public final class StationHosts {
    public static final String PROP_GEM_CUTTING_RETROFIT = "immersive_apotheosis.retrofit.gem_cutting";
    public static final String PROP_SMITHING_RETROFIT = "immersive_apotheosis.retrofit.smithing";

    @Nullable
    public static StationKind kindOf(@Nullable BlockState state) {
        return state == null ? null : kindOf(state.getBlock());
    }

    @Nullable
    public static StationKind kindOf(@Nullable Block block) {
        if (block == null || !ImmersiveApotheosis.adventureEnabled()) return null;
        if (block == Blocks.SMITHING_TABLE) return StationKind.SOCKETING;
        if (Adventure.Blocks.SIMPLE_REFORGING_TABLE.isPresent() && block == Adventure.Blocks.SIMPLE_REFORGING_TABLE.get()) {
            return StationKind.SIMPLE_REFORGING;
        }
        if (Adventure.Blocks.REFORGING_TABLE.isPresent() && block == Adventure.Blocks.REFORGING_TABLE.get()) {
            return StationKind.REFORGING;
        }
        if (Adventure.Blocks.SALVAGING_TABLE.isPresent() && block == Adventure.Blocks.SALVAGING_TABLE.get()) {
            return StationKind.SALVAGING;
        }
        if (Adventure.Blocks.GEM_CUTTING_TABLE.isPresent() && block == Adventure.Blocks.GEM_CUTTING_TABLE.get()) {
            return StationKind.GEM_CUTTING;
        }
        if (Adventure.Blocks.AUGMENTING_TABLE.isPresent() && block == Adventure.Blocks.AUGMENTING_TABLE.get()) {
            return StationKind.AUGMENTING;
        }
        return null;
    }

    public static boolean isStationBlockEntity(@Nullable BlockEntity be) {
        if (be == null) return false;
        if (be instanceof StationBlockEntity) return true;
        if (!ImmersiveApotheosis.adventureEnabled()) return false;
        return be instanceof ReforgingTableTile || be instanceof SalvagingTableTile || be instanceof AugmentingTableTile;
    }

    public static boolean retrofitAvailable(StationKind kind) {
        return switch (kind) {
            case GEM_CUTTING -> !"skipped".equals(System.getProperty(PROP_GEM_CUTTING_RETROFIT));
            case SOCKETING -> !"skipped".equals(System.getProperty(PROP_SMITHING_RETROFIT));
            default -> true;
        };
    }

    /**
     * Resolves an already-present station host without creating a retrofit BlockEntity on an empty legacy block.
     */
    public static Optional<StationHost> resolveExisting(ServerLevel level, BlockPos pos) {
        return resolveInternal(level, pos, false);
    }

    /**
     * Resolves a station host, promoting pending NBT or creating our retrofit {@link StationBlockEntity}
     * on first server mutation for legacy gem cutting or smithing positions.
     */
    public static Optional<StationHost> resolveOrCreate(ServerLevel level, BlockPos pos) {
        return resolveInternal(level, pos, true);
    }

    private static Optional<StationHost> resolveInternal(ServerLevel level, BlockPos pos, boolean allowCreate) {
        if (level == null || pos == null || !level.isLoaded(pos)) return Optional.empty();
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return Optional.empty();

        BlockState state = chunk.getBlockState(pos);
        StationKind kind = kindOf(state);
        if (kind == null) return Optional.empty();
        if (!kind.nativeTile && !retrofitAvailable(kind)) return Optional.empty();

        BlockEntity be = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        if (be == null && allowCreate) {
            if (!kind.nativeTile) {
                CompoundTag pending = chunk.getBlockEntityNbt(pos);
                if (pending != null && pending.contains("id")) {
                    ResourceLocation pendingId = ResourceLocation.tryParse(pending.getString("id"));
                    ResourceLocation expectedId = BlockEntityType.getKey(StationBlockEntities.STATION.get());
                    if (pendingId != null && !pendingId.equals(expectedId)) {
                        ImmersiveApotheosis.LOGGER.warn(
                                "Refusing to overwrite foreign pending BlockEntity '{}' at {} in {}",
                                pendingId, pos, level.dimension().location());
                        return Optional.empty();
                    }
                }
            }
            be = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
        }
        if (be == null || be.isRemoved() || !be.getBlockPos().equals(pos)) return Optional.empty();
        if (!matchesExpectedTile(kind, be)) return Optional.empty();

        InternalItemHandler nativeHandler = StationInventory.nativeHandlerOf(be, kind);
        if (kind.nativeTile && nativeHandler == null) return Optional.empty();

        return Optional.of(new StationHost(kind, level, pos, state, be, nativeHandler));
    }

    /**
     * Resolves an already-present BE during {@code onRemove}, where the chunk's state at {@code pos}
     * may already have transitioned to {@code newState}.
     */
    public static Optional<StationHost> resolveForRemoval(ServerLevel level, BlockPos pos, BlockState oldState, StationKind kind) {
        if (level == null || pos == null || !level.isLoaded(pos)) return Optional.empty();
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return Optional.empty();
        BlockEntity be = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        if (be == null || !be.getBlockPos().equals(pos) || !matchesExpectedTile(kind, be)) return Optional.empty();
        InternalItemHandler nativeHandler = StationInventory.nativeHandlerOf(be, kind);
        return Optional.of(new StationHost(kind, level, pos, oldState, be, nativeHandler));
    }

    public static boolean matchesExpectedTile(StationKind kind, BlockEntity be) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> be instanceof ReforgingTableTile;
            case SALVAGING -> be instanceof SalvagingTableTile;
            case AUGMENTING -> be instanceof AugmentingTableTile;
            case GEM_CUTTING, SOCKETING -> be instanceof StationBlockEntity;
        };
    }

    private StationHosts() {}
}
