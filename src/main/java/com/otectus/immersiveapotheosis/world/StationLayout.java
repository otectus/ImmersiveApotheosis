package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure immutable local-axis transforms and phase-aware interaction footprints shared by
 * server routing and client rendering (§2.4 & §3.1–§3.6).
 */
public final class StationLayout {

    /**
     * Facing bytes: 0 = NORTH, 1 = EAST, 2 = SOUTH (identity), 3 = WEST.
     * Local (u, y, v) in 0..16 model units -> world Vec3.
     */
    public static Vec3 localToWorld(BlockPos pos, byte facing, double u, double y, double v) {
        double x = u - 8.0;
        double z = v - 8.0;
        double rx, rz;
        switch (facing & 3) {
            case 2 -> { rx = x; rz = z; }       // South (identity)
            case 3 -> { rx = -z; rz = x; }      // West
            case 0 -> { rx = -x; rz = -z; }     // North
            case 1 -> { rx = z; rz = -x; }      // East
            default -> { rx = x; rz = z; }
        }
        return new Vec3(
                pos.getX() + (rx + 8.0) / 16.0,
                pos.getY() + y / 16.0,
                pos.getZ() + (rz + 8.0) / 16.0
        );
    }

    /** Inverse transform: world Vec3 -> local (u, y, v) in 0..16 model units. */
    public static Vec3 worldToLocal(BlockPos pos, byte facing, Vec3 world) {
        double rx = (world.x - pos.getX()) * 16.0 - 8.0;
        double ry = (world.y - pos.getY()) * 16.0;
        double rz = (world.z - pos.getZ()) * 16.0 - 8.0;
        double x, z;
        // Exact transpose of localToWorld rotation matrix
        switch (facing & 3) {
            case 2 -> { x = rx; z = rz; }       // South
            case 3 -> { x = rz; z = -rx; }      // West transpose
            case 0 -> { x = -rx; z = -rz; }     // North transpose
            case 1 -> { x = -rz; z = rx; }      // East transpose
            default -> { x = rx; z = rz; }
        }
        return new Vec3(x + 8.0, ry, z + 8.0);
    }

    /** Transforms a local vector (du, dy, dv) with no translation into world direction. */
    public static Vec3 localDirToWorld(byte facing, double du, double dy, double dv) {
        double rx, rz;
        switch (facing & 3) {
            case 2 -> { rx = du; rz = dv; }
            case 3 -> { rx = -dv; rz = du; }
            case 0 -> { rx = -du; rz = -dv; }
            case 1 -> { rx = dv; rz = -du; }
            default -> { rx = du; rz = dv; }
        }
        return new Vec3(rx, dy, rz);
    }

    /** Transforms a world direction into local direction. */
    public static Vec3 worldDirToLocal(byte facing, Vec3 dir) {
        double x, z;
        switch (facing & 3) {
            case 2 -> { x = dir.x; z = dir.z; }
            case 3 -> { x = dir.z; z = -dir.x; }
            case 0 -> { x = -dir.x; z = -dir.z; }
            case 1 -> { x = -dir.z; z = dir.x; }
            default -> { x = dir.x; z = dir.z; }
        }
        return new Vec3(x, dir.y, z);
    }

    /** Maps simulation work coordinates (0..4095)^2 onto the active work plane (u, D+0.15, v). */
    public static Vec3 workToLocal(StationKind kind, int wx, int wy) {
        double u = 1.0 + 14.0 * (wx / 4095.0);
        double v = 1.0 + 14.0 * (wy / 4095.0);
        return new Vec3(u, kind.inlayHeight + 0.15, v);
    }

    /** Maps local (u, v) back to simulation work coordinates [0..4095]^2, or null if outside active plane [0.5, 15.5]. */
    public static int[] localToWork(double u, double v) {
        if (u < 0.25 || u > 15.75 || v < 0.25 || v > 15.75) return null;
        int wx = (int) Math.round(Math.max(0.0, Math.min(4095.0, ((u - 1.0) / 14.0) * 4095.0)));
        int wy = (int) Math.round(Math.max(0.0, Math.min(4095.0, ((v - 1.0) / 14.0) * 4095.0)));
        return new int[]{wx, wy};
    }

