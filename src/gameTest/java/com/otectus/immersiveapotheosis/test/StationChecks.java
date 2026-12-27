package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.StartS2C;
import com.otectus.immersiveapotheosis.network.StationIntentC2S;
import com.otectus.immersiveapotheosis.network.StationWorkHandler;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationInventory;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationProtection;
import com.otectus.immersiveapotheosis.world.StationRouter;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import dev.shadowsoffire.apotheosis.AdventureConfig;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import dev.shadowsoffire.apotheosis.socket.gem.UnsocketedGem;
import dev.shadowsoffire.placebo.util.EnchantmentUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;

/**
 * End-to-end 1.2.0 hands-on station verification bodies (§7.3).
 * Every operation uses real world block placement, real {@code StationRouter.handleServerUse} mark rays,
 * real {@code SEAL -> READY_ACK -> CONFIRM_BIND} handshake, real {@code InputsC2S} batches, and tray collection.
 * Zero station menus/screens are ever opened!
 */
final class StationChecks {
    enum Play { PERFECT, PARTIAL, FAIL }

    static void salvage(GameTestHelper h, boolean perfect) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:salvaging_table"));

        // Stage 4 rare swords (forces full salvage rather than short sever)
        for (int i = 0; i < 4; i++) {
            ItemStack sword = TestSupport.reforge(new ItemStack(Items.IRON_SWORD), TestSupport.rarity("rare"), RandomSource.create(10 + i));
            StationReason r = TestSupport.useRole(h, p, local, StationRecord.Role.BATCH, i, sword, false);
            h.assertTrue(r == StationReason.OK, "Batch deposit " + i + " expected OK, got " + r);
        }

