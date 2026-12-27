package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Authoritative server-tick work clock and bounded input queue (§2.5).
 * Accumulates 50 simulated ms per server tick (yielding 2 then 3 steps of 20 ms, 3000 steps in 1200 ticks),
 * allows at most 20 ticks for first input after START, bounds backlog to 20 frames, drains at most 5 earned
 * steps per tick, and tracks one cumulative starvation grace budget in ticks.
 */
public final class WorkClock {
    public static final int FIRST_INPUT_WINDOW_TICKS = 20;
    public static final int MAX_BACKLOG_FRAMES = 20;
    public static final int MAX_DRAIN_PER_TICK = 5;
    public static final int DRAIN_TAIL_TICKS = 4;
    public static final int FULL_WORK_TICKS = 1200;

    public enum TickState { RUNNING, STARVED_RESYNC, TIMED_OUT }

    private final long startTick;
    private final int stepLimit;
    private final int graceBudgetTicks;
    private final InputSequence sequence = new InputSequence();
    private final Deque<WorkInput> queue = new ArrayDeque<>();

    private boolean firstBatchReceived;
    private int remainderMs;
    private int earnedSteps;
    private int executedSteps;
    private int pausedGraceTicks;
    private boolean starved;

    public WorkClock(long startTick, int stepLimit, int graceBudgetTicks) {
        if (stepLimit < 1 || stepLimit > WorkDefinition.MAX_STEPS) {
            throw new IllegalArgumentException("stepLimit out of bounds: " + stepLimit);
        }
        this.startTick = startTick;
        this.stepLimit = stepLimit;
        this.graceBudgetTicks = Math.max(20, graceBudgetTicks);
    }

    public long startTick() { return startTick; }
    public int stepLimit() { return stepLimit; }
    public int nextExpectedStep() { return sequence.nextStep(); }
    public int executedSteps() { return executedSteps; }
    public int earnedSteps() { return earnedSteps; }
    public int pausedGraceTicks() { return pausedGraceTicks; }
    public int queuedCount() { return queue.size(); }
    public boolean firstBatchReceived() { return firstBatchReceived; }
    public boolean isStarved() { return starved; }
    public int consecutiveMismatches() { return sequence.consecutiveMismatches(); }

    /** Absolute wall in server ticks = START + 20 + 1200 + grace + 4 drain ticks (§2.5). */
    public long absoluteWallTick() {
        return startTick + FIRST_INPUT_WINDOW_TICKS + FULL_WORK_TICKS + graceBudgetTicks + DRAIN_TAIL_TICKS;
    }

    /** Admits a client input batch at {@code currentServerTick}. Never advances from client timestamps. */
    public InputSequence.Admission receiveBatch(long currentServerTick, int firstStep, List<WorkInput> frames) {
        if (currentServerTick < startTick) {
            return InputSequence.Admission.INVALID;
        }
        if (frames == null || frames.isEmpty() || frames.size() > InputSequence.MAX_BATCH_STEPS) {
            return InputSequence.Admission.INVALID;
        }
        if (queue.size() + frames.size() > MAX_BACKLOG_FRAMES + InputSequence.MAX_BATCH_STEPS) {
            return InputSequence.Admission.INVALID;
        }
        InputSequence.Admission adm = sequence.accept(firstStep, frames.size(), executedSteps, stepLimit);
        if (adm != InputSequence.Admission.ACCEPT) return adm;

        if (!firstBatchReceived) {
            firstBatchReceived = true;
        }
        for (WorkInput f : frames) queue.addLast(f);
        starved = false;
        return InputSequence.Admission.ACCEPT;
    }

    /**
     * Advances one server tick (50 ms) and returns the ordered frames earned and ready to execute this tick.
     */
    public TickResult advanceTick(long currentServerTick) {
        if (currentServerTick < startTick) {
            return new TickResult(TickState.RUNNING, List.of());
        }
        if (currentServerTick > absoluteWallTick()) {
            return new TickResult(TickState.TIMED_OUT, List.of());
        }

        if (!firstBatchReceived) {
            if (currentServerTick - startTick > FIRST_INPUT_WINDOW_TICKS) {
                pausedGraceTicks++;
                starved = true;
                if (pausedGraceTicks > graceBudgetTicks) {
                    return new TickResult(TickState.TIMED_OUT, List.of());
                }
                return new TickResult(TickState.STARVED_RESYNC, List.of());
            }
            return new TickResult(TickState.RUNNING, List.of());
        }

        // Accumulate 50 simulated ms with integer remainder (2 then 3 steps per tick).
        int potentialEarned = earnedSteps;
        int totalMs = remainderMs + 50;
        int newSteps = totalMs / WorkDefinition.STEP_MS;
        int nextRem = totalMs % WorkDefinition.STEP_MS;
        potentialEarned = Math.min(stepLimit, potentialEarned + newSteps);

        // Always drain queued frames first so completed/final frames are never stranded by a transient stall!
        if (!queue.isEmpty()) {
            earnedSteps = Math.max(potentialEarned, Math.min(stepLimit, executedSteps + queue.size()));
            remainderMs = nextRem;
            starved = false;
            int canExecute = Math.min(MAX_DRAIN_PER_TICK, Math.min(queue.size(), earnedSteps - executedSteps));
            List<WorkInput> out = new ArrayList<>(Math.max(0, canExecute));
            for (int i = 0; i < canExecute; i++) {
                out.add(queue.pollFirst());
                executedSteps++;
            }
            return new TickResult(TickState.RUNNING, out);
        }

        int lag = potentialEarned - executedSteps;
        if (lag > MAX_BACKLOG_FRAMES) {
            // Queue is empty and stream stalled beyond backlog limit: pause admission time & charge grace budget.
            pausedGraceTicks++;
            starved = true;
            if (pausedGraceTicks > graceBudgetTicks) {
                return new TickResult(TickState.TIMED_OUT, List.of());
            }
            return new TickResult(TickState.STARVED_RESYNC, List.of());
        }

        earnedSteps = potentialEarned;
        remainderMs = nextRem;
        starved = false;
        return new TickResult(TickState.RUNNING, List.of());
    }

    public record TickResult(TickState state, List<WorkInput> framesToStep) {}
}
