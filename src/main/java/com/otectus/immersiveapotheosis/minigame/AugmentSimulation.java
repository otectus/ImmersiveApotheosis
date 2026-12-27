package com.otectus.immersiveapotheosis.minigame;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure deterministic Augmenting Table simulation ({@code ATTUNE -> BIND_RUNE}, §3.5).
 * No Minecraft imports; StrictMath only for bit-identical client/server execution.
 */
public final class AugmentSimulation {
    public static final int CENTER_X = 2048;
    public static final int CENTER_Y = 2048;
    public static final double NODE_RADIUS = 1150.0;
    public static final double ATTUNE_RADIUS = 160.0;
    public static final double BIND_RADIUS = 180.0;
    public static final double ATTUNE_RATE = 1.0 / 60.0;
    public static final double ATTUNE_MIN = 0.75;
    public static final double ATTUNE_MAX = 1.00;
    public static final double ATTUNE_OVERHOLD = 1.10;
    public static final int FIRST_BEAT_OFFSET = 40;
    public static final int BEAT_PERIOD = 50;

    private static final class MutableNode {
        final WorkPoint point;
        double charge;
        boolean attuned;
        boolean bound;
        MutableNode(WorkPoint point) { this.point = point; }
    }

    private final AugmentDefinition definition;
    private final List<MutableNode> nodes = new ArrayList<>();
    private final int beatWindow;

    private int elapsed;
    private boolean finished;
    private WorkResult result;
    private WorkInput previous = WorkInput.IDLE;
    private WorkPoint cursor = new WorkPoint(CENTER_X, CENTER_Y);
    private double damage;
    private int active;
    private int nextBeatStep;
    private WorkStage stage = WorkStage.ATTUNE;

    public AugmentSimulation(AugmentDefinition definition) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.beatWindow = Math.max(1, (int) Math.round(8.0 * definition.assistance()));

