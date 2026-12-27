package com.otectus.immersiveapotheosis.testsupport;

import com.otectus.immersiveapotheosis.minigame.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Physical movement and keyboard-only gesture driver for testSupport (§5 6A).
 * Emulates bounded cursor velocity (standard or fine keyboard stepping) and explicit button-release
 * transitions so both mouse and keyboard-only playability are verified deterministically.
 */
public final class WorldGestureDriver {
    public enum Mode {
        /** Smooth mouse-like movement capped at 48 work units / 20ms step. */
        MOUSE(48),
        /** Discrete 8-way keyboard cursor matching StationInput (48 base, 88 sustained travel, 12 fine). */
        KEYBOARD_ONLY(48);

        public final int maxSpeed;
        Mode(int maxSpeed) { this.maxSpeed = maxSpeed; }
    }

    private final Mode mode;
    private WorkInput current = new WorkInput(2048, 2048, 0);
    private int kbMoveSteps;

    public WorldGestureDriver(Mode mode) {
        this.mode = mode;
    }

    public WorkInput stepLegacy(WorkState state, boolean partialReforge) {
        WorkInput desired = WorkAutoplay.next(state, current, partialReforge);
        current = applyPhysicalConstraints(desired);
        return current;
    }

    public WorkInput stepAugment(AugmentState state) {
        WorkPoint target = state.nodes().get(state.activeNode()).point();
        int actions = 0;
        if (Math.hypot(target.x() - current.x(), target.y() - current.y()) <= 20.0) {
            if (state.stage() == WorkStage.ATTUNE) {
                actions = state.activeCharge() >= 0.85 ? 0 : WorkInput.SECONDARY;
            } else if (state.stage() == WorkStage.BIND_RUNE) {
                int nextStep = state.elapsedSteps() + 1;
                actions = (nextStep >= state.nextBeatStep() && !current.primary()) ? WorkInput.PRIMARY : 0;
            }
        }
        current = applyPhysicalConstraints(new WorkInput(target.x(), target.y(), actions));
        return current;
    }

    public WorkInput stepShortSever(ShortSeverSimulation sim) {
        int cx = ShortSeverSimulation.CENTER_X;
        int cy = ShortSeverSimulation.CENTER_Y;
        WorkInput desired;
        if (Math.hypot(cx - current.x(), cy - current.y()) > 40) {
            desired = new WorkInput(cx, cy, 0);
        } else if (sim.holdSteps() >= ShortSeverSimulation.REQUIRED_HOLD_STEPS) {
            desired = new WorkInput(cx, cy, 0); // release inside radius to sever!
        } else {
            desired = new WorkInput(cx, cy, WorkInput.PRIMARY);
        }
        current = applyPhysicalConstraints(desired);
        return current;
    }

    private WorkInput applyPhysicalConstraints(WorkInput desired) {
        int dx = desired.x() - current.x();
        int dy = desired.y() - current.y();
        int nx;
        int ny;

        if (mode == Mode.KEYBOARD_ONLY) {
            if (dx == 0 && dy == 0) {
                kbMoveSteps = 0;
                nx = current.x();
                ny = current.y();
            } else {
                kbMoveSteps++;
                // Mirrors StationInput.sampleStep: 12 fine when < 20 from target, 88 sustained free travel, 48 normal.
                int step = (Math.abs(dx) < 20 && Math.abs(dy) < 20) ? 12
                        : (desired.actions() == 0 && kbMoveSteps > 15 ? 88 : mode.maxSpeed);
                nx = current.x() + Integer.signum(dx) * Math.min(Math.abs(dx), step);
                ny = current.y() + Integer.signum(dy) * Math.min(Math.abs(dy), step);
            }
        } else {
            double dist = Math.hypot(dx, dy);
            if (dist <= mode.maxSpeed) {
                nx = desired.x();
                ny = desired.y();
            } else {
                nx = (int) Math.round(current.x() + dx * mode.maxSpeed / dist);
                ny = (int) Math.round(current.y() + dy * mode.maxSpeed / dist);
            }
        }
        return WorkInput.normalized(nx, ny, desired.actions());
    }

    public static List<WorkInput> playLegacy(WorkSimulation sim, Mode mode, boolean partialReforge) {
        WorldGestureDriver driver = new WorldGestureDriver(mode);
        List<WorkInput> stream = new ArrayList<>();
        while (!sim.finished() && stream.size() < WorkDefinition.MAX_STEPS) {
            WorkInput in = driver.stepLegacy(sim.state(), partialReforge);
            stream.add(in);
            sim.step(in);
        }
        return List.copyOf(stream);
    }

    public static List<WorkInput> playAugment(AugmentSimulation sim, Mode mode) {
        WorldGestureDriver driver = new WorldGestureDriver(mode);
        List<WorkInput> stream = new ArrayList<>();
        while (!sim.finished() && stream.size() < WorkDefinition.MAX_STEPS) {
            WorkInput in = driver.stepAugment(sim.state());
            stream.add(in);
            sim.step(in);
        }
        return List.copyOf(stream);
    }

    public static List<WorkInput> playShortSever(ShortSeverSimulation sim, Mode mode) {
        WorldGestureDriver driver = new WorldGestureDriver(mode);
        List<WorkInput> stream = new ArrayList<>();
        while (!sim.finished() && stream.size() < WorkDefinition.MAX_STEPS) {
            WorkInput in = driver.stepShortSever(sim);
            stream.add(in);
            sim.step(in);
        }
        return List.copyOf(stream);
    }
}
