package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Pure local-space ray picker shared by server routing and client aim/rendering,
 * plus server-authoritative raycast verification against occlusion, reach, and hit agreement.
 */
public final class StationRay {
    private static final double EPS = 1e-7;
    public static final double HIT_AGREEMENT_BLOCKS = 0.125;

    public record PickResult(StationZone zone, Direction face, Vec3 worldHit, Vec3 localHit, double distance) {}

    /**
     * Picks the nearest matching zone from a ray {@code (origin, dir)} up to {@code maxDistance} blocks.
     * Physical interactive zones take precedence over passive informational hints; ties break by Role wireId then index.
     */
    public static Optional<PickResult> pick(BlockPos pos, StationKind kind, byte facing,
                                            StationRecord.Phase phase, int page, int totalEntries,
                                            Vec3 origin, Vec3 dir, double maxDistance) {
        List<StationZone> zones = StationLayout.zones(kind, phase, page, totalEntries);
        if (zones.isEmpty()) return Optional.empty();

        Vec3 normDir = dir.normalize();
        Vec3 localOrigin = StationLayout.worldToLocal(pos, facing, origin);
        Vec3 localDir = StationLayout.worldDirToLocal(facing, normDir);
        double maxDistUnits = maxDistance * 16.0;

        PickResult bestInteractive = null;
        PickResult bestPassive = null;

        // 1. Intersect top plane y = H (slab H-0.125..H+0.125 projected to H)
        double h = kind.surfaceHeight;
        if (Math.abs(localDir.y) > EPS) {
            double t = (h - localOrigin.y) / localDir.y;
            if (t >= 0.0 && t <= maxDistUnits) {
                double u = localOrigin.x + localDir.x * t;
                double v = localOrigin.z + localDir.z * t;
                if (u >= 0.0 && u <= 16.0 && v >= 0.0 && v <= 16.0) {
                    Vec3 localHit = new Vec3(u, h, v);
                    Vec3 worldHit = StationLayout.localToWorld(pos, facing, u, h, v);
                    double distBlocks = t / 16.0;
                    for (StationZone z : zones) {
                        if (!z.containsTop(u, v)) continue;
                        PickResult cand = new PickResult(z, Direction.UP, worldHit, localHit, distBlocks);
                        if (z.interactive()) bestInteractive = prefer(bestInteractive, cand);
                        else bestPassive = prefer(bestPassive, cand);
                    }
                }
            }
        }

        // 2. Intersect vertical front return rim at v = 16, u = 2..14, y = H-3..H
        if (Math.abs(localDir.z) > EPS) {
            double t = (16.0 - localOrigin.z) / localDir.z;
            if (t >= 0.0 && t <= maxDistUnits) {
                double u = localOrigin.x + localDir.x * t;
                double y = localOrigin.y + localDir.y * t;
                if (u >= 0.0 && u <= 16.0 && y >= 0.0 && y <= 16.0) {
                    Vec3 localHit = new Vec3(u, y, 16.0);
                    Vec3 worldHit = StationLayout.localToWorld(pos, facing, u, y, 16.0);
                    double distBlocks = t / 16.0;
                    Direction frontFace = StationLayout.frontFace(facing);
                    for (StationZone z : zones) {
                        if (!z.containsFrontRim(u, y)) continue;
                        PickResult cand = new PickResult(z, frontFace, worldHit, localHit, distBlocks);
                        if (z.interactive()) bestInteractive = prefer(bestInteractive, cand);
                        else bestPassive = prefer(bestPassive, cand);
                    }
                }
            }
        }

        return Optional.ofNullable(bestInteractive != null ? bestInteractive : bestPassive);
    }

