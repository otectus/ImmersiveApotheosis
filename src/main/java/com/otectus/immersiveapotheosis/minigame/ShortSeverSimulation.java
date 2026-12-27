package com.otectus.immersiveapotheosis.minigame;

/**
 * Deterministic short-salvage sever gesture (§3.3):
 * Hold primary within {@code 210 * assistance} of (2048, 2048) for 12 consecutive steps,
 * then release inside the radius to complete. Leaving the zone resets contact progress.
 */
public final class ShortSeverSimulation {
    public static final int CENTER_X = 2048;
    public static final int CENTER_Y = 2048;
    public static final double BASE_RADIUS = 210.0;
    public static final int REQUIRED_HOLD_STEPS = 12;

    private final double assistance;
    private final int limit;
    private int elapsed;
    private int holdSteps;
    private boolean finished;
    private WorkResult result;
    private WorkPoint cursor = new WorkPoint(CENTER_X, CENTER_Y);

    public ShortSeverSimulation(double assistance, int limit) {
        if (!Double.isFinite(assistance) || assistance < 0.5 || assistance > 2.0) {
            throw new IllegalArgumentException("assistance out of range");
        }
        this.assistance = assistance;
        this.limit = Math.max(60, Math.min(WorkDefinition.MAX_STEPS, limit));
    }

    public int elapsedSteps() { return elapsed; }
    public boolean finished() { return finished; }
    public int holdSteps() { return holdSteps; }
    public double progress() { return finished && result.complete() ? 1.0 : Math.min(1.0, holdSteps / (double) REQUIRED_HOLD_STEPS); }
    public WorkPoint cursor() { return cursor; }
    public WorkStage stage() {
        if (finished) return result.complete() ? WorkStage.COMPLETE : WorkStage.FAILED;
        return WorkStage.CUT_SEAMS;
    }

    public void step(WorkInput input) {
        if (finished) return;
        elapsed++;
        cursor = new WorkPoint(input.x(), input.y());
        double dist = StrictMath.hypot(input.x() - CENTER_X, input.y() - CENTER_Y);
        boolean inside = dist <= BASE_RADIUS * assistance;
        if (!inside) {
            holdSteps = 0;
        } else if (input.primary() && !input.secondary()) {
            holdSteps++;
        } else if (!input.primary() && holdSteps >= REQUIRED_HOLD_STEPS) {
            finished = true;
            result = WorkResult.of(100.0, true);
            return;
        } else {
            holdSteps = 0;
        }
        if (!finished && elapsed >= limit) {
            finished = true;
            result = WorkResult.of(0.0, false);
        }
    }

    public WorkResult result() {
        if (!finished) throw new IllegalStateException("short sever not finished");
        return result;
    }
}
