package com.otectus.immersiveapotheosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.world.StationBlockEntities;
import com.otectus.immersiveapotheosis.world.StationBlockEntity;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Dual-path station renderer guaranteeing each host is drawn by EXACTLY ONE renderer per frame (§2.1):
 * - {@link BlockEntityRenderer} for {@link StationBlockEntity} (Gem Cutting & Smithing retrofits).
 * - {@link RenderLevelStageEvent.Stage#AFTER_BLOCK_ENTITIES} for native Apotheosis BEs, upgraded retrofit snapshots
 *   before BE arrival, and empty look-target hints.
 */
public final class StationRenderer implements BlockEntityRenderer<StationBlockEntity> {
    private static final Set<BlockPos> RENDERED_BY_BER = new HashSet<>();

    public StationRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(StationBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        Level level = be.getLevel();
        if (level == null) return;
        BlockPos pos = be.getBlockPos();
        StationKind kind = StationHosts.kindOf(be.getBlockState());
        StationViewS2C view = StationCache.getPublicView(level, pos);
        if (kind == null || (!StationCache.rules().isStationActive(kind) && view == null)) return;

        RENDERED_BY_BER.add(pos.immutable());

        OwnerViewS2C ownerView = StationCache.ownerViewFor(level.dimension().location(), pos);
        byte facing = resolveClientFacing(level, pos, kind, view);
        StationRay.PickResult aimed = computeAimed(level, pos, kind, facing, view, ownerView);

        if (view == null && aimed == null) return;
        int light = StationScene.lightAt(level, pos);
        StationScene.renderHost(level, pos, kind, facing, view, ownerView, aimed, pose, buffers, light, partialTick);
    }

    @EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
    public static final class ModBusRegistration {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(StationBlockEntities.STATION.get(), StationRenderer::new);
        }
    }

    @EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
    public static final class LevelStageHandler {
        @SubscribeEvent
        public static void onRenderLevelStage(RenderLevelStageEvent event) {
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
            Minecraft mc = Minecraft.getInstance();
            Level level = mc.level;
            if (level == null || mc.player == null) {
                RENDERED_BY_BER.clear();
                return;
            }

            float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            Vec3 camPos = event.getCamera().getPosition();
            PoseStack pose = event.getPoseStack();
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            Set<BlockPos> drawn = new HashSet<>(RENDERED_BY_BER);
            RENDERED_BY_BER.clear();

            // 1. Render all cached public views not already drawn by our BER (native BEs + pre-BE retrofit snapshots).
            for (StationViewS2C view : StationCache.allPublicViews()) {
                if (!view.host().dimension().equals(level.dimension().location())) continue;
                BlockPos pos = view.host().pos();
                if (!drawn.add(pos)) continue;
                if (!level.isLoaded(pos) || camPos.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 625
                        || !event.getFrustum().isVisible(new net.minecraft.world.phys.AABB(pos).inflate(.15,.7,.15))) continue;
                StationKind kind = view.kind();
                OwnerViewS2C ov = StationCache.ownerViewFor(level.dimension().location(), pos);
                StationRay.PickResult aimed = computeAimed(level, pos, kind, view.facing(), view, ov);

                pose.pushPose();
                pose.translate(pos.getX() - camPos.x, pos.getY() - camPos.y, pos.getZ() - camPos.z);
                StationScene.renderHost(level, pos, kind, view.facing(), view, ov, aimed,
                        pose, buffers, StationScene.lightAt(level, pos), partialTick);
                pose.popPose();
            }

            // 2. Render empty look-target hints on an unclaimed station host if aimed at directly.
            if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = bhr.getBlockPos();
                if (!drawn.contains(pos)) {
                    StationKind kind = StationHosts.kindOf(level.getBlockState(pos));
                    if (kind != null && StationCache.rules().isStationActive(kind)) {
                        byte facing = resolveClientFacing(level, pos, kind, null);
                        StationRay.PickResult aimed = computeAimed(level, pos, kind, facing, null, null);
                        if (aimed != null) {
                            pose.pushPose();
                            pose.translate(pos.getX() - camPos.x, pos.getY() - camPos.y, pos.getZ() - camPos.z);
                            StationScene.renderHost(level, pos, kind, facing, null, null, aimed,
                                    pose, buffers, StationScene.lightAt(level, pos), partialTick);
                            pose.popPose();
                        }
                    }
                }
            }
            buffers.endBatch();
        }
    }

    public static byte resolveClientFacing(Level level, BlockPos pos, StationKind kind, @Nullable StationViewS2C view) {
        if (view != null) return view.facing();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            return StationLayout.computeFacing(pos, mc.player.getEyePosition());
        }
        return 2;
    }

    @Nullable
    public static StationRay.PickResult computeAimed(Level level, BlockPos pos, StationKind kind, byte facing,
                                                     @Nullable StationViewS2C view, @Nullable OwnerViewS2C ownerView) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.hitResult instanceof BlockHitResult bhr)
                || bhr.getType() != HitResult.Type.BLOCK || !bhr.getBlockPos().equals(pos)) {
            return null;
        }
        StationRecord.Phase phase = view != null ? view.phase() : StationRecord.Phase.EMPTY;
        int page = ownerView != null ? ownerView.page() : 0;
        int total = ownerView != null ? ownerView.totalEntries() : 0;
        Optional<StationRay.PickResult> pick = StationRay.pickPoint(
                pos, kind, facing, phase, page, total, bhr.getDirection(), bhr.getLocation(), mc.player.getEyePosition());
        return pick.orElse(null);
    }
}
