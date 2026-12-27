package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * End-to-end hands-on station GameTests across all six 1.2.0 station families (§7.3).
 * Operates strictly via world marks, protocol 3.3 handshakes, and batched gestures with zero station menus opened.
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StationGameTests {
    private static final int RUN = 1600;

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void paidRerollSurvivesRepeatedInterruption(GameTestHelper h) {
        StationChecks.augment(h, true, true);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void simpleReforgeInterruptKeepsOriginalAndChargesOnce(GameTestHelper h) {
        StationChecks.reforge(h, true, StationChecks.Play.FAIL);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void perfectSalvageYieldsApotheosisMaximum(GameTestHelper h) {
        StationChecks.salvage(h, true);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void interruptedSalvageYieldsApotheosisMinimum(GameTestHelper h) {
        StationChecks.salvage(h, false);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void smallSalvageUsesShortSever(GameTestHelper h) {
        StationChecks.shortSalvage(h);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void simpleReforgePerfectSpendsExact208XpAndKeepsRoll(GameTestHelper h) {
        StationChecks.reforge(h, true, StationChecks.Play.PERFECT);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void fullReforgePerfectKeepsRoll(GameTestHelper h) {
        StationChecks.reforge(h, false, StationChecks.Play.PERFECT);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void partialReforgeOnlyWeakensTheRoll(GameTestHelper h) {
        StationChecks.reforge(h, false, StationChecks.Play.PARTIAL);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void failedPaidReforgeDeliversOriginalItemInTray(GameTestHelper h) {
        StationChecks.reforge(h, false, StationChecks.Play.FAIL);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void perfectCutUpgradesAndRefundsHalfDust(GameTestHelper h) {
        StationChecks.cut(h, true);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void failedCutKeepsBothGems(GameTestHelper h) {
        StationChecks.cut(h, false);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void purityUpgradeAcceptsLowerTierMaterialAlternative(GameTestHelper h) {
        StationChecks.cutLowerTierMaterial(h);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void augmentUpgradeLevelsAffix(GameTestHelper h) {
        StationChecks.augment(h, false, false);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void augmentRerollReplacesAffix(GameTestHelper h) {
        StationChecks.augment(h, true, false);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void augmentInterruptedDeliversPaidResult(GameTestHelper h) {
        StationChecks.augment(h, false, true);
    }

    @GameTest(template = "empty", timeoutTicks = RUN)
    public static void goodSettingSocketsTheGem(GameTestHelper h) {
        StationChecks.socket(h, true);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void failedSettingReturnsTheGem(GameTestHelper h) {
        StationChecks.socket(h, false);
    }

    @GameTest(template = "empty")
    public static void cancellingDuringArmingIsFree(GameTestHelper h) {
        StationChecks.cancelDuringArmingIsFree(h);
    }
}
