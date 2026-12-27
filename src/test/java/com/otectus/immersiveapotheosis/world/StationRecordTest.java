package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationRecordTest {

    @BeforeAll
    static void bootMinecraft() {
        TestBootstrap.init();
        StationCodec.itemExistsCheck = id -> id != null && !id.getPath().equals("missing_item");
    }

    @Test
    void roundTripsEveryPhaseAndTxField() {
        UUID owner = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        UUID lastTx = UUID.randomUUID();
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        CustomData.update(DataComponents.CUSTOM_DATA, sword, tag -> tag.putString("Canary", "preserve_me"));
        ItemStack outcome = new ItemStack(Items.DIAMOND_SWORD);
        CustomData.update(DataComponents.CUSTOM_DATA, outcome, tag -> tag.putInt("Roll", 42));

        StationRecord.TxRecord tx = new StationRecord.TxRecord(
                txId, StationRecord.Op.REFORGE, StationRecord.TxStatus.PAID, 7L, true,
                4, 4, 0, 208, ResourceLocation.fromNamespaceAndPath("apotheosis", "reforging/rare"), 1,
                outcome,
                List.of(new StationRecord.FailureEntry(StationRecord.Role.TARGET, 0, StationRecord.FailureAction.RETURN, 1, sword)),
                List.of(new StationRecord.SalvageRange(new ItemStack(Items.IRON_INGOT), 1, 4, 0, 0)),
                StationRecord.HookState.RETURNED, "FULL", false, 1);

        for (StationRecord.Phase phase : StationRecord.Phase.values()) {
            StationRecord rec = StationRecord.empty(StationKind.REFORGING, (byte) 3).toBuilder()
                    .bumpRevision()
                    .phase(phase)
                    .owner(owner)
                    .ownerUntil(12345L)
                    .markNativeOrder(0)
                    .markNativeOrder(1)
                    .putRole(StationRecord.Role.TARGET, 0, sword)
                    .selection(new StationRecord.Selection(1, ResourceLocation.fromNamespaceAndPath("apotheosis", "test"),
                            StationRecord.Mode.UPGRADE, ResourceLocation.fromNamespaceAndPath("apotheosis", "r"), 2))
                    .tx(tx)
                    .lastTx(lastTx, "completed")
                    .build();

            CompoundTag saved = StationCodec.save(rec);
            assertEquals(1, saved.getInt("Schema"));
            assertEquals("reforging", saved.getString("Kind"));
            assertEquals(phase.id, saved.getString("Phase"));

            StationRecord loaded = StationCodec.load(saved, StationKind.REFORGING, 99L);
            assertEquals(phase, loaded.phase());
            assertEquals(rec.incarnation(), loaded.incarnation());
            assertEquals(rec.revision(), loaded.revision());
            assertEquals(owner, loaded.owner());
            assertEquals(12345L, loaded.ownerUntil());
            assertEquals(3, loaded.facing());
            assertEquals(1, loaded.roles().size());
            assertTrue(StationInventory.exactMatch(sword, loaded.roles().get(0).stack()));
            assertNotNull(loaded.tx());
            assertEquals(txId, loaded.tx().id());
            assertEquals(208, loaded.tx().points());
            assertTrue(StationInventory.exactMatch(outcome, loaded.tx().outcome()));
            assertEquals(1, loaded.tx().failure().size());
            assertEquals(1, loaded.tx().ranges().size());
            assertEquals(lastTx, loaded.lastTx());
        }
    }

    @Test
    void preservesUnknownFutureSchemaByteForByte() {
        CompoundTag future = new CompoundTag();
        future.putInt("Schema", 99);
        future.putString("Kind", "reforging");
        future.putString("FutureBlob", "do_not_touch_me");

        StationRecord loaded = StationCodec.load(future, StationKind.REFORGING, 10L);
        assertTrue(loaded.isQuarantined());
        assertEquals(99, loaded.schema());

        CompoundTag resaved = StationCodec.save(loaded);
        assertEquals(future, resaved);
    }

    @Test
    void quarantinesMalformedDuplicateOversizedOrMissingItemRecords() {
        // Kind mismatch
        CompoundTag wrongKind = StationCodec.save(StationRecord.empty(StationKind.SALVAGING, (byte) 0));
        assertTrue(StationCodec.load(wrongKind, StationKind.REFORGING, 1L).isQuarantined());

        // Duplicate role
        CompoundTag dup = StationCodec.save(StationRecord.empty(StationKind.GEM_CUTTING, (byte) 0).toBuilder()
                .putRole(StationRecord.Role.GEM, 0, new ItemStack(Items.EMERALD)).build());
        ListTag roles = dup.getList("Roles", 10);
        roles.add(roles.getCompound(0).copy());
        assertTrue(StationCodec.load(dup, StationKind.GEM_CUTTING, 1L).isQuarantined());

        // Missing item registry entry
        CompoundTag missing = StationCodec.save(StationRecord.empty(StationKind.GEM_CUTTING, (byte) 0).toBuilder()
                .putRole(StationRecord.Role.GEM, 0, new ItemStack(Items.EMERALD)).build());
        missing.getList("Roles", 10).getCompound(0).getCompound("Stack").putString("id", "fake:missing_item");
        assertTrue(StationCodec.load(missing, StationKind.GEM_CUTTING, 1L).isQuarantined());

        // Illegal count > maxStackSize (sword max 1, count 5)
        CompoundTag badCount = StationCodec.save(StationRecord.empty(StationKind.REFORGING, (byte) 0).toBuilder()
                .putRole(StationRecord.Role.TARGET, 0, new ItemStack(Items.IRON_SWORD)).build());
        badCount.getList("Roles", 10).getCompound(0).getCompound("Stack").putInt("count", 5);
        assertTrue(StationCodec.load(badCount, StationKind.REFORGING, 1L).isQuarantined());

        // CONSUME failure entry must never carry a stack
        assertThrows(IllegalArgumentException.class, () ->
                new StationRecord.FailureEntry(StationRecord.Role.DUST, 0, StationRecord.FailureAction.CONSUME, 2, new ItemStack(Items.DIAMOND)));
    }

    @Test
    void rejectsUnknownKindOrReasonWireIds() {
        assertNull(StationKind.byWireId(-1));
        assertNull(StationKind.byWireId(6));
        assertNull(StationKind.byName("unknown"));
        assertNull(com.otectus.immersiveapotheosis.station.StationReason.byWireId(-1));
        assertNull(com.otectus.immersiveapotheosis.station.StationReason.byWireId(999));
    }

    @Test
    void stripStationFromItemLeavesUnrelatedNeoForgeDataIntact() {
        ItemStack item = new ItemStack(Items.SMITHING_TABLE);
        CompoundTag beTag = new CompoundTag();
        beTag.putString("id", "immersive_apotheosis:station");
        CompoundTag nfData = new CompoundTag();
        nfData.putString("unrelated_mod", "keep_me");
        nfData.put(StationRecord.NBT_KEY, StationCodec.save(StationRecord.empty(StationKind.SOCKETING, (byte) 2)));
        beTag.put("NeoForgeData", nfData);
        item.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(beTag));

        StationBlockEntity.stripStationFromItem(item);
        CompoundTag stripped = item.get(DataComponents.BLOCK_ENTITY_DATA).copyTag();
        assertFalse(stripped.getCompound("NeoForgeData").contains(StationRecord.NBT_KEY));
        assertEquals("keep_me", stripped.getCompound("NeoForgeData").getString("unrelated_mod"));
    }
}