        TestSupport.cancelThenBind(h, p, local, start -> {
            h.assertTrue(start.variant() == StartS2C.VARIANT_FULL, "4 rare items must use full salvage gesture");
            if (perfect) {
                List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
                TestSupport.streamInputs(h, p, start, inputs, res -> {
                    h.assertTrue(res.band() == OutcomeBand.PERFECT, "Expected PERFECT salvage, got " + res.band());
                    StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    int totalOut = countSalvageOutputs(host);
                    h.assertTrue(totalOut >= 4, "Perfect salvage produced outputs, got " + totalOut);
                    h.assertTrue(p.containerMenu == p.inventoryMenu, "No station menu opened");
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
            } else {
                // Cancel mid-work -> yields minimum outputs
                TestSupport.afterTicks(h, 5, () -> {
                    StationWorkHandler.onIntent(p, new StationIntentC2S(
                            start.header(), 99, StationIntentC2S.ACTION_CANCEL, 0, start.txId()));
                    // Force settle via controller (matches real Escape cancel)
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    int totalOut = countSalvageOutputs(host);
                    h.assertTrue(totalOut >= 1, "Interrupted salvage still yields minimum outputs, got " + totalOut);
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
            }
        });
    }

    static void shortSalvage(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:salvaging_table"));

        // Cracked gem salvages to 1..2 gem dust (summed max = 2 < default salvageMinOutputs = 4).
        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                .findFirst().orElseThrow();
        ItemStack crackedGem = GemRegistry.createGemStack(gem, Purity.CRACKED);
        StationReason r = TestSupport.useRole(h, p, local, StationRecord.Role.BATCH, 0, crackedGem, false);
        h.assertTrue(r == StationReason.OK, "Single small-output item deposit OK, got " + r);

        TestSupport.cancelThenBind(h, p, local, start -> {
            h.assertTrue(start.variant() == StartS2C.VARIANT_SHORT_SEVER,
                    "Small salvage must use SHORT_SEVER variant when shortSalvage=true");
            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Short sever completed");
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                h.assertTrue(host.readRecord().rolesOf(StationRecord.Role.BATCH).isEmpty(), "Short sever consumed the staged item");
                h.assertTrue(countSalvageOutputs(host) >= 1, "Short sever produced gem dust output");
                h.assertTrue(p.containerMenu == p.inventoryMenu, "No station menu opened during short sever");
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    static void reforge(GameTestHelper h, boolean simple, Play play) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block(simple ? "apotheosis:simple_reforging_table" : "apotheosis:reforging_table"));

        // Exact Rare II XP test (§3.1 / §7.3): give player level 30 cleanly.
        p.giveExperienceLevels(30);
        int pointsBefore = EnchantmentUtils.getTotalExperienceForLevel(p.experienceLevel) + Math.round(p.experienceProgress * p.getXpNeededForNextLevel());

        if (simple) {
            // Simple Reforging Table caps at RARE and rejects EPIC material with CAP!
            StationReason epicRes = TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("epic"), 4), true);
            h.assertTrue(epicRes == StationReason.CAP, "Simple Reforging Table rejects EPIC material with CAP, got " + epicRes);
        }

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, new ItemStack(Items.DIAMOND_SWORD), false) == StationReason.OK, "Target placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("rare"), 16), true) == StationReason.OK, "Materials placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.REBIRTH, 0, new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16), true) == StationReason.OK, "Rebirth sigils placed");
        // Choose offer slot 1 (Rare II -> costs exact 208 XP points on Simple/Full Rare II!)
        h.assertTrue(TestSupport.clickEmpty(h, p, local, StationRecord.Role.CHOICE, 1, false) == StationReason.OK, "Selected offer II");

        TestSupport.cancelThenBind(h, p, local, start -> {
            int pointsAfterBind = EnchantmentUtils.getTotalExperienceForLevel(p.experienceLevel) + Math.round(p.experienceProgress * p.getXpNeededForNextLevel());
            int xpSpent = pointsBefore - pointsAfterBind;
            h.assertTrue(xpSpent == 208, "Rare II must spend exact 208 XP points at bind, spent=" + xpSpent);

            StationHost station = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
            StationRecord bound = station.readRecord();
            h.assertTrue(bound.tx() != null && bound.tx().id().equals(start.txId())
                    && p.getUUID().equals(bound.owner()), "Expected paid reforge belonging to the operator");
            ItemStack paid = bound.tx().copyOutcome();

            if (play == Play.FAIL) {
                // Interrupt after paid bind -> original item delivered in TRAY:0, cost remains spent!
                TestSupport.afterTicks(h, 5, () -> {
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    StationRecord rec = host.readRecord();
                    h.assertTrue(rec.phase() == StationRecord.Phase.OUTPUT, "Failed paid reforge moves original item to OUTPUT tray");
                    ItemStack tray = rec.findRole(StationRecord.Role.TRAY, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                    h.assertTrue(tray.is(Items.DIAMOND_SWORD) && !AffixHelper.hasAffixes(tray),
                            "Failed reforge delivers original un-affixed sword safely in TRAY:0");
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
                return;
            }

            List<WorkInput> inputs = TestSupport.referenceInputs(start, play == Play.PARTIAL);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                if (play == Play.PERFECT) {
                    h.assertTrue(res.band() == OutcomeBand.PERFECT, "Expected PERFECT reforge, got " + res.band());
                } else {
                    h.assertTrue(res.band() == OutcomeBand.WEAK || res.band() == OutcomeBand.FRAYED,
                            "Expected WEAK/FRAYED partial reforge, got " + res.band());
                }
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack tray = host.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(tray.is(Items.DIAMOND_SWORD) && AffixHelper.hasAffixes(tray),
                        "Reforged affixed sword waiting in tray");
                StationRecord ready = host.readRecord();
                h.assertTrue(start.txId().equals(res.txId()) && start.txId().equals(ready.lastTx())
                                && bound.incarnation().equals(ready.incarnation()) && ready.tx() == null
                                && ready.phase() == StationRecord.Phase.OUTPUT && p.getUUID().equals(ready.owner()),
                        "Wrong transaction or owner " + collectionState(host, p));
                h.assertTrue(play != Play.PERFECT || StationInventory.exactMatch(paid, tray),
                        "Perfect roll changed between bind and tray " + signature(host, paid) + " -> " + signature(host, tray));
                collectReforge(h, p, host, tray, pointsAfterBind);
                h.assertTrue(p.containerMenu == p.inventoryMenu, "No station menu opened");
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    private static String signature(StationHost host, ItemStack stack) {
        if (stack.isEmpty()) return "-";
        return stack + "#" + Integer.toHexString(stack.saveOptional(host.level().registryAccess()).hashCode())
                + (stack.is(Items.DIAMOND_SWORD) ? "/sockets=" + SocketHelper.getSockets(stack) : "");
    }

    private static String collectionState(StationHost host, FakePlayer p) {
        StationRecord r = host.readRecord();
        return "pos=" + host.pos() + " tick=" + host.level().getGameTime() + " actor=" + p.getUUID()
                + " owner=" + r.owner() + "/" + r.ownerUntil() + " last=" + r.lastTx() + " " + r.phase()
                + " rev=" + r.revision() + " tray=" + r.rolesOf(StationRecord.Role.TRAY).stream()
                .limit(3).map(e -> signature(host, e.stack())).toList()
                + " native=" + host.copyNativeSlots().stream().limit(4).map(s -> signature(host, s)).toList()
                + " hand=" + signature(host, p.getMainHandItem()) + " bag=" + p.getInventory().items.stream()
                .filter(s -> !s.isEmpty()).limit(5).map(s -> signature(host, s)).toList()
                + " ground=" + groundSwords(host);
    }

    private static int groundSwords(StationHost host) {
        return host.level().getEntitiesOfClass(ItemEntity.class, new AABB(host.pos()).inflate(2),
                e -> e.getItem().is(Items.DIAMOND_SWORD)).size();
    }

    private static void collectReforge(GameTestHelper h, FakePlayer p, StationHost host, ItemStack tray, int xp) {
        StationRecord r = host.readRecord();
        var zone = StationLayout.zones(host.kind(), r.phase(), 0, 0).stream()
                .filter(z -> z.role() == StationRecord.Role.TRAY).findFirst().orElseThrow();
        var hit = StationRay.zoneWorldCenter(host.pos(), r.facing(), zone);
        String before = collectionState(host, p);
        h.assertTrue(p.getMainHandItem().isEmpty() && p.getInventory().countItem(Items.DIAMOND_SWORD) == 0
                        && r.rolesOf(StationRecord.Role.TRAY).size() == 1 && groundSwords(host) == 0,
                "Expected one tray sword before retrieval " + before);
        if (host.kind() == StationKind.SIMPLE_REFORGING) {
            // Recreate the gravel column seen in the failed ApothicCurios fixture. A denied use must
            // leave the exact paid roll in escrow. Only the test-created obstruction is removed.
            BlockPos foot = TestSupport.TABLE.south();
            h.setBlock(foot, Blocks.GRAVEL);
            h.setBlock(foot.above(), Blocks.GRAVEL);
            StationReason blocked = StationRouter.handleServerUse(host.level(), p, host.pos(), host.state(),
                    host.kind(), Direction.UP, hit, true, false);
            StationRecord held = host.readRecord();
            h.assertTrue(blocked == StationReason.BLOCKED && held.revision() == r.revision()
                            && held.phase() == StationRecord.Phase.OUTPUT && r.lastTx().equals(held.lastTx())
                            && StationInventory.exactMatch(tray, held.findRole(StationRecord.Role.TRAY, 0).orElseThrow().stack())
                            && p.getInventory().countItem(Items.DIAMOND_SWORD) == 0 && groundSwords(host) == 0,
                    "Occluded collection must leave paid roll untouched " + blocked + " " + collectionState(host, p));
            h.setBlock(foot.above(), Blocks.AIR);
            h.setBlock(foot, Blocks.AIR);
        } else {
            // No free slot, then only a non-selected slot available. Exercise the inventory path
            // independently of the first-hand delivery used for Simple Reforging.
            var slots = p.getInventory().items;
            for (int i = 0; i < slots.size(); i++) slots.set(i, new ItemStack(Items.STONE, 64));
            StationReason full = StationRouter.handleServerUse(host.level(), p, host.pos(), host.state(),
                    host.kind(), Direction.UP, hit, true, false);
            StationRecord held = host.readRecord();
            h.assertTrue(full == StationReason.INVENTORY_FULL && held.revision() == r.revision()
                            && r.lastTx().equals(held.lastTx()) && held.rolesOf(StationRecord.Role.TRAY).size() == 1
                            && StationInventory.exactMatch(tray, held.findRole(StationRecord.Role.TRAY, 0).orElseThrow().stack())
                            && slots.stream().allMatch(item -> item.is(Items.STONE) && item.getCount() == 64)
                            && groundSwords(host) == 0, "Full inventory changed property " + full + " " + collectionState(host, p));
            slots.set(20, ItemStack.EMPTY);
        }
        // Replay the same physical hit with an empty hand, without erasing a delivered item in the fixture.
        for (int attempt = 0; attempt < 2; attempt++) {
            if (attempt == 1) {
                p.getInventory().selected = 1;
                if (host.kind() == StationKind.REFORGING) p.getInventory().items.set(1, ItemStack.EMPTY);
            }
            boolean los = StationRay.verifyLineOfSight(p, host.pos(), hit, StationProtection.effectiveReach(p));
            StationReason reason = StationRouter.handleServerUse(host.level(), p, host.pos(), host.state(),
                    host.kind(), Direction.UP, hit, true, false);
            StationRecord after = host.readRecord();
            h.assertTrue((attempt != 0 || reason == StationReason.OK) && !after.hasOutputTray()
                            && r.lastTx().equals(after.lastTx()) && after.tx() == null
                            && StationInventory.exactMatch(p.getInventory().items.get(
                                    host.kind() == StationKind.SIMPLE_REFORGING ? 0 : 20), tray)
                            && p.getInventory().countItem(Items.DIAMOND_SWORD) == 1
                            && p.getInventory().items.stream().filter(item -> StationInventory.exactMatch(item, tray)).count() == 1
                            && host.copyNativeSlots().stream().noneMatch(item -> item.is(Items.DIAMOND_SWORD))
                            && after.roles().stream().noneMatch(e -> e.stack().is(Items.DIAMOND_SWORD))
                            && groundSwords(host) == 0 && xp == EnchantmentUtils.getTotalExperienceForLevel(p.experienceLevel)
                            + Math.round(p.experienceProgress * p.getXpNeededForNextLevel()),
                    "Collection " + attempt + " " + reason + " los=" + los + " before " + before
                            + " after " + collectionState(host, p));
        }
    }

    static void cut(GameTestHelper h, boolean perfect) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));

        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CHIPPED.ordinal())
                .findFirst().orElseThrow();
        ItemStack g1 = GemRegistry.createGemStack(gem, Purity.CHIPPED);
        ItemStack g2 = GemRegistry.createGemStack(gem, Purity.CHIPPED);

        // Exact 3 dust: Chipped -> Flawed costs 3 dust + 3 timeworn_fabric; Perfect 50% refund = floor(3 * 0.5) = 1 -> net 2 spent (1 left)!
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, g1, false) == StationReason.OK, "Gem 1 placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, g2, false) == StationReason.OK, "Twin gem placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Apoth.Items.GEM_DUST.value(), 3), true) == StationReason.OK, "3 dust placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("uncommon"), 4), true) == StationReason.OK, "Materials placed");

        TestSupport.cancelThenBind(h, p, local, start -> {
            if (!perfect) {
                TestSupport.afterTicks(h, 5, () -> {
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    StationRecord rec = host.readRecord();
                    h.assertTrue(rec.findRole(StationRecord.Role.GEM, 0).isPresent()
                                    && rec.findRole(StationRecord.Role.TWIN, 0).isPresent(),
                            "Failed cut MUST preserve both gems!");
                    int dustLeft = rec.findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0);
                    h.assertTrue(dustLeft == 0, "BOTH failure cost spent 3 dust, left=" + dustLeft);
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
                return;
            }

            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.band() == OutcomeBand.PERFECT, "Expected PERFECT cut, got " + res.band());
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                StationRecord rec = host.readRecord();
                ItemStack outGem = rec.findRole(StationRecord.Role.TRAY, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(!outGem.isEmpty() && UnsocketedGem.of(outGem).purity() == Purity.FLAWED,
                        "Cut gem upgraded from Chipped(1) to Flawed(2)");
                int dustLeft = rec.findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0);
                h.assertTrue(dustLeft == 1, "3 dust with 50% Perfect refund must leave 1 dust (net 2 spent), got " + dustLeft);
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    /** Verifies Apotheosis 8.x data-driven PurityUpgradeRecipe lower-tier material alternatives (Chipped with 9 common materials). */
    static void cutLowerTierMaterial(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));

        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CHIPPED.ordinal())
                .findFirst().orElseThrow();
        ItemStack g1 = GemRegistry.createGemStack(gem, Purity.CHIPPED);
        ItemStack g2 = GemRegistry.createGemStack(gem, Purity.CHIPPED);

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, g1, false) == StationReason.OK, "Gem 1 placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, g2, false) == StationReason.OK, "Twin placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Apoth.Items.GEM_DUST.value(), 3), true) == StationReason.OK, "3 dust placed");
        // Chipped purity_upgrade accepts 9 mysterious_scrap_metal (common material) as an alternative to 3 timeworn_fabric.
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("common"), 10), true) == StationReason.OK, "10 common mats placed");

        TestSupport.cancelThenBind(h, p, local, start -> {
            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.band() == OutcomeBand.PERFECT, "Expected PERFECT lower-tier cut, got " + res.band());
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                StationRecord rec = host.readRecord();
                ItemStack outGem = rec.findRole(StationRecord.Role.TRAY, 0).map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(!outGem.isEmpty() && UnsocketedGem.of(outGem).purity() == Purity.FLAWED,
                        "Cut gem upgraded from Chipped to Flawed via 9 common materials");
                int matLeft = rec.findRole(StationRecord.Role.MATERIAL, 0).map(e -> e.stack().getCount()).orElse(0);
                h.assertTrue(matLeft == 1, "10 common mats - 9 cost must leave 1, got " + matLeft);
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    static void augment(GameTestHelper h, boolean reroll, boolean interruptAfterPaid) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:augmenting_table"));

        ItemStack sword = TestSupport.reforge(new ItemStack(Items.DIAMOND_SWORD), TestSupport.rarity("epic"), RandomSource.create(77));
        List<AffixInstance> beforeAffixes = AugmentingMenu.computeItemAffixes(sword);
        h.assertTrue(!beforeAffixes.isEmpty(), "Epic sword has eligible affixes");
        float beforeLevel = beforeAffixes.get(0).level();
        var beforeId = beforeAffixes.get(0).affix().getId();

        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, sword, false) == StationReason.OK, "Target placed");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.ENHANCEMENT, 0, new ItemStack(Apoth.Items.SIGIL_OF_ENHANCEMENT.value(), 8), true) == StationReason.OK, "Enhancement sigils placed");
        h.assertTrue(TestSupport.clickEmpty(h, p, local, StationRecord.Role.AFFIX, 0, false) == StationReason.OK, "Selected affix 0");
        h.assertTrue(TestSupport.clickEmpty(h, p, local, StationRecord.Role.MODE, reroll ? 1 : 0, false) == StationReason.OK, "Selected mode");

        // Apotheosis 8.x AugmentingMenu requires XP levels in addition to Sigils of Enhancement.
        int requiredLevels = reroll ? AdventureConfig.rerollLevelCost : AdventureConfig.upgradeLevelCost;
        if (requiredLevels > 0) {
            StationReason lowLevel = TestSupport.clickEmpty(h, p, local, StationRecord.Role.SEAL, 0, false);
            h.assertTrue(lowLevel == StationReason.LOW_LEVEL, "Insufficient XP rejected with LOW_LEVEL, got " + lowLevel);
            p.giveExperienceLevels(requiredLevels + 25);
        }
        int expectedXpPoints = EnchantmentUtils.getTotalExperienceForLevel(requiredLevels);
        int pointsBefore = EnchantmentUtils.getTotalExperienceForLevel(p.experienceLevel)
                + Math.round(p.experienceProgress * p.getXpNeededForNextLevel());

        TestSupport.cancelThenBind(h, p, local, start -> {
            StationHost boundHost = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
            int expectedCost = reroll ? AdventureConfig.rerollSigilCost : AdventureConfig.upgradeSigilCost;
            h.assertTrue(boundHost.getNativeCopy(0).getCount() == 8 - expectedCost,
                    "Exact sigil cost spent at bind (" + expectedCost + ")");
            int pointsAfter = EnchantmentUtils.getTotalExperienceForLevel(p.experienceLevel)
                    + Math.round(p.experienceProgress * p.getXpNeededForNextLevel());
            h.assertTrue(pointsBefore - pointsAfter == expectedXpPoints,
                    "Exact XP spent at bind (" + expectedXpPoints + "), actual=" + (pointsBefore - pointsAfter));

            if (interruptAfterPaid) {
                TestSupport.afterTicks(h, 5, () -> {
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationHost afterHost = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    ItemStack out = afterHost.readRecord().findRole(StationRecord.Role.TRAY, 0)
                            .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                    h.assertTrue(out.is(Items.DIAMOND_SWORD), "Paid augment result MUST be delivered even on interruption!");
                    var affixes = AugmentingMenu.computeItemAffixes(out);
                    boolean applied = reroll
                            ? affixes.stream().noneMatch(a -> a.affix().getId().equals(beforeId))
                            : affixes.stream().anyMatch(a -> a.affix().getId().equals(beforeId) && a.level() > beforeLevel);
                    h.assertTrue(applied && affixes.size() == beforeAffixes.size(), "Paid affix change must survive");
                    var tx = afterHost.readRecord().lastTx();
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    var replay = afterHost.readRecord();
                    h.assertTrue(start.txId().equals(tx) && tx.equals(replay.lastTx())
                                    && replay.rolesOf(StationRecord.Role.TRAY).size() == 1
                                    && ItemStack.matches(out, replay.findRole(StationRecord.Role.TRAY, 0).orElseThrow().stack())
                                    && afterHost.getNativeCopy(0).getCount() == 8 - expectedCost,
                            "Repeated interruption cannot roll or charge twice");
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
                return;
            }

            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Augment completed");
                StationHost afterHost = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack out = afterHost.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(out.is(Items.DIAMOND_SWORD), "Augmented sword waiting in tray");
                List<AffixInstance> afterAffixes = AugmentingMenu.computeItemAffixes(out);
                if (reroll) {
                    boolean changed = afterAffixes.stream().noneMatch(a -> a.affix().getId().equals(beforeId));
                    h.assertTrue(changed, "Reroll replaced the selected affix");
                } else {
                    float afterLevel = afterAffixes.stream()
                            .filter(a -> a.affix().getId().equals(beforeId))
                            .findFirst().map(AffixInstance::level).orElse(0F);
                    h.assertTrue(afterLevel > beforeLevel, "Upgrade increased affix level: " + beforeLevel + " -> " + afterLevel);
                }
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    static void socket(GameTestHelper h, boolean succeed) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        SocketHelper.setSockets(sword, 1);
        ItemStack gem = TestSupport.findCompatibleGem(h, sword);
        h.assertTrue(!gem.isEmpty(), "Found compatible gem for diamond sword");

        // Opt-in via right mark gem first, then base sword on left mark!
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, gem.copy(), false) == StationReason.OK, "Gem placed on right mark");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, sword.copy(), false) == StationReason.OK, "Base sword placed on left mark");

        TestSupport.cancelThenBind(h, p, local, start -> {
            if (!succeed) {
                TestSupport.afterTicks(h, 5, () -> {
                    com.otectus.immersiveapotheosis.station.StationController.interruptPlayer(
                            h.getLevel().getServer(), p.getUUID(), StationReason.INTERRUPTED);
                    StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                    StationRecord rec = host.readRecord();
                    h.assertTrue(rec.findRole(StationRecord.Role.BASE, 0).isPresent()
                            && rec.findRole(StationRecord.Role.ADDITION, 0).isPresent(),
                            "Failed/interrupted socket leaves both base and gem recoverable");
                    TestSupport.releaseIfAny(h, local);
                    h.succeed();
                });
                return;
            }

            List<WorkInput> inputs = TestSupport.referenceInputs(start, false);
            TestSupport.streamInputs(h, p, start, inputs, res -> {
                h.assertTrue(res.disposition() == ResolvedS2C.DISP_COMPLETED, "Socketing completed");
                StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
                ItemStack out = host.readRecord().findRole(StationRecord.Role.TRAY, 0)
                        .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
                h.assertTrue(out.is(Items.DIAMOND_SWORD) && SocketHelper.getGems(out).streamValidGems().count() == 1,
                        "Socketed sword has 1 valid gem in TRAY:0");
                TestSupport.releaseIfAny(h, local);
                h.succeed();
            });
        });
    }

    static void cancelDuringArmingIsFree(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:gem_cutting_table"));

        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                .findFirst().orElseThrow();
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.GEM, 0, GemRegistry.createGemStack(gem, Purity.CRACKED), false) == StationReason.OK, "Gem 1");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TWIN, 0, GemRegistry.createGemStack(gem, Purity.CRACKED), false) == StationReason.OK, "Gem 2");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.DUST, 0, new ItemStack(Apoth.Items.GEM_DUST.value(), 10), true) == StationReason.OK, "Dust");
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.MATERIAL, 0, new ItemStack(TestSupport.material("common"), 4), true) == StationReason.OK, "Mats");

        h.assertTrue(TestSupport.clickEmpty(h, p, local, StationRecord.Role.SEAL, 0, false) == StationReason.OK, "Armed");
        OwnerViewS2C armed = TestSupport.last(p, OwnerViewS2C.class);
        h.assertTrue(armed != null && armed.phase() == StationRecord.Phase.ARMING, "In ARMING phase");

        // Cancel during ARMING -> completely free!
        StationWorkHandler.onIntent(p, new StationIntentC2S(
                armed.header(), armed.nextIntent(), StationIntentC2S.ACTION_CANCEL, 0, armed.quoteId()));

        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
        StationRecord rec = host.readRecord();
        h.assertTrue(rec.phase() == StationRecord.Phase.STAGED || rec.phase() == StationRecord.Phase.READY,
                "Disarmed cleanly back to STAGED/READY, got " + rec.phase());
        h.assertTrue(rec.findRole(StationRecord.Role.DUST, 0).map(e -> e.stack().getCount()).orElse(0) == 10,
                "Arming cancel spent ZERO dust");
        TestSupport.releaseIfAny(h, local);
        h.succeed();
    }

    private static int countSalvageOutputs(StationHost host) {
        int total = 0;
        for (int i = 0; i < host.nativeSlotCount(); i++) total += host.getNativeCopy(i).getCount();
        for (StationRecord.RoleEntry e : host.readRecord().rolesOf(StationRecord.Role.TRAY)) total += e.stack().getCount();
        for (StationRecord.RoleEntry e : host.readRecord().rolesOf(StationRecord.Role.OVERFLOW)) total += e.stack().getCount();
        return total;
    }

    private StationChecks() {}
}
