package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.InputsC2S;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.StartS2C;
import com.otectus.immersiveapotheosis.network.StationIntentC2S;
import com.otectus.immersiveapotheosis.network.StationWire;
import com.otectus.immersiveapotheosis.network.StationWorkHandler;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemRegistry;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Protocol 3.3 session lifecycle, idempotency, and wire validation GameTests (§5 4C & §7.2).
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SessionGameTests {

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void earlyBindRejectedUntilCountInExpires(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));

        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinRarity().ordinal() == 0 && g.getMaxRarity().ordinal() >= 1)
                .findFirst().orElseThrow();
        TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, GemRegistry.createGemStack(gem, TestSupport.rarity("common")), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, GemRegistry.createGemStack(gem, TestSupport.rarity("common")), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Adventure.Items.GEM_DUST.get(), 10), true);
        TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(Adventure.Items.COMMON_MATERIAL.get(), 4), true);

        TestSupport.clearSent(p);
        TestSupport.clickEmpty(h, p, local, StationRecord.Role.SEAL, 0, false);
        OwnerViewS2C armed = TestSupport.last(p, OwnerViewS2C.class);
        h.assertTrue(armed != null && armed.phase() == StationRecord.Phase.ARMING, "Armed");

        // Attempt confirm BEFORE READY_ACK -> must NOT bind!
        StationWorkHandler.onIntent(p, new StationIntentC2S(
                armed.header(), armed.nextIntent(), StationIntentC2S.ACTION_CONFIRM_BIND, 0, armed.quoteId()));
        h.assertTrue(TestSupport.last(p, StartS2C.class) == null, "Confirm before READY_ACK rejected");

        // Send READY_ACK, then attempt immediate confirm BEFORE count-in expires -> must NOT bind!
        OwnerViewS2C afterReject = TestSupport.last(p, OwnerViewS2C.class);
        StationWorkHandler.onIntent(p, new StationIntentC2S(
                afterReject.header(), afterReject.nextIntent(), StationIntentC2S.ACTION_READY_ACK, 0, afterReject.quoteId()));
        OwnerViewS2C acked = TestSupport.last(p, OwnerViewS2C.class);
        StationWorkHandler.onIntent(p, new StationIntentC2S(
                acked.header(), acked.nextIntent(), StationIntentC2S.ACTION_CONFIRM_BIND, 0, acked.quoteId()));
        h.assertTrue(TestSupport.last(p, StartS2C.class) == null, "Early confirm before count-in rejected");

        TestSupport.releaseIfAny(h, local);
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void duplicateCancelAndInputsCannotDoubleCharge(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));

        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinRarity().ordinal() == 0 && g.getMaxRarity().ordinal() >= 1)
                .findFirst().orElseThrow();
        TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, GemRegistry.createGemStack(gem, TestSupport.rarity("common")), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, GemRegistry.createGemStack(gem, TestSupport.rarity("common")), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Adventure.Items.GEM_DUST.get(), 10), true);
        TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(Adventure.Items.COMMON_MATERIAL.get(), 4), true);

        int expectedDustCost = dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingMenu.getDustCost(TestSupport.rarity("common"));
        TestSupport.armAndBind(h, p, local, start -> {
            StationController.interruptPlayer(h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
            StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
            int dustAfterFirst = host.readRecord().findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0);
            h.assertTrue(dustAfterFirst == 10 - expectedDustCost,
                    "First interrupt spent " + expectedDustCost + " dust, left=" + dustAfterFirst);

            // Replay stale inputs and cancel packets -> zero additional debit!
            StationWorkHandler.onInputs(p, new InputsC2S(start.header(), start.txId(), 0, List.of(WorkInput.IDLE)));
            StationWorkHandler.onIntent(p, new StationIntentC2S(start.header(), 10, StationIntentC2S.ACTION_CANCEL, 0, start.txId()));
            StationController.interruptPlayer(h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);

            int dustAfterReplay = host.readRecord().findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0);
            h.assertTrue(dustAfterReplay == dustAfterFirst, "Duplicate interrupts/inputs never double charge");
            h.assertTrue(ClaimManager.byPlayer(p.getUUID()).isEmpty(), "Claim cleanly detached");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void protocol33InputCodecRejectsInvalidPayloads(GameTestHelper h) {
        StationWire.Header validHeader = new StationWire.Header(
                new StationWire.HostRef(new ResourceLocation("minecraft", "overworld"), BlockPos.ZERO, UUID.randomUUID()),
                UUID.randomUUID(), 1L, 1L);

        // Oversized batch (11 > MAX_FRAMES=10) and empty batch (0) and out-of-range coords/actions must reject!
        int[][] badCases = {
                {0, 0, 0, 0, 0},
                {0, 11, 0, 0, 0},
                {-1, 1, 0, 0, 0},
                {0, 1, 4096, 0, 0},
                {0, 1, 0, 4096, 0},
                {0, 1, 0, 0, 4}
        };
        for (int[] c : badCases) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StationWire.writeHeader(buf, validHeader);
                buf.writeUUID(UUID.randomUUID());
                buf.writeVarInt(c[0]);
                buf.writeVarInt(c[1]);
                for (int i = 0; i < Math.max(0, c[1]); i++) {
                    buf.writeShort(c[2]);
                    buf.writeShort(c[3]);
                    buf.writeByte(c[4]);
                }
                boolean rejected = false;
                try {
                    InputsC2S.decode(buf);
                } catch (IllegalArgumentException | io.netty.handler.codec.DecoderException e) {
                    rejected = true;
                }
                h.assertTrue(rejected, "Invalid InputsC2S rejected: " + java.util.Arrays.toString(c));
            } finally {
                buf.release();
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void protocol33StartPacketRoundTrips(GameTestHelper h) {
        StationWire.Header header = new StationWire.Header(
                new StationWire.HostRef(new ResourceLocation("minecraft", "overworld"), new BlockPos(1, 2, 3), UUID.randomUUID()),
                UUID.randomUUID(), 4L, 2L);
        StartS2C orig = new StartS2C(header, UUID.randomUUID(), StationKind.AUGMENTING, StationRecord.Op.REROLL,
                3, 123456789L, 1.25, 500L, 3000, 20, StartS2C.VARIANT_FULL);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            orig.encode(buf);
            StartS2C decoded = StartS2C.decode(buf);
            h.assertTrue(decoded.txId().equals(orig.txId()), "txId round-tripped");
            h.assertTrue(decoded.kind() == StationKind.AUGMENTING && decoded.op() == StationRecord.Op.REROLL, "kind/op round-tripped");
            h.assertTrue(decoded.gestureSeed() == orig.gestureSeed() && Math.abs(decoded.assist() - 1.25) < 1e-9, "seed/assist round-tripped");
        } finally {
            buf.release();
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void cutPoliciesFreezeAtCommitAndCreativeBypassStillRequiresConfirmation(GameTestHelper h) {
        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinRarity().ordinal() <= 1 && g.getMaxRarity().ordinal() >= 2)
                .findFirst().orElseThrow();
        var modes = ServerConfig.CuttingFailureCost.values();
        List<Runnable> confirmations = new java.util.ArrayList<>();
        long bindAt = 0;
        for (int i = 0; i <= modes.length; i++) {
            boolean bypass = i == modes.length;
            var cost = bypass ? ServerConfig.CuttingFailureCost.BOTH : modes[i];
            BlockPos local = new BlockPos(i, 1, 2);
            FakePlayer p = TestSupport.player(h, "Cut" + i, i - 1.5, 0, 1.6);
            p.getAbilities().instabuild = bypass;
            h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));
            ItemStack stone = GemRegistry.createGemStack(gem, TestSupport.rarity("uncommon"));
            TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, stone.copy(), false);
            TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, stone.copy(), false);
            TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0,
                    new ItemStack(Adventure.Items.GEM_DUST.get(), 3), true);
            TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0,
                    new ItemStack(Adventure.Items.UNCOMMON_MATERIAL.get(), 4), true);
            TestSupport.clickEmpty(h, p, local, StationRecord.Role.SEAL, 0, false);
            OwnerViewS2C armed = TestSupport.last(p, OwnerViewS2C.class);
            h.assertTrue(armed.phase() == StationRecord.Phase.ARMING, "Must arm before confirming " + i);
            StationWorkHandler.onIntent(p, new StationIntentC2S(armed.header(), armed.nextIntent(),
                    StationIntentC2S.ACTION_READY_ACK, 0, armed.quoteId()));
            var ack = TestSupport.last(p, OwnerViewS2C.class);
            bindAt = Math.max(bindAt, ack.untilTick());
            confirmations.add(() -> {
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                h.assertTrue(host.readRecord().phase() == StationRecord.Phase.ARMING
                        && host.readRecord().tx() == null, "No payment on ACK");
                var confirm = new StationIntentC2S(ack.header(), ack.nextIntent(),
                        StationIntentC2S.ACTION_CONFIRM_BIND, 0, ack.quoteId());
                try {
                    ServerConfig.setTestOverride(ServerConfig.CUTTING_FAILURE_COST, cost);
                    ServerConfig.setTestOverride(ServerConfig.CREATIVE_BYPASS, bypass);
                    StationWorkHandler.onIntent(p, confirm);
                    StationWorkHandler.onIntent(p, confirm);
                } finally {
                    ServerConfig.clearTestOverride(ServerConfig.CUTTING_FAILURE_COST);
                    ServerConfig.clearTestOverride(ServerConfig.CREATIVE_BYPASS);
                }
                if (bypass) {
                    StationRecord r = host.readRecord();
                    var results = TestSupport.all(p, ResolvedS2C.class);
                    h.assertTrue(r.phase() == StationRecord.Phase.OUTPUT && r.rolesOf(StationRecord.Role.TRAY).size() == 1
                                    && gemRarity(r) == 2 && TestSupport.last(p, StartS2C.class) == null
                                    && results.size() == 1 && results.get(0).disposition() == ResolvedS2C.DISP_COMPLETED,
                            "Confirmed bypass must settle once without a gesture");
                } else {
                    StationRecord.TxRecord tx = host.readRecord().tx();
                    h.assertTrue(tx != null && tx.failurePolicy().equals(cost.name()) && tx.dust() == 3 && tx.mat() == 3,
                            "Expected frozen uncommon cost for " + cost);
                    StationController.interruptPlayer(h.getLevel().getServer(), p.getUUID(), StationReason.RELOADED);
                    StationController.interruptPlayer(h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationRecord r = host.readRecord();
                    int dust = r.findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0);
                    int mat = r.findRole(StationRecord.Role.MATERIAL, 0).map(e -> e.stack().getCount()).orElse(0);
                    h.assertTrue(tx.id().equals(r.lastTx()) && r.tx() == null && !r.hasOutputTray()
                                    && ItemStack.matches(stone, r.findRole(StationRecord.Role.GEM, 0).orElseThrow().stack())
                                    && ItemStack.matches(stone, r.findRole(StationRecord.Role.TWIN, 0).orElseThrow().stack())
                                    && dust == (cost == ServerConfig.CuttingFailureCost.DUST
                                        || cost == ServerConfig.CuttingFailureCost.BOTH ? 0 : 3)
                                    && mat == (cost == ServerConfig.CuttingFailureCost.MATERIALS
                                        || cost == ServerConfig.CuttingFailureCost.BOTH ? 1 : 4),
                            "Wrong frozen charge for " + cost + " dust=" + dust + " mat=" + mat);
                }
                TestSupport.releaseIfAny(h, local);
            });
        }
        TestSupport.afterTicks(h, bindAt - h.getLevel().getGameTime() + 1, () -> {
            confirmations.forEach(Runnable::run);
            h.succeed();
        });
    }

    private static int gemRarity(StationRecord r) {
        ItemStack gem = r.findRole(StationRecord.Role.TRAY, 0).orElseThrow().stack();
        return dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance.unsocketed(gem).rarity().get().ordinal();
    }
}
