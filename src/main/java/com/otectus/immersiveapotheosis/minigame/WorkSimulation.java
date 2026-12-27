package com.otectus.immersiveapotheosis.minigame;

/**
 * Pure deterministic 20 ms station simulation. The client predicts with the same code the server judges with, so
 * transcendental functions use {@link StrictMath}: bit-identical on every JVM.
 */
public abstract class WorkSimulation {
    public static WorkSimulation create(WorkDefinition definition) {
        return switch (definition.station()) {
            case SALVAGING -> new SalvageSimulation(definition);
            case SOCKETING -> new SocketSimulation(definition);
            case GEM_CUTTING -> new CuttingSimulation(definition);
            case REFORGING -> new ReforgeSimulation(definition);
        };
    }

    /** Creates a socketing simulation with reversed puller prong geometry for Sigil of Withdrawal (§3.6). */
    public static WorkSimulation createWithdrawal(WorkDefinition definition) {
        if (definition.station() != Station.SOCKETING) {
            throw new IllegalArgumentException("Withdrawal geometry applies only to SOCKETING");
        }
        return new SocketSimulation(definition, true);
    }

    public abstract WorkDefinition definition();
    public abstract int elapsedSteps();
    public abstract boolean finished();
    public abstract void step(WorkInput input);
    public abstract WorkResult result();
    public abstract WorkState state();
}
