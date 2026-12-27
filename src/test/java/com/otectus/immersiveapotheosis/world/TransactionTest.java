package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.station.StationReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TransactionTest {

    @BeforeAll
    static void bootMinecraft() {
        TestBootstrap.init();
    }

    @AfterEach
    void cleanup() {
        ClaimManager.clearAll();
        StationTransaction.clearAll();
    }

    @Test
    void claimManagerEnforcesOneOperatorPerHostAndOneHostPerPlayer() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID incA = UUID.randomUUID();
        UUID incB = UUID.randomUUID();
        BlockPos posA = new BlockPos(10, 64, 10);
        BlockPos posB = new BlockPos(12, 64, 10);

        Optional<StationSession> s1 = ClaimManager.acquire(p1, Level.OVERWORLD, posA, incA, StationKind.REFORGING, 100L);
        assertTrue(s1.isPresent());
        // Same player re-acquiring same incarnation succeeds and refreshes activity
        Optional<StationSession> s1Again = ClaimManager.acquire(p1, Level.OVERWORLD, posA, incA, StationKind.REFORGING, 120L);
        assertTrue(s1Again.isPresent());
        assertSame(s1.get(), s1Again.get());
        assertEquals(120L, s1.get().lastActivityTick());

        // Second player cannot claim occupied host
        assertTrue(ClaimManager.acquire(p2, Level.OVERWORLD, posA, incA, StationKind.REFORGING, 120L).isEmpty());
        // First player cannot claim a second host simultaneously
        assertTrue(ClaimManager.acquire(p1, Level.OVERWORLD, posB, incB, StationKind.SALVAGING, 120L).isEmpty());

        // Release frees both indexes
        assertTrue(ClaimManager.release(s1.get(), StationReason.OK));
        assertEquals(0, ClaimManager.activeCount());
        assertTrue(ClaimManager.acquire(p2, Level.OVERWORLD, posA, incA, StationKind.REFORGING, 130L).isPresent());
    }

    @Test
    void preflightRejectsOversizedRecordsAndPackingRespectsTagsAndMaxStack() {
        ItemStack a = new ItemStack(Items.IRON_INGOT, 40);
        CustomData.update(DataComponents.CUSTOM_DATA, a, tag -> tag.putInt("K", 1));
        ItemStack b = new ItemStack(Items.IRON_INGOT, 40);
        CustomData.update(DataComponents.CUSTOM_DATA, b, tag -> tag.putInt("K", 1));
        ItemStack c = new ItemStack(Items.IRON_INGOT, 10);
        CustomData.update(DataComponents.CUSTOM_DATA, c, tag -> tag.putInt("K", 2));

        StationInventory.PackResult packed = StationInventory.packIntoCopies(
                List.of(ItemStack.EMPTY, ItemStack.EMPTY), List.of(a, b, c), 2);
        assertEquals(2, packed.nativeSlots().size());
        assertEquals(64, packed.nativeSlots().get(0).getCount());
        assertEquals(16, packed.nativeSlots().get(1).getCount());
        assertEquals(1, packed.overflow().size());
        assertEquals(10, packed.overflow().get(0).getCount());
        assertEquals(2, packed.overflow().get(0).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("K"));

        // Oversized record rejected by preflight (>512 KiB)
        ItemStack huge = new ItemStack(Items.PAPER);
        CustomData.update(DataComponents.CUSTOM_DATA, huge, tag -> tag.put("Big", new ByteArrayTag(new byte[StationRecord.MAX_RECORD_BYTES + 1024])));
        StationRecord bad = StationRecord.empty(StationKind.SALVAGING, (byte) 0).toBuilder()
                .putRole(StationRecord.Role.TRAY, 0, huge)
                .build();
        assertFalse(StationTransaction.preflightRecord(bad));
    }
}
