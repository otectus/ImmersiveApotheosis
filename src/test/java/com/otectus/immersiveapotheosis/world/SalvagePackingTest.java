package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.minigame.Performance;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.station.SalvagePlan;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SalvagePackingTest {

    @BeforeAll
    static void boot() {
        TestBootstrap.init();
    }

    @Test
    void independentRangesEvaluateScoreAndMinimumWithoutDroppingZeroMinOrTags() {
        ItemStack taggedA = new ItemStack(Items.IRON_INGOT);
        CustomData.update(DataComponents.CUSTOM_DATA, taggedA, tag -> tag.putString("Tag", "A"));
        ItemStack taggedB = new ItemStack(Items.IRON_INGOT);
        CustomData.update(DataComponents.CUSTOM_DATA, taggedB, tag -> tag.putString("Tag", "B"));

        List<StationRecord.SalvageRange> ranges = List.of(
                new StationRecord.SalvageRange(taggedA, 0, 4, 0, 0),
                new StationRecord.SalvageRange(taggedB, 1, 4, 0, 1),
                new StationRecord.SalvageRange(taggedA, 2, 2, 1, 0) // fixed output
        );

        // Score 0 (minimum): range 0 gives 0, range 1 gives 1, range 2 gives 2
        List<ItemStack> minOut = SalvagePlan.evaluateMinimum(ranges);
        assertEquals(2, minOut.size());
        assertEquals(1, minOut.get(0).getCount());
        assertEquals("B", minOut.get(0).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("Tag"));
        assertEquals(2, minOut.get(1).getCount());
        assertEquals("A", minOut.get(1).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("Tag"));

        // Score 100 (maximum): 4 + 4 + 2, fixed output stays exactly 2!
        List<ItemStack> maxOut = SalvagePlan.evaluatePerformed(ranges, 100.0);
        assertEquals(3, maxOut.size());
        assertEquals(4, maxOut.get(0).getCount());
        assertEquals(4, maxOut.get(1).getCount());
        assertEquals(2, maxOut.get(2).getCount());
        assertEquals(2, Performance.yieldCount(2, 2, 100.0));
    }

    @Test
    void shortSeverRequiresTwelveConsecutiveStepsInsideRadiusThenRelease() {
        ShortSeverSimulation sim = new ShortSeverSimulation(1.0, 3000);
        // 11 steps then release -> resets, does NOT finish!
        for (int i = 0; i < 11; i++) sim.step(new WorkInput(2048, 2048, WorkInput.PRIMARY));
        sim.step(new WorkInput(2048, 2048, 0));
        assertFalse(sim.finished());
        assertEquals(0, sim.holdSteps());

        // 12 consecutive steps inside radius -> release inside radius completes at 100!
        for (int i = 0; i < 12; i++) sim.step(new WorkInput(2048 + 100, 2048, WorkInput.PRIMARY));
        assertFalse(sim.finished());
        sim.step(new WorkInput(2048 + 100, 2048, 0));
        assertTrue(sim.finished());
        assertTrue(sim.result().complete());
        assertEquals(100.0, sim.result().score(), 1e-9);
    }

    @Test
    void packingSixNativeSlotsPreservesDistinctTagsAndQueuesExactOverflow() {
        List<ItemStack> existing = List.of(
                new ItemStack(Items.GOLD_INGOT, 60), ItemStack.EMPTY, ItemStack.EMPTY,
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY
        );
        ItemStack gold = new ItemStack(Items.GOLD_INGOT, 10);
        ItemStack sword1 = new ItemStack(Items.IRON_SWORD, 1);
        ItemStack sword2 = new ItemStack(Items.IRON_SWORD, 1);
        ItemStack sword3 = new ItemStack(Items.IRON_SWORD, 1);
        ItemStack sword4 = new ItemStack(Items.IRON_SWORD, 1);
        ItemStack sword5 = new ItemStack(Items.IRON_SWORD, 1);
        ItemStack sword6 = new ItemStack(Items.IRON_SWORD, 1);

        StationInventory.PackResult res = StationInventory.packIntoCopies(
                existing, List.of(gold, sword1, sword2, sword3, sword4, sword5, sword6), 6);
        assertEquals(64, res.nativeSlots().get(0).getCount()); // 60 + 4 merged
        assertEquals(6, res.nativeSlots().get(1).getCount());  // remaining 6 gold
        // 4 swords fit in slots 2..5, 2 swords go to overflow!
        assertEquals(2, res.overflow().size());
    }
}
