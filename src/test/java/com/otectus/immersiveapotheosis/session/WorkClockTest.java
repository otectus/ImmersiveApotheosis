package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorkClockTest {

    @Test
    void accumulatesFiftyMsPerTickYieldingThreeThousandStepsInTwelveHundredTicks() {
        WorkClock clock = new WorkClock(100L, WorkDefinition.MAX_STEPS, 100);
        // Reject frames before startTick
        assertEquals(InputSequence.Admission.INVALID, clock.receiveBatch(99L, 0, List.of(WorkInput.IDLE)));

        int sent = 0;
        int executed = 0;
        for (int tickOffset = 0; tickOffset < 1200; tickOffset++) {
            long tick = 100L + tickOffset;
            while (sent - executed < 10 && sent < WorkDefinition.MAX_STEPS) {
                int batch = Math.min(5, WorkDefinition.MAX_STEPS - sent);
                assertEquals(InputSequence.Admission.ACCEPT,
                        clock.receiveBatch(tick, sent, Collections.nCopies(batch, WorkInput.IDLE)));
                sent += batch;
            }
            WorkClock.TickResult r = clock.advanceTick(tick);
            assertEquals(WorkClock.TickState.RUNNING, r.state());
            executed += r.framesToStep().size();
        }
        assertEquals(WorkDefinition.MAX_STEPS, clock.earnedSteps());
        assertEquals(WorkDefinition.MAX_STEPS, executed);
    }

    @Test
    void pausesAndInterruptsOnStarvationGraceExhaustion() {
        WorkClock clock = new WorkClock(50L, WorkDefinition.MAX_STEPS, 20);
        // First batch arrives within 20-tick window
        assertEquals(InputSequence.Admission.ACCEPT, clock.receiveBatch(55L, 0, Collections.nCopies(5, WorkInput.IDLE)));

        int resyncs = 0;
        boolean timedOut = false;
        for (long t = 55L; t < 200L; t++) {
            WorkClock.TickResult r = clock.advanceTick(t);
            if (r.state() == WorkClock.TickState.STARVED_RESYNC) resyncs++;
            if (r.state() == WorkClock.TickState.TIMED_OUT) {
                timedOut = true;
                break;
            }
        }
        assertTrue(resyncs > 0, "starved stream requests resync before timing out");
        assertTrue(timedOut, "exhausted cumulative grace budget interrupts work");
    }

    @Test
    void absoluteWallTickMatchesSpecFormula() {
        WorkClock clock = new WorkClock(1000L, WorkDefinition.MAX_STEPS, 100);
        assertEquals(1000L + 20 + 1200 + 100 + 4, clock.absoluteWallTick());
    }

    @Test
    void drainsQueuedFinishingFramesAfterTransientStallWithoutDeadlocking() {
        WorkClock clock = new WorkClock(100L, WorkDefinition.MAX_STEPS, 40);
        assertEquals(InputSequence.Admission.ACCEPT, clock.receiveBatch(100L, 0, Collections.nCopies(5, WorkInput.IDLE)));
        // Drain first 5 steps, then simulate brief starvation (15 ticks) so lag > MAX_BACKLOG_FRAMES
        for (long t = 100L; t < 118L; t++) {
            clock.advanceTick(t);
        }
        assertEquals(5, clock.executedSteps());
        // Client sends final 5 frames and stops sending
        assertEquals(InputSequence.Admission.ACCEPT, clock.receiveBatch(118L, 5, Collections.nCopies(5, WorkInput.IDLE)));
        WorkClock.TickResult r = clock.advanceTick(118L);
        assertEquals(WorkClock.TickState.RUNNING, r.state(), "Queued frames must drain immediately instead of deadlocking in STARVED_RESYNC");
        assertEquals(5, r.framesToStep().size());
        assertEquals(10, clock.executedSteps());
    }
}
