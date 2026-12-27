package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Registers the single no-tick {@code immersive_apotheosis:station} BlockEntityType used by
 * Gem Cutting Table and vanilla Smithing Table retrofits.
 */
public final class StationBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ImmersiveApotheosis.MOD_ID);

    public static final RegistryObject<BlockEntityType<StationBlockEntity>> STATION =
            BLOCK_ENTITIES.register("station", () -> {
                List<Block> valid = new ArrayList<>(2);
                valid.add(Blocks.SMITHING_TABLE);
                if (ImmersiveApotheosis.adventureEnabled() && Adventure.Blocks.GEM_CUTTING_TABLE.isPresent()) {
                    valid.add(Adventure.Blocks.GEM_CUTTING_TABLE.get());
                }
                return BlockEntityType.Builder.of(StationBlockEntity::new, valid.toArray(new Block[0])).build(null);
            });

    public static void register(IEventBus modBus) {
        BLOCK_ENTITIES.register(modBus);
    }

    private StationBlockEntities() {}
}
