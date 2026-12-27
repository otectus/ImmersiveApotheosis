package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class StationLayoutTest {

    @Test
    void localWorldTransformsAreExactInversesAcrossAllFourFacings() {
        BlockPos pos = new BlockPos(100, 64, -42);
        double[][] pts = {{0, 12, 0}, {16, 16, 16}, {8, 12, 8}, {2.5, 14.25, 13.75}, {0.5, 16, 15.5}};
        for (byte facing = 0; facing < 4; facing++) {
            for (double[] p : pts) {
                Vec3 world = StationLayout.localToWorld(pos, facing, p[0], p[1], p[2]);
                Vec3 back = StationLayout.worldToLocal(pos, facing, world);
                assertEquals(p[0], back.x, 1e-9, "u mismatch facing=" + facing);
                assertEquals(p[1], back.y, 1e-9, "y mismatch facing=" + facing);
                assertEquals(p[2], back.z, 1e-9, "v mismatch facing=" + facing);
            }
        }
    }

    @Test
    void everyRenderedZoneCenterPicksItsExactOwnZoneAcrossAllHostsAndFacings() {
        BlockPos pos = new BlockPos(5, 70, 5);
        for (StationKind kind : StationKind.values()) {
            for (StationRecord.Phase phase : new StationRecord.Phase[]{
                    StationRecord.Phase.STAGED, StationRecord.Phase.READY, StationRecord.Phase.OUTPUT}) {
                List<StationZone> zones = StationLayout.zones(kind, phase, 0, 5);
                for (byte facing = 0; facing < 4; facing++) {
                    for (StationZone z : zones) {
                        Vec3 center = StationRay.zoneWorldCenter(pos, facing, z);
                        // Cast ray from above (for top zones) or in front (for front return rim)
                        Vec3 offset = z.verticalFrontRim()
                                ? StationLayout.localDirToWorld(facing, 0, 0, 1.5)
                                : new Vec3(0, 1.5, 0);
                        Vec3 origin = center.add(offset);
                        Vec3 dir = center.subtract(origin).normalize();
                        Optional<StationRay.PickResult> hit = StationRay.pick(
                                pos, kind, facing, phase, 0, 5, origin, dir, 5.0);
                        assertTrue(hit.isPresent(), "Missed zone " + z + " on " + kind + " facing " + facing);
                        assertEquals(z.role(), hit.get().zone().role(), "Wrong role on " + kind + " " + z);
                        assertEquals(z.index(), hit.get().zone().index(), "Wrong index on " + kind + " " + z);
                    }
                }
            }
        }
    }

    @Test
    void outerEdgeSixteenClampsCleanlyAndReducedHeightAppliesToReforgeAndAugment() {
        assertEquals(12.0, StationKind.SIMPLE_REFORGING.surfaceHeight);
        assertEquals(12.0, StationKind.REFORGING.surfaceHeight);
        assertEquals(12.0, StationKind.AUGMENTING.surfaceHeight);
        assertEquals(16.0, StationKind.SALVAGING.surfaceHeight);
        assertEquals(16.0, StationKind.GEM_CUTTING.surfaceHeight);
        assertEquals(16.0, StationKind.SOCKETING.surfaceHeight);
        assertEquals(16.25, StationKind.GEM_CUTTING.inlayHeight);

        StationZone edge = StationZone.top(StationRecord.Role.TRAY, 0, 0.0, 16.0, 0.0, 16.0, 16.0);
        assertTrue(edge.containsTop(16.0, 16.0));
        assertFalse(edge.containsTop(-0.01, 8.0));
    }

    @Test
    void computeFacingBreaksTiesTowardZThenSouth() {
        BlockPos pos = new BlockPos(0, 64, 0);
        assertEquals(2, StationLayout.computeFacing(pos, new Vec3(1.5, 66, 1.5))); // |dx|==|dz|, dz>0 -> South (2)
        assertEquals(0, StationLayout.computeFacing(pos, new Vec3(1.5, 66, -0.5))); // |dx|==|dz|, dz<0 -> North (0)
        assertEquals(1, StationLayout.computeFacing(pos, new Vec3(3.5, 66, 0.5))); // East (1)
        assertEquals(3, StationLayout.computeFacing(pos, new Vec3(-2.5, 66, 0.5))); // West (3)
    }

    @Test
    void smithingFreeStripRemainsClearOfHandsOnMarks() {
        assertTrue(StationLayout.isSmithingFreeStrip(8.0, 1.0));
        assertFalse(StationLayout.isSmithingFreeStrip(8.0, 3.5));
        for (StationZone z : StationLayout.zones(StationKind.SOCKETING, StationRecord.Phase.STAGED, 0, 0)) {
            if (!z.verticalFrontRim()) {
                assertTrue(z.v0() >= 2.0, "Smithing zone " + z + " intrudes into vanilla free strip 0..2!");
            }
        }
    }

    @Test
    void augmentingLastPageOmitsVacantAffixHitRegions() {
        // 4 total entries -> page 1 has only 1 affix stone!
        List<StationZone> page1 = StationLayout.zones(StationKind.AUGMENTING, StationRecord.Phase.STAGED, 1, 4);
        long affixCount = page1.stream().filter(z -> z.role() == StationRecord.Role.AFFIX).count();
        assertEquals(1, affixCount);
    }
}
