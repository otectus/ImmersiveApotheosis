package com.otectus.immersiveapotheosis.minigame;

import javax.annotation.Nullable;

/**
 * Unified pure gesture engine wrapping legacy {@link WorkSimulation} (4 families),
 * {@link AugmentSimulation} (Augmenting Table), or {@link ShortSeverSimulation} (short salvage),
 * without inventing a fake legacy {@link Station} enum entry for augmentation (§3.5 & §5 3B).
 */
public final class GestureEngine {
    @Nullable private final WorkSimulation legacy;
    @Nullable private final AugmentSimulation augment;
    @Nullable private final ShortSeverSimulation sever;

    private GestureEngine(@Nullable WorkSimulation legacy, @Nullable AugmentSimulation augment, @Nullable ShortSeverSimulation sever) {
        this.legacy = legacy;
        this.augment = augment;
        this.sever = sever;
    }

    public static GestureEngine forLegacy(WorkDefinition def) {
        return new GestureEngine(WorkSimulation.create(def), null, null);
    }

    public static GestureEngine forSocket(WorkDefinition def, boolean withdraw) {
        return new GestureEngine(withdraw ? WorkSimulation.createWithdrawal(def) : WorkSimulation.create(def), null, null);
    }

    public static GestureEngine forAugment(AugmentDefinition def) {
        return new GestureEngine(null, new AugmentSimulation(def), null);
    }

    public static GestureEngine forShortSever(double assistance, int limit) {
        return new GestureEngine(null, null, new ShortSeverSimulation(assistance, limit));
    }

    public void step(WorkInput input) {
        if (legacy != null) legacy.step(input);
        else if (augment != null) augment.step(input);
        else if (sever != null) sever.step(input);
    }

    public boolean finished() {
        if (legacy != null) return legacy.finished();
        if (augment != null) return augment.finished();
        return sever != null && sever.finished();
    }

    public int elapsedSteps() {
        if (legacy != null) return legacy.elapsedSteps();
        if (augment != null) return augment.elapsedSteps();
        return sever != null ? sever.elapsedSteps() : 0;
    }

    public WorkResult result() {
        if (legacy != null) return legacy.result();
        if (augment != null) return augment.result();
        if (sever != null) return sever.result();
        throw new IllegalStateException("No backing simulation");
    }

    public WorkStage stage() {
        if (legacy != null) return legacy.state().stage();
        if (augment != null) return augment.state().stage();
        return sever != null ? sever.stage() : WorkStage.FAILED;
    }

    public double progress() {
        if (legacy != null) return legacy.state().progress();
        if (augment != null) return augment.progress();
        return sever != null ? sever.progress() : 0.0;
    }

    public double damage() {
        if (legacy != null) return legacy.state().damage();
        if (augment != null) return augment.state().damage();
        return 0.0;
    }

    @Nullable public WorkState legacyState() { return legacy != null ? legacy.state() : null; }
    @Nullable public AugmentState augmentState() { return augment != null ? augment.state() : null; }
    @Nullable public ShortSeverSimulation severState() { return sever; }
}
