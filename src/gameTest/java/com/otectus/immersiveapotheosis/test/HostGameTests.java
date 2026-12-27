package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.world.StationBlockEntity;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Optional;

/** Verifies all six exact host resolutions, retrofit BE creation, pick-block stripping, and removal drops. */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HostGameTests {

    @GameTest(template = "empty")
    public static void allSixHostsResolveExactKindAndTile(GameTestHelper h) {
        Object[][] cases = {
                {"apotheosis:simple_reforging_table", StationKind.SIMPLE_REFORGING, true},
                {"apotheosis:reforging_table", StationKind.REFORGING, true},
                {"apotheosis:salvaging_table", StationKind.SALVAGING, true},
                {"apotheosis:gem_cutting_table", StationKind.GEM_CUTTING, false},
                {"apotheosis:augmenting_table", StationKind.AUGMENTING, true},
                {"minecraft:smithing_table", StationKind.SOCKETING, false}
        };
        for (int i = 0; i < cases.length; i++) {
            BlockPos local = new BlockPos(i % 4, 1, i / 4);
            BlockPos abs = h.absolutePos(local);
            var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation((String) cases[i][0]));
            h.assertTrue(block != null, "Block exists: " + cases[i][0]);
            h.setBlock(local, block);
            StationKind expected = (StationKind) cases[i][1];
            boolean isNative = (boolean) cases[i][2];
            Optional<StationHost> host = StationHosts.resolveOrCreate(h.getLevel(), abs);
            h.assertTrue(host.isPresent(), "Host resolved for " + expected);
            h.assertTrue(host.get().kind() == expected, "Kind matches " + expected);
            if (!isNative) {
                h.assertTrue(host.get().blockEntity() instanceof StationBlockEntity,
                        "Retrofit host has StationBlockEntity: " + expected);
            }
            // Pick-block must never copy private station tag
            StationRecord rec = StationRecord.empty(expected, (byte) 2).toBuilder()
                    .putRole(StationRecord.Role.TRAY, 0, new ItemStack(Items.DIAMOND))
                    .phase(StationRecord.Phase.OUTPUT).build();
            host.get().writeRecord(rec);
            ItemStack picked = new ItemStack(block.asItem());
            host.get().blockEntity().saveToItem(picked);
            boolean leaked = picked.hasTag()
                    && picked.getTag().contains("BlockEntityTag")
                    && picked.getTag().getCompound("BlockEntityTag").contains("ForgeData")
                    && picked.getTag().getCompound("BlockEntityTag").getCompound("ForgeData").contains(StationRecord.NBT_KEY);
            h.assertTrue(!leaked, "Private station record must never leak into pick-block item on " + expected);
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void removingHostDropsCustomRolesAndNativeSlotsExactlyOnce(GameTestHelper h) {
        BlockPos local = new BlockPos(2, 1, 2);
        BlockPos abs = h.absolutePos(local);
        h.setBlock(local, ForgeRegistries.BLOCKS.getValue(new ResourceLocation("apotheosis:reforging_table")));
        StationHost host = StationHosts.resolveOrCreate(h.getLevel(), abs).orElseThrow();

        // Place 1 custom TARGET sword + 3 native materials in slot 0
        host.setNative(0, new ItemStack(TestSupport.item("apotheosis:rare_material"), 3));
        StationRecord rec = host.readRecord().toBuilder()
                .phase(StationRecord.Phase.STAGED)
                .putRole(StationRecord.Role.TARGET, 0, new ItemStack(Items.DIAMOND_SWORD))
                .build();
        host.writeRecord(rec);

        // Replace block -> triggers StationRemovalMixin + native ReforgingTableBlock.onRemove
        h.setBlock(local, Blocks.AIR);

        List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(2.0));
        int swords = 0;
        int mats = 0;
        for (ItemEntity e : drops) {
            if (e.getItem().is(Items.DIAMOND_SWORD)) swords += e.getItem().getCount();
            if (e.getItem().is(TestSupport.item("apotheosis:rare_material"))) mats += e.getItem().getCount();
        }
        h.assertTrue(swords == 1, "Custom TARGET dropped exactly once, got " + swords);
        h.assertTrue(mats == 3, "Native materials dropped exactly once, got " + mats);
        h.succeed();
    }
}
