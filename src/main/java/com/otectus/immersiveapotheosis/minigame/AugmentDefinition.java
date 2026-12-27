package com.otectus.immersiveapotheosis.minigame;

/** Immutable, reproducible description of an Augmenting Table ritual (§3.5). */
public record AugmentDefinition(int tier, long seed, double assistance, boolean reroll) {
    public AugmentDefinition {
        if (tier < 0 || tier > 5) throw new IllegalArgumentException("tier must be 0..5");
        if (!Double.isFinite(assistance) || assistance < 0.5 || assistance > 2.0) {
            throw new IllegalArgumentException("assistance must be 0.5..2.0");
        }
    }
}
