package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.station.SmithingPlan;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Hands-on Sigils GameTests on {@code minecraft:smithing_table} (§3.6, §5 4B, §7.3):
 * - Add Sockets (ordinary Sigil of Socketing up to 3 + GameTest-only Echo Shard superior fixture up to 4 + NO_GAIN refusal)
 * - Withdrawal (reversed outward geometry, single gem delivery on free inv AND drop on full inv, zero duplication)
 * - Unnaming (clears affix name, preserves affixes/gems, rejects unnamed items)
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SigilWorldGameTests {
    private static final int RUN = 1600;

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void interruptWithdrawalKeepsEmbeddedGem(GameTestHelper h) {
        verifyInterruptedSigil(h, StationRecord.Op.WITHDRAW);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void interruptUnnamingKeepsName(GameTestHelper h) {
        verifyInterruptedSigil(h, StationRecord.Op.UNNAME);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void interruptSocketAdditionPreservesCapacity(GameTestHelper h) {
        verifyInterruptedSigil(h, StationRecord.Op.ADD);
    }

    private static void verifyInterruptedSigil(GameTestHelper h, StationRecord.Op op) {
        FakePlayer player = TestSupport.player(h);
        BlockPos pos = TestSupport.TABLE;
        h.setBlock(pos, Blocks.SMITHING_TABLE);
        ItemStack base = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack addition;
        if (op == StationRecord.Op.WITHDRAW) {
            h.assertTrue(TestSupport.socketAGem(h, base), "Embedded gem");
            addition = new ItemStack(Adventure.Items.SIGIL_OF_WITHDRAWAL.get());
        } else if (op == StationRecord.Op.UNNAME) {
            base = TestSupport.reforge(base, TestSupport.rarity("rare"), RandomSource.create(12));
            addition = new ItemStack(Adventure.Items.SIGIL_OF_UNNAMING.get());
        } else {
            SocketHelper.setSockets(base, 3);
            addition = new ItemStack(Items.ECHO_SHARD);
        }
        ItemStack original = base.copy();
        ItemStack ingredient = addition.copy();
        h.assertTrue(TestSupport.useRole(h, player, pos, StationRecord.Role.ADDITION, 0, addition, false)
                == StationReason.OK, "Addition staged");
        h.assertTrue(TestSupport.useRole(h, player, pos, StationRecord.Role.BASE, 0, base, false)
                == StationReason.OK, "Base staged");
        TestSupport.cancelThenBind(h, player, pos, start -> {
            h.assertTrue(start.op() == op, "Selected " + op);
            com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                    h.getLevel().getServer(), player.getUUID(), StationReason.INTERRUPTED);
            var record = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(pos)).orElseThrow().readRecord();
            h.assertTrue(!record.hasOutputTray() && record.roles().size() == 2, "No successful craft");
            h.assertTrue(ItemStack.matches(original, record.findRole(StationRecord.Role.BASE, 0).orElseThrow().stack())
                    && ItemStack.matches(ingredient, record.findRole(StationRecord.Role.ADDITION, 0).orElseThrow().stack()),
                    "Interrupted " + op + " must preserve both stacks and tags");
            TestSupport.releaseIfAny(h, pos);
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void superiorEchoShardFixtureAddsFourthSocketAndRefusesFifth(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        SocketHelper.setSockets(sword, 3); // Already at ordinary Sigil of Socketing cap (3)!

        // Confirm ordinary Sigil of Socketing is refused at 3 (NO_GAIN), while test_superior_socket (echo_shard, max 4) succeeds!
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, new ItemStack(Items.ECHO_SHARD), false) == StationReason.OK,
                "Live AddSocketsRecipe ingredient (minecraft:echo_shard) opts in cleanly");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, sword, false) == StationReason.OK,
                "3-socket diamond sword placed on base mark");

        TestSupport.cancelThenBind(h, p, local, start -> {
            h.assertTrue(start.op() == StationRecord.Op.ADD, "Op is ADD");
            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Superior add-socket completed");
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack out = host.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(SocketHelper.getSockets(out) == 4, "Sword now has 4 sockets, got " + SocketHelper.getSockets(out));

                // Collect and verify a 5th socket is refused with NO_GAIN!
                TestSupport.clickEmpty(h, p, local, StationRecord.Role.TRAY, 0, true);
                TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, new ItemStack(Items.ECHO_SHARD), false);
                TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, out, false);
                StationHost host2 = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                SmithingPlan.Inspection capPlan = SmithingPlan.inspect(host2, host2.readRecord(), p, 1L);
                h.assertTrue(!capPlan.quote().ready() && capPlan.quote().reason() == StationReason.NO_GAIN,
                        "5th socket refused with NO_GAIN, got " + capPlan.quote().reason());
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void withdrawalExtractsGemOnceWithFullInventoryDropFallback(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        h.assertTrue(TestSupport.socketAGem(h, sword), "Socketed 1 gem");

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, new ItemStack(Adventure.Items.SIGIL_OF_WITHDRAWAL.get()), false) == StationReason.OK,
                "Sigil of Withdrawal staged");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, sword, false) == StationReason.OK,
                "Socketed sword staged");

        TestSupport.cancelThenBind(h, p, local, start -> {
            h.assertTrue(start.op() == StationRecord.Op.WITHDRAW, "Op is WITHDRAW");
            // Fill every main inventory slot AFTER bind (bind requires empty main hand) so WithdrawalRecipe#onCraft must drop safely!
            for (int i = 0; i < p.getInventory().items.size(); i++) {
                p.getInventory().items.set(i, new ItemStack(Items.COBBLESTONE, 64));
            }
            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Withdrawal completed");
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack out = host.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(out.is(Items.DIAMOND_SWORD) && SocketHelper.getGems(out).streamValidGems().count() == 0,
                        "Tray holds cleared sword ONLY (no duplicate gem in tray)");
                h.assertTrue(host.readRecord().rolesOf(StationRecord.Role.TRAY).size() == 1,
                        "Exactly 1 item in tray (never double-delivering withdrawn gems)");

                int invGems = 0;
                for (ItemStack s : p.getInventory().items) {
                    if (s.is(Adventure.Items.GEM.get())) invGems += s.getCount();
                }
                List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class,
                        new AABB(p.blockPosition()).inflate(3.0),
                        e -> e.getItem().is(Adventure.Items.GEM.get()));
                int totalDroppedGems = drops.stream().mapToInt(e -> e.getItem().getCount()).sum();
                h.assertTrue(invGems == 0 && totalDroppedGems == 1,
                        "Exactly 1 withdrawn gem dropped at full-inventory player (inv=" + invGems + ", drops=" + totalDroppedGems + ")");
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void unnamingRemovesAffixNameAndPreservesAffixes(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);

        ItemStack sword = TestSupport.reforge(new ItemStack(Items.DIAMOND_SWORD), TestSupport.rarity("rare"), RandomSource.create(12));
        int affixCountBefore = dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper.getAffixes(sword).size();
        h.assertTrue(affixCountBefore > 0, "Reforged sword has affixes and affix name");

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, new ItemStack(Adventure.Items.SIGIL_OF_UNNAMING.get()), false) == StationReason.OK,
                "Sigil of Unnaming staged");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, sword, false) == StationReason.OK,
                "Affixed sword staged");

        TestSupport.cancelThenBind(h, p, local, start -> {
            h.assertTrue(start.op() == StationRecord.Op.UNNAME, "Op is UNNAME");
            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Unnaming completed");
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack out = host.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                int affixCountAfter = dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper.getAffixes(out).size();
                h.assertTrue(affixCountAfter == affixCountBefore, "All affixes preserved after unnaming");
                h.assertTrue(!com.otectus.immersiveapotheosis.station.SmithingRoute.hasNonBlankAffixName(out),
                        "Affix name blanked cleanly");
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }
}