    /**
     * Computes facing toward the operator's eyes by dominant horizontal axis, tie toward Z then South (§2.4).
     */
    public static byte computeFacing(BlockPos pos, Vec3 eyePos) {
        double dx = eyePos.x - (pos.getX() + 0.5);
        double dz = eyePos.z - (pos.getZ() + 0.5);
        if (Math.abs(dz) >= Math.abs(dx)) {
            return dz >= 0.0 ? (byte) 2 : (byte) 0; // South tie-break, else North
        }
        return dx >= 0.0 ? (byte) 1 : (byte) 3; // East, else West
    }

    /** Returns the world Direction corresponding to the local front face (+v). */
    public static Direction frontFace(byte facing) {
        return StationHost.facingByteToDirection(facing);
    }

    /**
     * Returns immutable zones for {@code (kind, phase, page, totalChoices)}.
     * State-specific footprints strictly replace earlier marks (§3).
     */
    public static List<StationZone> zones(StationKind kind, StationRecord.Phase phase, int page, int totalEntries) {
        double h = kind.surfaceHeight;
        List<StationZone> out = new ArrayList<>();

        if (phase == StationRecord.Phase.QUARANTINED) {
            return List.of();
        }

        // In WORKING / BINDING / SETTLING, input roles fold out of the active plane (§2.4).
        if (phase == StationRecord.Phase.WORKING || phase == StationRecord.Phase.BINDING || phase == StationRecord.Phase.SETTLING) {
            out.add(StationZone.top(StationRecord.Role.WHEEL, 0, 0.5, 15.5, 0.5, 15.5, h));
            return List.copyOf(out);
        }

        // OUTPUT phase: collector tray foreground + return rim + overflow lip (for salvaging).
        if (phase == StationRecord.Phase.OUTPUT) {
            if (kind == StationKind.SALVAGING) {
                out.add(StationZone.top(StationRecord.Role.TRAY, 0, 1.0, 15.0, 3.0, 11.0, h));
                out.add(StationZone.top(StationRecord.Role.OVERFLOW, 0, 12.0, 15.5, 12.0, 15.5, h));
            } else {
                out.add(StationZone.top(StationRecord.Role.TRAY, 0, 3.0, 13.0, 5.0, 11.0, h));
            }
            out.add(StationZone.returnRim(h));
            return List.copyOf(out);
        }

        // EMPTY / STAGED / READY / ARMING / RECOVERY staging layouts per §3.1–§3.6.
        switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> {
                // Three bronze/silver runes I, II, III
                out.add(StationZone.top(StationRecord.Role.CHOICE, 0, 0.5, 5.0, 0.5, 4.0, h));
                out.add(StationZone.top(StationRecord.Role.CHOICE, 1, 5.75, 10.25, 0.5, 4.0, h));
                out.add(StationZone.top(StationRecord.Role.CHOICE, 2, 11.0, 15.5, 0.5, 4.0, h));
                // Gear anvil, rarity chips, Sigil of Rebirth
                out.add(StationZone.top(StationRecord.Role.TARGET, 0, 5.0, 11.0, 5.0, 11.0, h));
                out.add(StationZone.top(StationRecord.Role.MATERIAL, 0, 0.5, 4.5, 6.0, 10.0, h));
                out.add(StationZone.top(StationRecord.Role.REBIRTH, 0, 11.5, 15.5, 6.0, 10.0, h));
                addSealIfApplicable(out, phase, h);
            }
            case SALVAGING -> {
                // Dismantling bed + two spring clips (prev/next)
                out.add(StationZone.top(StationRecord.Role.BATCH, 0, 1.0, 11.0, 1.0, 11.0, h));
                out.add(StationZone.top(StationRecord.Role.PAGE, 0, 12.0, 15.5, 1.0, 5.0, h));
                out.add(StationZone.top(StationRecord.Role.PAGE, 1, 12.0, 15.5, 6.0, 10.0, h));
                addSealIfApplicable(out, phase, h);
            }
            case GEM_CUTTING -> {
                // Main gem, twin gem, dust hopper, material cradle, wheel
                out.add(StationZone.top(StationRecord.Role.GEM, 0, 1.0, 6.0, 1.0, 6.0, h));
                out.add(StationZone.top(StationRecord.Role.TWIN, 0, 10.0, 15.0, 1.0, 6.0, h));
                out.add(StationZone.top(StationRecord.Role.DUST, 0, 1.0, 5.0, 7.0, 11.0, h));
                out.add(StationZone.top(StationRecord.Role.MATERIAL, 0, 11.0, 15.0, 7.0, 11.0, h));
                out.add(StationZone.passive(StationRecord.Role.WHEEL, 0, 6.0, 10.0, 6.5, 11.0, h));
                addSealIfApplicable(out, phase, h);
            }
            case AUGMENTING -> {
                // Up to 3 affix stones on current page (vacancies have no hit region per §3.5)
                int visibleOnPage = totalEntries <= 0 ? 3 : Math.max(0, Math.min(3, totalEntries - page * 3));
                if (visibleOnPage >= 1) out.add(StationZone.top(StationRecord.Role.AFFIX, 0, 0.5, 5.0, 0.5, 4.0, h));
                if (visibleOnPage >= 2) out.add(StationZone.top(StationRecord.Role.AFFIX, 1, 5.75, 10.25, 0.5, 4.0, h));
                if (visibleOnPage >= 3) out.add(StationZone.top(StationRecord.Role.AFFIX, 2, 11.0, 15.5, 0.5, 4.0, h));
                // Gear, Enhancement well, page rocker (upper half prev=0, lower next=1)
                out.add(StationZone.top(StationRecord.Role.TARGET, 0, 5.0, 11.0, 5.0, 11.0, h));
                out.add(StationZone.top(StationRecord.Role.ENHANCEMENT, 0, 0.5, 4.5, 6.0, 10.0, h));
                out.add(StationZone.top(StationRecord.Role.PAGE, 0, 11.5, 15.5, 6.0, 8.0, h));
                out.add(StationZone.top(StationRecord.Role.PAGE, 1, 11.5, 15.5, 8.0, 10.0, h));
                // Upgrade path (index 0) and Reroll path (index 1)
                out.add(StationZone.top(StationRecord.Role.MODE, 0, 0.5, 5.0, 12.0, 15.5, h));
                out.add(StationZone.top(StationRecord.Role.MODE, 1, 11.0, 15.5, 12.0, 15.5, h));
                addSealIfApplicable(out, phase, h);
            }
            case SOCKETING -> {
                // Free ordinary-use strip is 0..16 / 0..2 (unclaimed zones start at v=3!)
                out.add(StationZone.top(StationRecord.Role.BASE, 0, 1.0, 7.0, 3.0, 10.0, h));
                out.add(StationZone.top(StationRecord.Role.ADDITION, 0, 9.0, 15.0, 3.0, 10.0, h));
                out.add(StationZone.passive(StationRecord.Role.SOCKET, 0, 2.0, 14.0, 10.0, 11.5, h));
                addSealIfApplicable(out, phase, h);
            }
        }

        if (phase != StationRecord.Phase.EMPTY) {
            out.add(StationZone.returnRim(h));
        }

        return List.copyOf(out);
    }

    private static void addSealIfApplicable(List<StationZone> out, StationRecord.Phase phase, double h) {
        if (phase == StationRecord.Phase.READY || phase == StationRecord.Phase.ARMING || phase == StationRecord.Phase.STAGED) {
            out.add(StationZone.top(StationRecord.Role.SEAL, 0, 6.0, 10.0, 12.0, 15.5, h));
        }
    }

    /** True if the local (u, v) top-face coordinate lies inside the vanilla smithing free strip 0..16 / 0..2. */
    public static boolean isSmithingFreeStrip(double u, double v) {
        return u >= 0.0 && u <= 16.0 && v >= 0.0 && v < 2.0;
    }

    private StationLayout() {}
}
