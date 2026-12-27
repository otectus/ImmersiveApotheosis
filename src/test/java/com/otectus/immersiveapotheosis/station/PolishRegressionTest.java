package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.client.StationArt;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure JUnit regressions covering P0/P1 polish audit fixes:
 * non-negative Quote.Entry VarInt safety, WORK_TIMEOUT wire ID preservation, and stage-driven tool selection.
 */
class PolishRegressionTest {

    @Test
    void quoteEntryClampsNegativeCountsToPreventOwnerViewEncodeCrash() {
        Quote.Entry e = new Quote.Entry(
                -1, ResourceLocation.fromNamespaceAndPath("apotheosis", "withdrawal"), null,
                -2, -3, -4, -5, -6, true, -1, -2, -1, -1, List.of());
        assertEquals(0, e.index());
        assertEquals(0, e.matCost());
        assertEquals(0, e.sigilCost());
        assertEquals(0, e.dustCost());
        assertEquals(0, e.requiredLevel());
        assertEquals(0, e.pointsCost());
        assertEquals(0, e.sockets());
        assertEquals(0, e.alternatives());
        assertEquals(0, e.minYield());
        assertEquals(0, e.maxYield());
    }

    @Test
    void workTimeoutPreservesFrozenWireIdsZeroThroughFortyNine() {
        assertEquals(0, StationReason.OK.wireId());
        assertEquals(49, StationReason.EMPTY_OUTPUT.wireId());
        assertEquals(50, StationReason.WORK_TIMEOUT.wireId());
        assertEquals(StationReason.WORK_TIMEOUT, StationReason.byWireId(50));
    }