    /**
     * Resolves a direct point hit (from a BlockHitResult) onto the matching zone without re-casting.
     * Used when verifying a vanilla RightClickBlock hit location.
     */
    public static Optional<PickResult> pickPoint(BlockPos pos, StationKind kind, byte facing,
                                                 StationRecord.Phase phase, int page, int totalEntries,
                                                 Direction hitFace, Vec3 worldHit, Vec3 eyePos) {
        List<StationZone> zones = StationLayout.zones(kind, phase, page, totalEntries);
        if (zones.isEmpty()) return Optional.empty();

        Vec3 local = StationLayout.worldToLocal(pos, facing, worldHit);
        double dist = eyePos.distanceTo(worldHit);
        PickResult bestInteractive = null;
        PickResult bestPassive = null;

        if (hitFace == Direction.UP || Math.abs(local.y - kind.surfaceHeight) <= 0.25) {
            double u = clamp16(local.x);
            double v = clamp16(local.z);
            Vec3 projLocal = new Vec3(u, kind.surfaceHeight, v);
            Vec3 projWorld = StationLayout.localToWorld(pos, facing, u, kind.surfaceHeight, v);
            for (StationZone z : zones) {
                if (!z.containsTop(u, v)) continue;
                PickResult cand = new PickResult(z, Direction.UP, projWorld, projLocal, dist);
                if (z.interactive()) bestInteractive = prefer(bestInteractive, cand);
                else bestPassive = prefer(bestPassive, cand);
            }
        }
        Direction front = StationLayout.frontFace(facing);
        if (bestInteractive == null && (hitFace == front || Math.abs(local.z - 16.0) <= 0.25)) {
            double u = clamp16(local.x);
            double y = local.y;
            for (StationZone z : zones) {
                if (!z.containsFrontRim(u, y)) continue;
                PickResult cand = new PickResult(z, front, worldHit, new Vec3(u, y, 16.0), dist);
                if (z.interactive()) bestInteractive = prefer(bestInteractive, cand);
                else bestPassive = prefer(bestPassive, cand);
            }
        }
        return Optional.ofNullable(bestInteractive != null ? bestInteractive : bestPassive);
    }

    /**
     * Server-side line-of-sight and reach verification to a target world point on {@code pos}.
     * Rejects unloaded segments, occlusion by another block, wrong host, and out-of-reach points.
     */
    public static boolean verifyLineOfSight(ServerPlayer player, BlockPos pos, Vec3 targetWorld, double maxReach) {
        Vec3 eye = player.getEyePosition();
        double dist = eye.distanceTo(targetWorld);
        if (!Double.isFinite(dist) || dist > maxReach + 0.05) return false;
        Vec3 dir = targetWorld.subtract(eye);
        double len = dir.length();
        Vec3 end = len > 1e-6 ? eye.add(dir.scale((len + 0.06) / len)) : targetWorld;
        BlockHitResult clip = player.level().clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (clip.getType() != HitResult.Type.BLOCK) return false;
        if (!clip.getBlockPos().equals(pos)) return false;
        return clip.getLocation().distanceTo(targetWorld) <= HIT_AGREEMENT_BLOCKS + 0.15;
    }

    /** Computes the world center of a zone (used by keyboard-mark targeting and renderer placement). */
    public static Vec3 zoneWorldCenter(BlockPos pos, byte facing, StationZone zone) {
        return StationLayout.localToWorld(pos, facing, zone.centerU(), zone.centerY(), zone.centerV());
    }

    private static double clamp16(double value) {
        return Math.max(0.0, Math.min(16.0, value));
    }

    private static PickResult prefer(@Nullable PickResult current, PickResult candidate) {
        if (current == null) return candidate;
        if (candidate.distance() + 1e-6 < current.distance()) return candidate;
        if (Math.abs(candidate.distance() - current.distance()) <= 1e-6) {
            int rCmp = Integer.compare(candidate.zone().role().wireId(), current.zone().role().wireId());
            if (rCmp < 0) return candidate;
            if (rCmp == 0 && candidate.zone().index() < current.zone().index()) return candidate;
        }
        return current;
    }

    private StationRay() {}
}
