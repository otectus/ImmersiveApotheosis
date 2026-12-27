package com.otectus.immersiveapotheosis.minigame;

import com.otectus.immersiveapotheosis.testsupport.WorkAutoplay;
import com.otectus.immersiveapotheosis.testsupport.WorldGestureDriver;

import com.otectus.immersiveapotheosis.session.WorkClock;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Phase 6A gesture parity across mouse and keyboard-only drivers, all 6 station mechanics
 * (including Augment, Withdrawal reversed puller, and ShortSever), window extremes [0.5, 2.0],
 * high-latency WorkClock delivery, fixed reforge heating rate, and zero untouched socket credit (D16).
 */
class GestureParityTest {

    @Test
    void untouchedIdleSocketScoresExactZero() {
        for (boolean withdraw : new boolean[]{false, true}) {
            for (int tier = 0; tier <= 5; tier++) {
                WorkDefinition def = new WorkDefinition(Station.SOCKETING, tier, 19L + tier, 1.0);
                WorkSimulation sim = withdraw ? WorkSimulation.createWithdrawal(def) : WorkSimulation.create(def);
                while (!sim.finished()) {
                    sim.step(WorkInput.IDLE);
                }
                assertFalse(sim.result().complete());
                assertEquals(0.0, sim.result().score(), 1e-9, "Untouched idle socket must score 0.0 (withdraw=" + withdraw + ")");
            }
        }
    }

    @Test
    void mouseAndKeyboardOnlyDriversCompleteAllStationsAtBothAssistanceExtremes() {
        for (WorldGestureDriver.Mode mode : WorldGestureDriver.Mode.values()) {
            for (double assist : new double[]{0.5, 1.0, 2.0}) {
                // 4 legacy stations
                for (Station station : Station.values()) {
                    WorkDefinition def = new WorkDefinition(station, 2, 101L, assist);
                    WorkSimulation sim = WorkSimulation.create(def);
                    WorldGestureDriver.playLegacy(sim, mode, false);
                    assertTrue(sim.finished() && sim.result().complete(),
                            mode + " failed to complete " + station + " at assist=" + assist);
                    assertTrue(sim.result().score() >= 80.0,
                            mode + " scored too low on " + station + " at assist=" + assist + ": " + sim.result());
                }
                // Withdrawal reversed geometry
                WorkDefinition wDef = new WorkDefinition(Station.SOCKETING, 3, 202L, assist);
                WorkSimulation wSim = WorkSimulation.createWithdrawal(wDef);
                WorldGestureDriver.playLegacy(wSim, mode, false);
                assertTrue(wSim.finished() && wSim.result().complete(),
                        mode + " failed Withdrawal at assist=" + assist);
                assertTrue(wSim.result().score() >= 80.0, "Withdrawal score=" + wSim.result());

                // Augment upgrade & reroll
                for (boolean reroll : new boolean[]{false, true}) {
                    AugmentSimulation aSim = new AugmentSimulation(new AugmentDefinition(3, 303L, assist, reroll));
                    WorldGestureDriver.playAugment(aSim, mode);
                    assertTrue(aSim.finished() && aSim.result().complete(),
                            mode + " failed Augment(reroll=" + reroll + ") at assist=" + assist);
                    assertTrue(aSim.result().score() >= 80.0, "Augment score=" + aSim.result());
                }

                // Short sever
                ShortSeverSimulation sSim = new ShortSeverSimulation(assist, WorkDefinition.MAX_STEPS);
                WorldGestureDriver.playShortSever(sSim, mode);
                assertTrue(sSim.finished() && sSim.result().complete(),
                        mode + " failed ShortSever at assist=" + assist);
                assertEquals(OutcomeBand.PERFECT, sSim.result().band());
            }
        }
    }

    @Test
    void reforgeHeatingRateIsIndependentOfAssistanceWhileBracketScales() {
        ReforgeSimulation lowAssist = new ReforgeSimulation(new WorkDefinition(Station.REFORGING, 1, 7L, 0.5));
        ReforgeSimulation highAssist = new ReforgeSimulation(new WorkDefinition(Station.REFORGING, 1, 7L, 2.0));

        ReforgeState sLow0 = (ReforgeState) lowAssist.state();
        ReforgeState sHigh0 = (ReforgeState) highAssist.state();
        WorkPoint anchor = sLow0.anchors().get(0).point();

        // Step 50 frames of secondary heating at exact anchor.
        for (int i = 0; i < 50; i++) {
            WorkInput in = new WorkInput(anchor.x(), anchor.y(), WorkInput.SECONDARY);
            lowAssist.step(in);
            highAssist.step(in);
        }

        double heatLow = ((ReforgeState) lowAssist.state()).anchors().get(0).heat();
        double heatHigh = ((ReforgeState) highAssist.state()).anchors().get(0).heat();
        assertEquals(heatLow, heatHigh, 1e-9, "Reforge heat rate must NOT scale with assistance (D16/§3.1)");
        assertTrue(sHigh0.heatHigh() - sHigh0.heatLow() > sLow0.heatHigh() - sLow0.heatLow(),
                "Higher assistance widens the heat bracket instead of changing heat speed");
    }

    @Test
    void highLatencyBatchedDeliveryMatchesDirectDeterministicExecution() {
        WorkDefinition def = new WorkDefinition(Station.GEM_CUTTING, 2, 55L, 1.0);
        List<WorkInput> inputs = WorkAutoplay.perfect(def);
        WorkResult direct = WorkAutoplay.drive(WorkSimulation.create(def), inputs);

        // Simulate 150ms latency (3-tick delayed bursts of 5 frames) via WorkClock.
        WorkSimulation streamed = WorkSimulation.create(def);
        WorkClock clock = new WorkClock(100L, WorkDefinition.MAX_STEPS, 100);
        int sent = 0;
        long tick = 100L;
        while (!streamed.finished() && tick < 2000L) {
            if (tick >= 103L && (tick - 103L) % 2 == 0 && sent < inputs.size()) {
                int end = Math.min(inputs.size(), sent + 5);
                clock.receiveBatch(tick, sent, inputs.subList(sent, end));
                sent = end;
            }
            WorkClock.TickResult res = clock.advanceTick(tick);
            for (WorkInput frame : res.framesToStep()) {
                streamed.step(frame);
                if (streamed.finished()) break;
            }
            tick++;
        }
        assertTrue(streamed.finished());
        assertEquals(direct.score(), streamed.result().score(), 1e-9);
        assertEquals(direct.band(), streamed.result().band());
    }

    @Test
    void outcomeBandBoundariesAreExact() {
        assertEquals(OutcomeBand.SHATTERED, OutcomeBand.of(0.0));
        assertEquals(OutcomeBand.SHATTERED, OutcomeBand.of(34.99));
        assertEquals(OutcomeBand.FAILED, OutcomeBand.of(35.0));
        assertEquals(OutcomeBand.FAILED, OutcomeBand.of(49.99));
        assertEquals(OutcomeBand.WEAK, OutcomeBand.of(50.0));
        assertEquals(OutcomeBand.WEAK, OutcomeBand.of(64.99));
        assertEquals(OutcomeBand.FRAYED, OutcomeBand.of(65.0));
        assertEquals(OutcomeBand.FRAYED, OutcomeBand.of(79.99));
        assertEquals(OutcomeBand.STABLE, OutcomeBand.of(80.0));
        assertEquals(OutcomeBand.STABLE, OutcomeBand.of(89.99));
        assertEquals(OutcomeBand.PERFECT, OutcomeBand.of(90.0));
        assertEquals(OutcomeBand.PERFECT, OutcomeBand.of(100.0));
    }
}
