package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.bridge.tanning.LeatherSalvage;
import com.otectus.immersiveapotheosis.category.JewelryGemBonuses;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.config.StationPolicy;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.station.StationRules;
import com.otectus.immersiveapotheosis.world.StationCodec;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Policy sync, reload idempotency, migration safeguard, and quarantine GameTests (§5 5A–5B & §7.4).
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PolicyAndMigrationGameTests {

    @GameTest(template = "empty", batch = "policy_mutating")
    public static void policyLiveReloadBumpsEpochAndEnforcesTriStateInheritance(GameTestHelper h) {
        long beforeEpoch = StationController.ruleEpoch();
        StationPolicy.applyLiveReload(h.getLevel().getServer(), "test_reload");
        h.assertTrue(StationController.ruleEpoch() == beforeEpoch + 1, "Live reload bumped rule epoch");

        try {
            ServerConfig.setTestOverride(ServerConfig.PERFORMED_REFORGING, false);
            ServerConfig.setTestOverride(ServerConfig.PERFORMED_SIMPLE_REFORGING, ServerConfig.TriState.INHERIT);
            h.assertTrue(!StationRules.handsOnActive(StationKind.SIMPLE_REFORGING), "INHERIT follows full=false");

            ServerConfig.setTestOverride(ServerConfig.PERFORMED_SIMPLE_REFORGING, ServerConfig.TriState.ON);
            h.assertTrue(StationRules.handsOnActive(StationKind.SIMPLE_REFORGING), "Explicit ON overrides full=false");

            ServerConfig.setTestOverride(ServerConfig.PERFORMED_REFORGING, true);
            ServerConfig.setTestOverride(ServerConfig.PERFORMED_SIMPLE_REFORGING, ServerConfig.TriState.OFF);
            h.assertTrue(!StationRules.handsOnActive(StationKind.SIMPLE_REFORGING), "Explicit OFF overrides full=true");
        } finally {
            ServerConfig.clearTestOverride(ServerConfig.PERFORMED_REFORGING);
            ServerConfig.clearTestOverride(ServerConfig.PERFORMED_SIMPLE_REFORGING);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "policy_mutating")
    public static void leatherSalvageIsIdempotentAndRestoresOriginalsOnToggleOff(GameTestHelper h) {
        if (!BridgeBootstrap.active("immersive_tanning")) {
            h.succeed();
            return;
        }
        ResourceLocation horseId = ResourceLocation.fromNamespaceAndPath("apotheosis", "salvaging/other/leather_horse_armor");
        SalvagingRecipe recipe = h.getLevel().getRecipeManager().byKey(horseId)
                .map(holder -> holder.value())
                .filter(r -> r instanceof SalvagingRecipe).map(r -> (SalvagingRecipe) r).orElse(null);
        h.assertTrue(recipe != null, "leather_horse_armor recipe exists");

        // Re-running rewrite twice keeps the exact same recipe object and stays idempotent.
        LeatherSalvage.rewrite(h.getLevel().getRecipeManager(), h.getLevel().registryAccess());
        SalvagingRecipe afterTwice = h.getLevel().getRecipeManager().byKey(horseId)
                .map(holder -> holder.value())
                .filter(r -> r instanceof SalvagingRecipe).map(r -> (SalvagingRecipe) r).orElse(null);
        h.assertTrue(recipe == afterTwice, "LeatherSalvage mutates outputs in place without replacing recipe identity (D12)");

        try {
            ServerConfig.setTestOverride(ServerConfig.BINDING_LEATHER_SALVAGE, false);
            LeatherSalvage.rewrite(h.getLevel().getRecipeManager(), h.getLevel().registryAccess());
            ResourceLocation restored = BuiltInRegistries.ITEM.getKey(recipe.getOutputs().get(0).stack().getItem());
            h.assertTrue(ResourceLocation.withDefaultNamespace("leather").equals(restored),
                    "Toggling OFF restores original minecraft:leather output, got " + restored);
        } finally {
            ServerConfig.clearTestOverride(ServerConfig.BINDING_LEATHER_SALVAGE);
            LeatherSalvage.rewrite(h.getLevel().getRecipeManager(), h.getLevel().registryAccess());
        }
        ResourceLocation reapplied = BuiltInRegistries.ITEM.getKey(recipe.getOutputs().get(0).stack().getItem());
        h.assertTrue(ResourceLocation.fromNamespaceAndPath("immersive_tanning", "binding_leather").equals(reapplied),
                "Toggling back ON re-applies binding_leather cleanly");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void jewelryGemBonusesUseTypedAccessorWithoutFailure(GameTestHelper h) {
        h.assertTrue(!JewelryGemBonuses.hasFailure(), "GemBonusAccessor ran cleanly: " + JewelryGemBonuses.status());
        h.assertTrue(JewelryGemBonuses.gemCount() > 0 && JewelryGemBonuses.borrowedCount() > 0,
                "Gems loaded and borrowed jewelry bonuses: " + JewelryGemBonuses.status());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void corruptOrFutureSchemaRecordQuarantinesSafelyWithoutDataLoss(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:reforging_table"));
        BlockPos abs = h.absolutePos(local);

        // Inject a synthetic future-schema record directly into ForgeData -> must quarantine safely!
        StationHost host = StationHosts.resolveOrCreate(h.getLevel(), abs).orElseThrow();
        CompoundTag future = new CompoundTag();
        future.putInt("Schema", 99);
        future.putString("Kind", "reforging");
        host.blockEntity().getPersistentData().put(StationRecord.NBT_KEY, future);

        StationRecord decoded = host.readRecord();
        h.assertTrue(decoded.isQuarantined(), "Unknown future schema must enter QUARANTINED phase");

        // Normal player interaction must be refused with FAULT!
        StationReason res = TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, new ItemStack(Items.IRON_SWORD), false);
        h.assertTrue(res == StationReason.FAULT, "Quarantined host refuses player interaction with FAULT, got " + res);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void pristineNative111TileStagesAndDrainsCleanly(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, TestSupport.block("apotheosis:reforging_table"));
        BlockPos abs = h.absolutePos(local);

        // Pristine native tile has NO immersive_apotheosis:station key.
        StationHost host = StationHosts.resolveExisting(h.getLevel(), abs).orElseThrow();
        h.assertTrue(!host.hasPersistedRecord(), "Pristine 1.1.1-style tile has no custom station record");

        // Stage one item, then retrieve via return rim -> record cleared cleanly back to pristine native state!
        h.assertTrue(TestSupport.useRole(h, p, local, StationRecord.Role.TARGET, 0, new ItemStack(Items.IRON_SWORD), false) == StationReason.OK, "Staged");
        h.assertTrue(host.hasPersistedRecord(), "Active staged host writes record");
        h.assertTrue(TestSupport.clickEmpty(h, p, local, StationRecord.Role.RETURN, 0, false) == StationReason.OK, "Returned");
        h.assertTrue(!host.hasPersistedRecord() && !host.hasAnyNativeItems(),
                "Drained host clears custom record cleanly");
        h.succeed();
    }
}
