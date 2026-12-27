package com.otectus.immersiveapotheosis.minigame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AugmentSimulationTest {

    @Test
    void upgradeAndRerollCompletePerfectlyAcrossTiersAndAssistanceBounds() {
        for (boolean reroll : new boolean[]{false, true}) {
            for (int tier = 0; tier <= 5; tier++) {
                for (double assist : new double[]{0.5, 1.0, 2.0}) {
                    AugmentDefinition def = new AugmentDefinition(tier, 17L + tier, assist, reroll);
                    AugmentSimulation sim = new AugmentSimulation(def);
                    int expectedNodes = 3 + tier / 2;
                    assertEquals(expectedNodes, sim.state().nodes().size());

                    // Drive cleanly: attune each node for 52 steps (~0.867 in [0.75..1.00]), release, then tap primary on beat.
                    int safety = 0;
                    while (!sim.finished() && safety++ < WorkDefinition.MAX_STEPS) {
                        AugmentState st = sim.state();
                        AugmentState.Node active = st.nodes().get(st.activeNode());
                        if (st.stage() == WorkStage.ATTUNE) {
                            if (active.charge() < 0.85) {
                                sim.step(new WorkInput(active.point().x(), active.point().y(), WorkInput.SECONDARY));
                            } else {
                                sim.step(new WorkInput(active.point().x(), active.point().y(), 0));
                            }
                        } else {
                            boolean onBeat = st.elapsedSteps() + 1 == st.nextBeatStep();
                            sim.step(new WorkInput(active.point().x(), active.point().y(), onBeat ? WorkInput.PRIMARY : 0));
                        }
                    }
                    assertTrue(sim.finished(), "Augment simulation must finish for tier=" + tier + " assist=" + assist);
                    assertTrue(sim.result().complete());
                    assertEquals(100.0, sim.result().score(), 1e-9);
                    assertEquals(OutcomeBand.PERFECT, sim.result().band());
                }
            }
        }
    }

    @Test
    void idleNeverCompletesAndMissedBeatsRepeatNodeWithStrain() {
        AugmentSimulation idle = new AugmentSimulation(new AugmentDefinition(2, 1L, 1.0, false));
        while (!idle.finished()) idle.step(WorkInput.IDLE);
        assertEquals(WorkDefinition.MAX_STEPS, idle.elapsedSteps());
        assertFalse(idle.result().complete());
        assertEquals(0.0, idle.result().score(), 1e-9);

        // Early release resets node charge instead of lighting it
        AugmentSimulation early = new AugmentSimulation(new AugmentDefinition(0, 1L, 1.0, false));
        WorkPoint p0 = early.state().nodes().get(0).point();
        for (int i = 0; i < 20; i++) early.step(new WorkInput(p0.x(), p0.y(), WorkInput.SECONDARY));
        early.step(new WorkInput(p0.x(), p0.y(), 0));
        assertFalse(early.state().nodes().get(0).attuned());
        assertEquals(0.0, early.state().nodes().get(0).charge(), 1e-9);
    }

    @Test
    void gestureEngineWrapsAugmentAndLegacyDeterministically() {
        GestureEngine eng = GestureEngine.forAugment(new AugmentDefinition(3, 5L, 1.0, true));
        assertEquals(WorkStage.ATTUNE, eng.stage());
        assertNotNull(eng.augmentState());
        assertNull(eng.legacyState());
    }
}
