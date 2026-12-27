package com.otectus.immersiveapotheosis.mixin.client;

import com.otectus.immersiveapotheosis.client.StationFocus;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client-only camera pose override for optional SHOULDER/CINEMATIC station focus (§2.4). */
@Mixin(Camera.class)
public abstract class StationCameraMixin {
    @Shadow public abstract Vec3 getPosition();
    @Shadow public abstract float getYRot();
    @Shadow public abstract float getXRot();
    @Shadow protected abstract void setPosition(Vec3 pos);
    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "setup", at = @At("TAIL"))
    private void immersiveapotheosis$applyStationFocus(BlockGetter level, Entity entity, boolean detached,
                                                       boolean mirrored, float partialTick, CallbackInfo ci) {
        StationFocus.CameraPose pose = StationFocus.computePose(getPosition(), getYRot(), getXRot(), partialTick);
        if (pose != null) {
            setPosition(pose.pos());
            setRotation(pose.yaw(), pose.pitch());
        }
    }
}
