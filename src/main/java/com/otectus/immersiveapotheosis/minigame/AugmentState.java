package com.otectus.immersiveapotheosis.minigame;

import java.util.List;

/** Immutable read-only projection of an active Augmenting Table ritual (§3.5). */
public record AugmentState(
        int elapsedSteps,
        WorkStage stage,
        String guidance,
        double progress,
        double damage,
        WorkPoint cursor,
        boolean reroll,
        int activeNode,
        int nextBeatStep,
        int beatWindowSteps,
        double activeCharge,
        List<Node> nodes
) {
    public AugmentState {
        nodes = List.copyOf(nodes);
    }

    public record Node(int index, WorkPoint point, double charge, boolean attuned, boolean bound) {}
}
