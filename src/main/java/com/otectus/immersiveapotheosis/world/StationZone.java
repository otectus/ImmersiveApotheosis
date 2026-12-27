package com.otectus.immersiveapotheosis.world;

import java.util.Objects;

/**
 * Pure immutable local-space interaction zone in 16-unit block coordinates.
 * Viewed from the front, {@code u} increases right and {@code v} increases toward the operator.
 */
public record StationZone(
        StationRecord.Role role,
        int index,
        double u0,
        double u1,
        double v0,
        double v1,
        double y0,
        double y1,
        boolean verticalFrontRim,
        boolean interactive
) {
    public StationZone {
        Objects.requireNonNull(role, "role");
        if (index < 0) throw new IllegalArgumentException("negative zone index");
        if (u1 < u0 || v1 < v0 || y1 < y0) throw new IllegalArgumentException("inverted bounds");
    }

    /** Top-face footprint [u0, u1) x [v0, v1) at surface height H with picking slab [H-0.125, H+0.125]. */
    public static StationZone top(StationRecord.Role role, int index, double u0, double u1, double v0, double v1, double surfaceH) {
        return new StationZone(role, index, u0, u1, v0, v1, surfaceH - 0.125, surfaceH + 0.125, false, true);
    }

    /** Informational top-face zone (never supersedes physical inputs). */
    public static StationZone passive(StationRecord.Role role, int index, double u0, double u1, double v0, double v1, double surfaceH) {
        return new StationZone(role, index, u0, u1, v0, v1, surfaceH - 0.125, surfaceH + 0.125, false, false);
    }

    /** Vertical front return rim at v=16, u=2..14, y=H-3..H per §2.4. */
    public static StationZone returnRim(double surfaceH) {
        return new StationZone(StationRecord.Role.RETURN, 0, 2.0, 14.0, 16.0, 16.0, surfaceH - 3.0, surfaceH, true, true);
    }

    public double centerU() { return 0.5 * (u0 + u1); }
    public double centerV() { return 0.5 * (v0 + v1); }
    public double centerY() { return 0.5 * (y0 + y1); }
    public double widthU() { return u1 - u0; }
    public double depthV() { return v1 - v0; }

    public boolean containsTop(double u, double v) {
        if (verticalFrontRim) return false;
        double cu = u == 16.0 ? Math.nextDown(16.0) : u;
        double cv = v == 16.0 ? Math.nextDown(16.0) : v;
        return cu >= u0 && cu < u1 && cv >= v0 && cv < v1;
    }

    public boolean containsFrontRim(double u, double y) {
        if (!verticalFrontRim) return false;
        double cu = u == 16.0 ? Math.nextDown(16.0) : u;
        double cy = y == y1 ? Math.nextDown(y1) : y;
        return cu >= u0 && cu < u1 && cy >= y0 && cy < y1;
    }
}