        int n = 3 + (definition.tier() / 2);
        // Evenly spaced starting at -90 degrees; clockwise (+angle) for upgrade, reverse (-angle) for reroll.
        double dir = definition.reroll() ? -1.0 : 1.0;
        for (int i = 0; i < n; i++) {
            double angle = -Math.PI * 0.5 + dir * (Math.PI * 2.0 * i / n);
            int x = clampCoord(CENTER_X + StrictMath.cos(angle) * NODE_RADIUS);
            int y = clampCoord(CENTER_Y + StrictMath.sin(angle) * NODE_RADIUS);
            nodes.add(new MutableNode(new WorkPoint(x, y)));
        }
    }

    public AugmentDefinition definition() { return definition; }
    public int elapsedSteps() { return elapsed; }
    public boolean finished() { return finished; }

    public WorkResult result() {
        if (!finished) throw new IllegalStateException("augment work is not finished");
        return result;
    }

    public void step(WorkInput input) {
        Objects.requireNonNull(input, "input");
        if (finished) return;
        elapsed++;
        cursor = new WorkPoint(input.x(), input.y());
        boolean travelled = travelled(input);

        if (input.primary() && input.secondary()) {
            // Mutually exclusive buttons: lightly harm without advancing.
            harm(0.002);
        } else if (stage == WorkStage.ATTUNE) {
            stepAttune(input, travelled);
        } else {
            stepBindRune(input);
        }

        previous = input;
        if (!finished && elapsed >= WorkDefinition.MAX_STEPS) {
            finished = true;
            result = WorkResult.of(0.0, false);
        }
    }

    private void stepAttune(WorkInput input, boolean travelled) {
        MutableNode node = nodes.get(active);
        boolean onNode = distance(cursor, node.point) <= ATTUNE_RADIUS * definition.assistance();

        if (input.secondary()) {
            if (onNode && travelled) {
                node.charge += ATTUNE_RATE;
                if (node.charge > ATTUNE_OVERHOLD) {
                    harm(0.003);
                }
            } else {
                harm(0.0015);
            }
        } else if (previous.secondary() && !previous.primary()) {
            // Release check: 0.75..1.00 lights node; early release or overhold resets that node.
            if (node.charge >= ATTUNE_MIN && node.charge <= ATTUNE_MAX) {
                node.attuned = true;
                node.charge = 1.0;
                active++;
                if (active >= nodes.size()) {
                    active = 0;
                    stage = WorkStage.BIND_RUNE;
                    nextBeatStep = elapsed + FIRST_BEAT_OFFSET;
                }
            } else {
                node.charge = 0.0;
            }
        }
    }

    private void stepBindRune(WorkInput input) {
        MutableNode node = nodes.get(active);
        boolean risingPrimary = input.primary() && !previous.primary();
        boolean inBeatWindow = Math.abs(elapsed - nextBeatStep) <= beatWindow;
        boolean onNode = distance(cursor, node.point) <= BIND_RADIUS * definition.assistance();

        if (risingPrimary) {
            if (onNode && inBeatWindow) {
                node.bound = true;
                active++;
                if (active >= nodes.size()) {
                    double score = 100.0 * (1.0 - clamp01(damage));
                    finished = true;
                    result = WorkResult.of(score, true);
                    return;
                }
                nextBeatStep += BEAT_PERIOD;
                return;
            } else {
                // Off-target or off-beat miss costs 0.06 strain and repeats this node on the next beat.
                harm(0.06);
                if (elapsed >= nextBeatStep - beatWindow) {
                    nextBeatStep += BEAT_PERIOD;
                }
                return;
            }
        }

        // Missed the entire beat window without locking -> 0.06 strain and repeat on next beat.
        if (elapsed > nextBeatStep + beatWindow) {
            harm(0.06);
            nextBeatStep += BEAT_PERIOD;
        }
    }

    private boolean travelled(WorkInput input) {
        if (previous.actions() == 0 || input.actions() == 0) return true;
        return distance(previous.x(), previous.y(), input.x(), input.y()) <= 112.0 * definition.assistance();
    }

    private void harm(double amount) {
        damage = clamp01(damage + amount / definition.assistance());
    }

    public double progress() {
        double attuned = 0.0;
        double bound = 0.0;
        for (MutableNode n : nodes) {
            attuned += n.attuned ? 1.0 : Math.min(1.0, n.charge / ATTUNE_MIN);
            if (n.bound) bound += 1.0;
        }
        return 0.5 * (attuned / nodes.size()) + 0.5 * (bound / nodes.size());
    }

    public AugmentState state() {
        List<AugmentState.Node> view = new ArrayList<>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            MutableNode n = nodes.get(i);
            view.add(new AugmentState.Node(i, n.point, n.charge, n.attuned, n.bound));
        }
        WorkStage shown = finished ? (result.complete() ? WorkStage.COMPLETE : WorkStage.FAILED) : stage;
        String guide = shown == WorkStage.ATTUNE ? "performance.immersive_apotheosis.guide.attune"
                : shown == WorkStage.BIND_RUNE ? "performance.immersive_apotheosis.guide.bind_rune"
                : shown == WorkStage.COMPLETE ? "performance.immersive_apotheosis.guide.complete"
                : "performance.immersive_apotheosis.guide.failed";
        double curCharge = nodes.get(Math.min(active, nodes.size() - 1)).charge;
        return new AugmentState(elapsed, shown, guide, progress(), damage, cursor, definition.reroll(),
                Math.min(active, nodes.size() - 1), nextBeatStep, beatWindow, curCharge, view);
    }

    private static double distance(WorkPoint a, WorkPoint b) { return distance(a.x(), a.y(), b.x(), b.y()); }
    private static double distance(int ax, int ay, int bx, int by) { return StrictMath.hypot(ax - bx, ay - by); }
    private static double clamp01(double v) { return Math.max(0.0, Math.min(1.0, v)); }
    private static int clampCoord(double v) { return (int) Math.round(Math.max(0.0, Math.min(4095.0, v))); }
}
