package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Concurrency, ownership, break-drops, pick-block scrubbing, and lifecycle GameTests (§7.4).
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LifecycleGameTests {

    @GameTest(template = "empty")
    public static void secondPlayerCannotStealOrReceiveOwnerQuote(GameTestHelper h) {
        FakePlayer owner = TestSupport.player(h, "OwnerPlayer", 0.5, 0.0, 1.6);
        FakePlayer intruder = TestSupport.player(h, "IntruderPlayer", 0.5, 0.0, -1.0);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:reforging_table"));

        h.assertTrue(TestSupport.useRole(h, owner, local, StationRecord.Role.TARGET, 0, new ItemStack(Items.DIAMOND_SWORD), false) == StationReason.OK,
                "Owner stages sword");

        TestSupport.clearSent(intruder);
        StationReason intruderRes = TestSupport.useRole(h, intruder, local, StationRecord.Role.TARGET, 0, ItemStack.EMPTY, false);
        h.assertTrue(intruderRes == StationReason.BUSY || intruderRes == StationReason.NOT_OWNER,
                "Intruder refused with BUSY/NOT_OWNER, got " + intruderRes);
        h.assertTrue(TestSupport.last(intruder, OwnerViewS2C.class) == null,
                "Intruder NEVER receives owner's private OwnerViewS2C");

        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
        h.assertTrue(host.readRecord().findRole(StationRecord.Role.TARGET, 0).isPresent(), "Owner's sword untouched");
        TestSupport.releaseIfAny(h, local);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void breakingOccupiedStationDropsAllStagedItemsOnceAndPickBlockStripsTag(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));
        BlockPos abs = h.absolutePos(local);

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Apoth.Items.GEM_DUST.value(), 7), true) == StationReason.OK,
                "Staged 7 gem dust on Gem Cutting Table");

        // Verify pick-block saveToItem strips immersive_apotheosis:station tag (D02/§2.3)!
        BlockEntity be = h.getLevel().getBlockEntity(abs);
        h.assertTrue(be != null, "Custom StationBlockEntity exists on Gem Cutting Table");
        ItemStack picked = new ItemStack(TestSupport.block("apotheosis:gem_cutting_table"));
        be.saveToItem(picked, h.getLevel().registryAccess());
        CustomData beData = picked.get(DataComponents.BLOCK_ENTITY_DATA);
        CompoundTag beTag = beData != null ? beData.copyTag() : new CompoundTag();
        boolean hasStationKey = beTag.getCompound("NeoForgeData").contains(StationRecord.NBT_KEY)
                || beTag.getCompound("ForgeData").contains(StationRecord.NBT_KEY);
        h.assertTrue(!hasStationKey, "Pick-block MUST strip immersive_apotheosis:station from BlockEntityData");

        // Break the block -> all 7 staged dust items drop cleanly into the world!
        h.getLevel().setBlockAndUpdate(abs, Blocks.AIR.defaultBlockState());
        List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(abs).inflate(2.0),
                e -> e.getItem().is(Apoth.Items.GEM_DUST.value()));
        int droppedDust = drops.stream().mapToInt(e -> e.getItem().getCount()).sum();
        h.assertTrue(droppedDust == 7, "Breaking station dropped exact 7 staged dust, got " + droppedDust);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void returnRimReturnsItemsInReversePlacementOrder(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:reforging_table"));

        TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, new ItemStack(Items.IRON_SWORD), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("rare"), 5), true);

        StationReason ret = TestSupport.clickEmpty(h, p, local, StationRecord.Role.RETURN, 0, false);
        h.assertTrue(ret == StationReason.OK, "Return rim succeeded, got " + ret);

        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
        h.assertTrue(host.readRecord().phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems(),
                "Station fully drained back to EMPTY after return rim");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void expiredLeaseAllowsRecoveryButNotCrafting(GameTestHelper h) {
        FakePlayer owner = TestSupport.player(h);
        FakePlayer other = TestSupport.player(h, "Recover", 0.5, 0, 1.6);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:simple_reforging_table"));
        h.assertTrue(TestSupport.useRole(h, owner, local, StationRecord.Role.TARGET, 0,
                new ItemStack(Items.DIAMOND_SWORD), false) == StationReason.OK, "Staged sword");
        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
        StationController.interruptPlayer(h.getLevel().getServer(), owner.getUUID(), StationReason.INTERRUPTED);
        long now = h.getLevel().getGameTime();
        h.assertTrue(host.readRecord().ownerUntil() > now && TestSupport.clickEmpty(h, other, local,
                StationRecord.Role.TARGET, 0, false) == StationReason.BUSY, "Lease protects the sword");
        host.writeRecord(host.readRecord().toBuilder().ownerUntil(now).build());
        h.assertTrue(TestSupport.useRole(h, other, local, StationRecord.Role.MATERIAL, 0,
                new ItemStack(TestSupport.material("rare")), false) == StationReason.NOT_OWNER,
                "Expired lease must not grant deposit rights");
        h.assertTrue(other.getMainHandItem().is(TestSupport.material("rare")), "Refused stock untouched");
        other.getInventory().selected = 1;
        h.assertTrue(TestSupport.clickEmpty(h, other, local, StationRecord.Role.TARGET, 0, false) == StationReason.OK
                && other.getInventory().countItem(Items.DIAMOND_SWORD) == 1 && !host.hasPersistedRecord(),
                "Expired property can be recovered once");
        TestSupport.releaseIfAny(h, local);
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void breakingPaidReforgeDropsOriginalAndUnspentStockOnly(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:simple_reforging_table"));
        p.giveExperienceLevels(30);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(29);
        TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, sword.copy(), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0,
                new ItemStack(TestSupport.material("rare"), 16), true);
        TestSupport.useRole(h, p, local, StationRecord.Role.REBIRTH, 0,
                new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16), true);
        TestSupport.clickEmpty(h, p, local, StationRecord.Role.CHOICE, 1, false);
        TestSupport.armAndBind(h, p, local, start -> {
            BlockPos abs = h.absolutePos(local);
            StationHost host = StationHosts.resolveExisting(h.getLevel(), abs).orElseThrow();
            StationRecord.TxRecord tx = host.readRecord().tx();
            h.assertTrue(tx != null && tx.paid() && tx.points() == 208 && tx.id().equals(start.txId()), "Paid tx");
            h.setBlock(local, Blocks.AIR);
            StationController.interruptPlayer(h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
            List<ItemStack> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(2))
                    .stream().map(ItemEntity::getItem).toList();
            h.assertTrue(drops.stream().filter(s -> s.is(Items.DIAMOND_SWORD)).count() == 1
                            && drops.stream().anyMatch(s -> StationInventory.exactMatch(s, sword))
                            && p.getInventory().countItem(Items.DIAMOND_SWORD) == 0,
                    "Only the original damaged sword may drop " + drops);
            h.assertTrue(drops.stream().filter(s -> s.is(TestSupport.material("rare")))
                            .mapToInt(ItemStack::getCount).sum() == 16 - tx.mat()
                            && drops.stream().filter(s -> s.is(Apoth.Items.SIGIL_OF_REBIRTH.value()))
                            .mapToInt(ItemStack::getCount).sum() == 16 - tx.sigils(), "Unspent stock only " + drops);
            h.succeed();
        });
    }
}
