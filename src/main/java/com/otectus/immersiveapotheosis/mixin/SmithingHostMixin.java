package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.world.StationBlockEntity;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

import javax.annotation.Nullable;

/** Attaches our no-tick {@link StationBlockEntity} to {@code minecraft:smithing_table} only. */
@Mixin(SmithingTableBlock.class)
public abstract class SmithingHostMixin implements EntityBlock {

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        if (StationHosts.kindOf(state) != StationKind.SOCKETING) return null;
        return new StationBlockEntity(pos, state);
    }
}