    @Test
    void stageDrivenToolSelectionCoversTongsBellowsStylusWheelPolisherAndSigils() {
        assertEquals(StationArt.Tool.CUTTER, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.CUT_SEAMS, 1));
        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.EXTRACT_COMPONENTS, 1));
        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.EXTRACT_COMPONENTS, 0));

        assertEquals(StationArt.Tool.BELLOWS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.HEAT_BINDINGS, 0));
        assertEquals(StationArt.Tool.HAMMER, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.STRIKE_ANCHORS, 1));
        assertEquals(StationArt.Tool.BELLOWS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.STRIKE_ANCHORS, 2));
        assertEquals(StationArt.Tool.STYLUS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.TRACE_SEAL, 1));

        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.ALIGN_FACETS, 2));
        assertEquals(StationArt.Tool.WHEEL, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.GRIND_FACETS, 1));
        assertEquals(StationArt.Tool.POLISHER, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.POLISH_FACETS, 0));

        assertEquals(StationArt.Tool.PRESS, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.SOCKET, WorkStage.BEND_PRONGS, 1));
        assertEquals(StationArt.Tool.PULLER, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.WITHDRAW, WorkStage.BEND_PRONGS, 1));
        assertEquals(StationArt.Tool.STAMP, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.UNNAME, WorkStage.BEND_PRONGS, 1));
    }

    @Test
    void gemCuttingQuadFilterStripsSurfaceClutterAndPreservesTableBase() {
        assertFalse(StationArt.protrudesAboveTabletop(quadWithYs(0.0F, 0.75F, 0.75F, 0.0F)), "Table legs kept");
        assertFalse(StationArt.protrudesAboveTabletop(quadWithYs(1.0F, 1.0F, 1.0F, 1.0F)), "Flat y=16 tabletop kept");
        assertFalse(StationArt.protrudesAboveTabletop(quadWithYs(13.75F / 16F, 14.25F / 16F, 14.25F / 16F, 13.75F / 16F)), "Drawer pull kept");
        assertTrue(StationArt.protrudesAboveTabletop(quadWithYs(1.0F, 17.0F / 16F, 17.0F / 16F, 1.0F)), "Magnifying glass / shears stripped");
        assertTrue(StationArt.protrudesAboveTabletop(quadWithYs(15.5F / 16F, 16.5F / 16F, 16.5F / 16F, 15.5F / 16F)), "Surface emerald / shards stripped");
    }

    @Test
    void hammerSlamsDownwardFromWindupThroughImpactAndRebound() {
        StationArt.HammerPose windup = StationArt.hammerPose(true, 0.80F, 0.0F, 9999L, false);
        assertFalse(windup.slamming());
        assertTrue(windup.lift() > 2.5, "Windup lifts hammer overhead");
        assertTrue(windup.angleDeg() < 60.0F, "Windup cocks head back");

        StationArt.HammerPose start = StationArt.hammerPose(false, 0.0F, 0.80F, 0L, false);
        StationArt.HammerPose mid = StationArt.hammerPose(false, 0.0F, 0.80F, 50L, false);
        StationArt.HammerPose impact = StationArt.hammerPose(false, 0.0F, 0.80F, StationArt.HAMMER_DOWNSWING_MS, false);
        StationArt.HammerPose hold = StationArt.hammerPose(false, 0.0F, 0.80F, StationArt.HAMMER_IMPACT_HOLD_MS, false);
        StationArt.HammerPose rebound = StationArt.hammerPose(false, 0.0F, 0.80F, 210L, false);
        StationArt.HammerPose done = StationArt.hammerPose(false, 0.0F, 0.80F, StationArt.HAMMER_SLAM_MS, false);

        assertTrue(start.slamming() && start.impactLocked());
        assertTrue(mid.lift() < start.lift() && impact.lift() < mid.lift(), "Hammer descends continuously during downswing");
        assertEquals(0.22, impact.lift(), 1e-4, "Hammer strikes flush at impact");
        assertTrue(impact.angleDeg() > 90.0F, "Hammer drives forward past 90 degrees on impact");
        assertTrue(hold.slamming() && hold.impactLocked() && hold.lift() < 0.35, "Hammer holds planted briefly on stud");
        assertTrue(rebound.slamming() && !rebound.impactLocked() && rebound.lift() > hold.lift(), "Hammer rebounds cleanly");
        assertFalse(done.slamming());
        assertEquals(0.85, done.lift(), 1e-4);
        assertEquals(90.0F, done.angleDeg(), 1e-4F);
    }

    @Test
    void workingConsumableSlotsSitOutsideActiveWorkRingAndInsideTabletop() {
        record Case(StationKind kind, StationRecord.Role role) {}
        List<Case> cases = List.of(
                new Case(StationKind.SIMPLE_REFORGING, StationRecord.Role.MATERIAL),
                new Case(StationKind.SIMPLE_REFORGING, StationRecord.Role.REBIRTH),
                new Case(StationKind.REFORGING, StationRecord.Role.MATERIAL),
                new Case(StationKind.REFORGING, StationRecord.Role.REBIRTH),
                new Case(StationKind.GEM_CUTTING, StationRecord.Role.TWIN),
                new Case(StationKind.GEM_CUTTING, StationRecord.Role.DUST),
                new Case(StationKind.GEM_CUTTING, StationRecord.Role.MATERIAL),
                new Case(StationKind.AUGMENTING, StationRecord.Role.ENHANCEMENT)
        );
        for (Case c : cases) {
            double[] slot = StationScene.workingConsumableSlot(c.kind(), c.role());
            assertNotNull(slot, "Expected parked corner slot for " + c);
            double dist = Math.hypot(slot[0] - 8.0, slot[1] - 8.0);
            assertTrue(dist > 7.5, "Consumable " + c + " overlaps circular work ring: dist=" + dist);
            assertTrue(slot[0] >= 1.5 && slot[0] <= 14.5 && slot[1] >= 1.5 && slot[1] <= 14.5);
        }
    }

    private static int[] quadWithYs(float y0, float y1, float y2, float y3) {
        int[] v = new int[32];
        float[] ys = {y0, y1, y2, y3};
        for (int i = 0; i < 4; i++) v[i * 8 + 1] = Float.floatToRawIntBits(ys[i]);
        return v;
    }
}
