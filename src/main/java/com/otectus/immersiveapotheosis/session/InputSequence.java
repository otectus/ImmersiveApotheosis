package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.minigame.WorkDefinition;

/**
 * Pure bounded stream admission for 1.2.0 station work (§2.5).
 * No pre-bind leeway, max 10 frames per batch, bounded lead of 10 steps ahead of execution.
 */
public final class InputSequence {
    public static final int MAX_BATCH_STEPS = 10;
    public static final int MAX_LEAD_STEPS = 10;

    public enum Admission { ACCEPT, DUPLICATE, GAP_OR_OVERLAP, INVALID }

    private int nextReceived;
    private int consecutiveMismatches;

    public int nextStep() { return nextReceived; }
    public int consecutiveMismatches() { return consecutiveMismatches; }

    /**
     * Admits a contiguous batch {@code [firstStep, firstStep + count)} against {@code executedSteps} and {@code limit}.
     * Rejects early frames before work start ({@code workStarted == false} is invalid only if caller gates before START),
     * oversized batches, negative/overflow bounds, or excessive lead.
     */
    public Admission accept(int firstStep, int count, int executedSteps, int limit) {
        if (limit <= 0 || limit > WorkDefinition.MAX_STEPS) return Admission.INVALID;
        if (count < 1 || count > MAX_BATCH_STEPS || firstStep < 0 || firstStep > limit - count) {
            return Admission.INVALID;
        }
        int end = firstStep + count;
        if (end <= nextReceived) {
            return Admission.DUPLICATE;
        }
        if (firstStep != nextReceived) {
            consecutiveMismatches++;
            return Admission.GAP_OR_OVERLAP;
        }
        if (end - executedSteps > MAX_LEAD_STEPS + MAX_BATCH_STEPS) {
            return Admission.INVALID;
        }
        nextReceived = end;
        consecutiveMismatches = 0;
        return Admission.ACCEPT;
    }
}
