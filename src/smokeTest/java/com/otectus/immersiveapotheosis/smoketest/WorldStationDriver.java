package com.otectus.immersiveapotheosis.smoketest;

import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.minigame.AugmentState;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.minigame.WorkState;
import com.otectus.immersiveapotheosis.testsupport.WorldGestureDriver;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationZone;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Client-side physical world ray + use + gesture driver for the 1.2.0 smoke test agent (§5 6B).
 * Drives real {@code mc.gameMode.useItemOn} on exact station zone world coordinates without opening any GUI.
 */
final class WorldStationDriver {
    private WorldGestureDriver gestureDriver = new WorldGestureDriver(WorldGestureDriver.Mode.MOUSE);
    private int openedStationScreens = 0;

    void resetGesture(WorldGestureDriver.Mode mode) {
        this.gestureDriver = new WorldGestureDriver(mode);
    }

    void observeScreen(Minecraft mc) {
        if (mc.screen != null) {
            String name = mc.screen.getClass().getName();
            if (name.contains("ReforgingScreen") || name.contains("SalvagingScreen")
                    || name.contains("GemCuttingScreen") || name.contains("AugmentingScreen")
                    || name.contains("SmithingScreen")) {
                openedStationScreens++;
            }
        }
    }

    int openedStationScreens() {
        return openedStationScreens;
    }

    /** Aims the player's camera at the exact world center of {@code role:index} and fires real client useItemOn. */
    boolean useZone(Minecraft mc, BlockPos pos, StationRecord.Role role, int index, boolean crouching) {
        if (mc.level == null || mc.player == null || mc.gameMode == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        StationKind kind = StationHosts.kindOf(state);
        if (kind == null) return false;

        byte facing = StationLayout.computeFacing(pos, mc.player.getEyePosition());
        var pv = com.otectus.immersiveapotheosis.client.StationCache.getPublicView(mc.level, pos);
        if (pv != null) facing = pv.facing();

        StationRecord.Phase phase = pv != null ? pv.phase() : StationRecord.Phase.EMPTY;
        var ov = com.otectus.immersiveapotheosis.client.StationCache.ownerViewFor(mc.level.dimension().location(), pos);
        int page = ov != null ? ov.page() : 0;
        int total = ov != null ? ov.totalEntries() : 6;

        List<StationZone> zones = StationLayout.zones(kind, phase, page, total);
        StationZone zone = zones.stream().filter(z -> z.role() == role && z.index() == index).findFirst()
                .orElseGet(() -> zones.stream().filter(z -> z.role() == role).findFirst().orElse(null));
        // If client cache holds a stale OUTPUT view (e.g. ForgetS2C incarnation mismatch bug), still allow
        // aiming at the real tabletop staging coordinates just like a human clicking the table!
        if (zone == null) {
            List<StationZone> stagingZones = StationLayout.zones(kind, StationRecord.Phase.READY, page, total);
            zone = stagingZones.stream().filter(z -> z.role() == role && z.index() == index).findFirst()
                    .orElseGet(() -> stagingZones.stream().filter(z -> z.role() == role).findFirst().orElse(null));
        }
        if (zone == null) return false;

        Vec3 hit = StationRay.zoneWorldCenter(pos, facing, zone);
        aimAt(mc, hit);
        boolean prevShift = mc.player.isShiftKeyDown();
        mc.player.setShiftKeyDown(crouching);
        if (crouching && !prevShift && mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
        }
        Direction face = zone.verticalFrontRim() ? StationLayout.frontFace(facing) : Direction.UP;
        BlockHitResult bhr = new BlockHitResult(hit, face, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, bhr);
        if (crouching && !prevShift && mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
        }
        mc.player.setShiftKeyDown(prevShift);
        return true;
    }

    /** Computes the next physical gesture frame for the active client work simulation. */
    WorkInput nextWorkFrame(StationClient.ActiveWork work, boolean partialReforge) {
        if (work.sim.customState() instanceof ShortSeverSimulation sever) {
            return gestureDriver.stepShortSever(sever);
        }
        if (work.sim.customState() instanceof AugmentState aug) {
            return gestureDriver.stepAugment(aug);
        }
        WorkState legacy = work.sim.legacyState();
        if (legacy != null) {
            return gestureDriver.stepLegacy(legacy, partialReforge);
        }
        return WorkInput.IDLE;
    }

    static void aimAt(Minecraft mc, Vec3 target) {
        if (mc.player == null) return;
        Vec3 eye = mc.player.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double horiz = Math.hypot(dx, dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horiz)));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        mc.player.yHeadRot = yaw;
    }
}
