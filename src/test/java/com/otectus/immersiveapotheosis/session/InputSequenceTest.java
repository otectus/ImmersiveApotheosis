package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import org.junit.jupiter.api.Test;

import static com.otectus.immersiveapotheosis.session.InputSequence.Admission.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InputSequenceTest {
    @Test
    void admitsContiguousFramesAndIgnoresWholeDuplicates() {
        InputSequence stream = new InputSequence();
        assertEquals(ACCEPT, stream.accept(0, 5, 0, WorkDefinition.MAX_STEPS));
        assertEquals(DUPLICATE, stream.accept(0, 5, 5, WorkDefinition.MAX_STEPS));
        assertEquals(5, stream.nextStep());
        assertEquals(ACCEPT, stream.accept(5, 5, 5, WorkDefinition.MAX_STEPS));
        assertEquals(10, stream.nextStep());
    }

    @Test
    void neverPartiallyAcceptsGapsOverlapsOrExcessiveLead() {
        InputSequence stream = new InputSequence();
        assertEquals(GAP_OR_OVERLAP, stream.accept(1, 5, 0, WorkDefinition.MAX_STEPS));
        assertEquals(INVALID, stream.accept(0, 11, 0, WorkDefinition.MAX_STEPS)); // > 10 frames max batch
        assertEquals(0, stream.nextStep());
        assertEquals(ACCEPT, stream.accept(0, 5, 0, WorkDefinition.MAX_STEPS));
        assertEquals(GAP_OR_OVERLAP, stream.accept(3, 5, 0, WorkDefinition.MAX_STEPS));
        assertEquals(5, stream.nextStep());
        assertEquals(ACCEPT, stream.accept(5, 5, 0, WorkDefinition.MAX_STEPS));
        // Lead > 20 ahead of executed=0 must reject
        assertEquals(ACCEPT, stream.accept(10, 10, 0, WorkDefinition.MAX_STEPS));
        assertEquals(INVALID, stream.accept(20, 5, 0, WorkDefinition.MAX_STEPS));
    }

    @Test
    void invalidBoundsAndNegativeElapsedRejected() {
        InputSequence stream = new InputSequence();
        for (int first : new int[] {-1, Integer.MIN_VALUE, Integer.MAX_VALUE, WorkDefinition.MAX_STEPS}) {
            assertEquals(INVALID, stream.accept(first, 1, 0, WorkDefinition.MAX_STEPS));
        }
        for (int count : new int[] {-1, 0, 11, 65, Integer.MAX_VALUE}) {
            assertEquals(INVALID, stream.accept(0, count, 0, WorkDefinition.MAX_STEPS));
        }
        // D09: no pre-bind leeway! Any batch arriving before WorkClock startTick is strictly rejected.
        WorkClock clock = new WorkClock(100L, WorkDefinition.MAX_STEPS, 100);
        assertEquals(INVALID, clock.receiveBatch(99L, 0, java.util.List.of(com.otectus.immersiveapotheosis.minigame.WorkInput.IDLE)));
        assertEquals(0, stream.nextStep());
    }

    @Test
    void acceptsFullLengthSessionInBoundedTenStepBatches() {
        InputSequence stream = new InputSequence();
        for (int step = 0; step < WorkDefinition.MAX_STEPS; step += InputSequence.MAX_BATCH_STEPS) {
            int count = Math.min(InputSequence.MAX_BATCH_STEPS, WorkDefinition.MAX_STEPS - step);
            assertEquals(ACCEPT, stream.accept(step, count, step, WorkDefinition.MAX_STEPS));
        }
        assertEquals(WorkDefinition.MAX_STEPS, stream.nextStep());
        assertEquals(INVALID, stream.accept(WorkDefinition.MAX_STEPS, 1, WorkDefinition.MAX_STEPS, WorkDefinition.MAX_STEPS));
    }
}
