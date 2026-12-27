package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import dev.shadowsoffire.apotheosis.Apoth;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;

/**
 * Registers the single no-tick {@code immersive_apotheosis:station} BlockEntityType used by
 * Gem Cutting Table and vanilla Smithing Table retrofits.
 */
public final class StationBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ImmersiveApotheosis.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StationBlockEntity>> STATION =
            BLOCK_ENTITIES.register("station", () -> {
                List<Block> valid = new ArrayList<>(2);
                valid.add(Blocks.SMITHING_TABLE);
                if (ImmersiveApotheosis.adventureEnabled() && Apoth.Blocks.GEM_CUTTING_TABLE.isBound()) {
                    valid.add(Apoth.Blocks.GEM_CUTTING_TABLE.value());
                }
                return BlockEntityType.Builder.of(StationBlockEntity::new, valid.toArray(new Block[0])).build(null);
            });

    public static void register(IEventBus modBus) {
        BLOCK_ENTITIES.register(modBus);
    }

    private StationBlockEntities() {}
}
