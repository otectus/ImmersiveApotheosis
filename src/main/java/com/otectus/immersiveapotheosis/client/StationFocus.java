package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * Client-local optional station camera controller ({@code OFF -> ENTERING -> ACTIVE -> LEAVING -> OFF}) (§2.4).
 * Uses smoothstep easing, FOV-aware distance fitting, mirrored-shoulder fallback, and hand suppression.
 * Never teleports the player, spawns a viewpoint entity, or increases reach.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class StationFocus {
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (isOverridingCamera()) {
            event.setCanceled(true);
        }
    }
    public enum State { OFF, ENTERING, ACTIVE, LEAVING }

    private static State state = State.OFF;
    @Nullable private static BlockPos targetPos;
    @Nullable private static StationKind targetKind;
    private static byte targetFacing = 2;
    private static ClientConfig.CameraMode activeMode = ClientConfig.CameraMode.WORLD;

    private static Vec3 startPos = Vec3.ZERO;
    private static float startYaw;
    private static float startPitch;
    private static Vec3 goalPos = Vec3.ZERO;
    private static float goalYaw;
    private static float goalPitch;

    private static float progress;
    private static int durationTicks = 8;
    private static boolean manualFocusRequested;

    public static State state() { return state; }
    public static boolean isFocused() { return state == State.ENTERING || state == State.ACTIVE; }
    public static boolean isOverridingCamera() { return state != State.OFF && activeMode != ClientConfig.CameraMode.WORLD; }
    public static boolean isCapturingMouse() { return isFocused() && activeMode != ClientConfig.CameraMode.WORLD; }

    public static void toggleManualFocus(BlockPos pos, StationKind kind, byte facing) {
        if (isFocused()) {
            beginExit();
            manualFocusRequested = false;
        } else {
            manualFocusRequested = true;
            ClientConfig.CameraMode preferred = ClientConfig.get(ClientConfig.CAMERA);
            if (preferred == ClientConfig.CameraMode.WORLD) {
                preferred = ClientConfig.CameraMode.SHOULDER;
            }
            enter(pos, kind, facing, preferred);
        }
    }

    public static void enterForWork(BlockPos pos, StationKind kind, byte facing) {
        ClientConfig.CameraMode mode = ClientConfig.get(ClientConfig.CAMERA);
        if (manualFocusRequested && mode == ClientConfig.CameraMode.WORLD) {
            mode = ClientConfig.CameraMode.SHOULDER;
        }
        enter(pos, kind, facing, mode);
    }

    public static void enter(BlockPos pos, StationKind kind, byte facing, ClientConfig.CameraMode requested) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            abortImmediate();
            return;
        }
        if (!StationCache.rules().allowFocus() || ClientConfig.get(ClientConfig.REDUCED_MOTION)
                || requested == ClientConfig.CameraMode.WORLD) {
            activeMode = ClientConfig.CameraMode.WORLD;
            state = State.OFF;
            targetPos = pos.immutable();
            targetKind = kind;
            targetFacing = facing;
            return;
        }

        Vec3 aim = StationLayout.localToWorld(pos, facing, 8.0, kind.inlayHeight, 8.0);
        double fovDeg = Math.max(30.0, Math.min(110.0, mc.options.fov().get()));
        double halfFovRad = Math.toRadians(fovDeg * 0.5);
        double aspect = mc.getWindow().getWidth() / (double) Math.max(1,mc.getWindow().getHeight());
        // Reserve the upper fifth for the decision card. Fit the far corners at narrow aspect ratios.
        double minDist = Math.max(.85, .78 / aspect) / Math.tan(halfFovRad) + .20;

        // Try preferred angle first, then alternate shoulder/overhead before falling back to WORLD.
        Vec3[] candidateLocals = requested == ClientConfig.CameraMode.CINEMATIC
                ? new Vec3[]{ new Vec3(8.0, kind.inlayHeight + 21.0, 17.0), new Vec3(12.5, kind.inlayHeight + 15.0, 24.0) }
                : new Vec3[]{ new Vec3(12.5, kind.inlayHeight + 15.0, 24.0), new Vec3(3.5, kind.inlayHeight + 15.0, 24.0), new Vec3(8.0, kind.inlayHeight + 20.0, 18.0) };

        Vec3 safePos = null;
        for (Vec3 localCam : candidateLocals) {
            Vec3 desired = StationLayout.localToWorld(pos, facing, localCam.x, localCam.y, localCam.z);
            Vec3 offset = desired.subtract(aim);
            double dist = offset.length();
            if (dist < minDist && dist > 1e-4) {
                desired = aim.add(offset.scale(minDist / dist));
            }
            safePos = checkObstruction(mc, pos, mc.player.getEyePosition(), aim, desired);
            if (safePos != null && safePos.distanceTo(aim) + .001 >= minDist) break;
            safePos = null;
        }
        if (safePos == null) {
            StationHud.notice(StationPresentation.text("blocked"));
            activeMode = ClientConfig.CameraMode.WORLD;
            state = State.OFF;
            return;
        }

        Vec3 look = aim.subtract(safePos).normalize();
        float yaw = (float) (Math.toDegrees(Math.atan2(-look.x, look.z)));
        float pitch = (float) (Math.toDegrees(-Math.asin(Mth.clamp(look.y, -1.0, 1.0))));

        Camera cam = mc.gameRenderer.getMainCamera();
        startPos = cam.getPosition();
        startYaw = cam.getYRot();
        startPitch = cam.getXRot();
        goalPos = safePos;
        goalYaw = yaw;
        goalPitch = pitch;
        targetPos = pos.immutable();
        targetKind = kind;
        targetFacing = facing;
        activeMode = requested;

        int ticks = ClientConfig.get(ClientConfig.TRANSITION_TICKS);
        if (ticks <= 0) {
            progress = 1.0F;
            state = State.ACTIVE;
        } else {
            durationTicks = ticks;
            progress = 0.0F;
            state = State.ENTERING;
        }
    }

    @Nullable
    private static Vec3 checkObstruction(Minecraft mc, BlockPos hostPos, Vec3 eye, Vec3 aim, Vec3 desired) {
        if (mc.level == null || mc.player == null) return null;
        Vec3 candidate = desired;
        BlockHitResult fromAim = mc.level.clip(new ClipContext(aim, candidate, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (fromAim.getType() == HitResult.Type.BLOCK && !fromAim.getBlockPos().equals(hostPos)) {
            double hitDist = aim.distanceTo(fromAim.getLocation());
            if (hitDist < 0.72) return null;
            candidate = aim.add(fromAim.getLocation().subtract(aim).scale(0.85));
        }
        // Check eye -> candidate against solid walls (COLLIDER ignores non-occluding torches/lanterns if clear)
        BlockHitResult fromEye = mc.level.clip(new ClipContext(eye, candidate, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (fromEye.getType() == HitResult.Type.BLOCK && !fromEye.getBlockPos().equals(hostPos)) {
            if (mc.level.getBlockState(fromEye.getBlockPos()).isSolidRender(mc.level, fromEye.getBlockPos())) {
                return null;
            }
        }
        Vec3[] offsets = {
                new Vec3(0.08, 0.08, 0), new Vec3(-0.08, 0.08, 0),
                new Vec3(0.08, -0.08, 0), new Vec3(-0.08, -0.08, 0)
        };
        for (Vec3 off : offsets) {
            BlockHitResult c = mc.level.clip(new ClipContext(aim, candidate.add(off), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (c.getType() == HitResult.Type.BLOCK && !c.getBlockPos().equals(hostPos)
                    && mc.level.getBlockState(c.getBlockPos()).isSolidRender(mc.level, c.getBlockPos())) {
                return null;
            }
        }
        return candidate;
    }

    public static void beginExit() {
        if (state == State.OFF || state == State.LEAVING) return;
        int inTicks = ClientConfig.get(ClientConfig.TRANSITION_TICKS);
        int outTicks = (int) Math.round(0.625 * inTicks);
        if (outTicks <= 0 || ClientConfig.get(ClientConfig.REDUCED_MOTION)) {
            abortImmediate();
            return;
        }
        durationTicks = outTicks;
        progress = 1.0F;
        state = State.LEAVING;
    }

    public static void abortImmediate() {
        state = State.OFF;
        activeMode = ClientConfig.CameraMode.WORLD;
        targetPos = null;
        targetKind = null;
        progress = 0.0F;
        manualFocusRequested = false;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (state == State.OFF) return;
        if (mc.level == null || mc.player == null || !mc.player.isAlive() || mc.player.hurtTime > 0
                || mc.screen != null || !mc.isWindowActive()) {
            abortImmediate();
            return;
        }
        if (state == State.ENTERING) {
            progress = Math.min(1.0F, progress + 1.0F / Math.max(1, durationTicks));
            if (progress >= 1.0F) state = State.ACTIVE;
        } else if (state == State.LEAVING) {
            progress = Math.max(0.0F, progress - 1.0F / Math.max(1, durationTicks));
            if (progress <= 0.0F) abortImmediate();
        }
    }

    public record CameraPose(Vec3 pos, float yaw, float pitch) {}

    /** Computes interpolated pose for {@code StationCameraMixin} after vanilla {@code Camera#setup}. */
    @Nullable
    public static CameraPose computePose(Vec3 vanillaPos, float vanillaYaw, float vanillaPitch, float partialTick) {
        if (!isOverridingCamera()) return null;
        try {
            float rawT = progress;
            if (state == State.ENTERING && durationTicks > 0) {
                rawT = Mth.clamp(progress + partialTick / durationTicks, 0.0F, 1.0F);
            } else if (state == State.LEAVING && durationTicks > 0) {
                rawT = Mth.clamp(progress - partialTick / durationTicks, 0.0F, 1.0F);
            }
            float t = rawT * rawT * (3.0F - 2.0F * rawT); // smoothstep t^2(3-2t)
            Vec3 fromPos = state == State.LEAVING ? vanillaPos : startPos;
            float fromYaw = state == State.LEAVING ? vanillaYaw : startYaw;
            float fromPitch = state == State.LEAVING ? vanillaPitch : startPitch;

            Vec3 pos = fromPos.lerp(goalPos, t);
            float yaw = fromYaw + Mth.wrapDegrees(goalYaw - fromYaw) * t;
            float pitch = Mth.lerp(t, fromPitch, goalPitch);
            return new CameraPose(pos, yaw, pitch);
        } catch (Throwable t) {
            abortImmediate();
            return null;
        }
    }

    private StationFocus() {}
}
