package com.otectus.immersiveapotheosis.client.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.CuttingState;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;

/**
 * Diegetic 3D work visualization for the Gem Cutting Table (§3.4):
 * stone orientation needle vs gold target notch (ALIGN), curved emerald depth gauge & amber heat warning rim (GRIND),
 * and 12 crystalline polish sector ticks (POLISH).
 */
public final class CuttingScene {

    public static void register() {
        StationScene.registerFamilyRenderer(StationKind.GEM_CUTTING, CuttingScene::render);
    }

    private static void render(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                               @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                               MultiBufferSource buffers, int packedLight, float partialTick) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        Matrix4f mat = pose.last().pose();

        if (localWork != null && localWork.sim.legacyState() instanceof CuttingState state) {
            float heat = (float) state.heat();
            boolean hot = heat > 0.76F;
            float wr = hot ? 1.0F : 0.62F;
            float wg = hot ? Math.max(0.20F, 0.80F - (heat - 0.76F) * 2.5F) : 0.86F;
            float wb = hot ? 0.12F : 0.96F;

            // Main lapidary ring + live radial heat arc along outer rim
            StationScene.drawWorkRing(pose, lines, kind, facing,
                    state.gemCenter().x(), state.gemCenter().y(), 690.0, wr, wg, wb, 0.92F);
            if (heat > 0.04F) {
                StationScene.drawWorkArc(pose, lines, kind, facing,
                        state.gemCenter().x(), state.gemCenter().y(), 760.0,
                        -Math.PI * 0.5, -Math.PI * 0.5 + Math.PI * 2.0 * Math.min(1.0, heat),
                        0.20, hot ? 1.0F : 1.0F, hot ? 0.24F : 0.76F, hot ? 0.10F : 0.22F, 0.95F);
            }

            // ALIGN_FACETS: crisp white current orientation needle vs bright gold target orientation notch!
            if (state.stage() == WorkStage.ALIGN_FACETS) {
                double diff = Math.abs((((state.gemRotation() - state.targetRotation()) % 360) + 540) % 360 - 180);
                boolean aligned = diff <= 4.0 * localWork.start.assist();
                drawAngleNeedle(lines, mat, kind, facing, state.gemCenter().x(), state.gemCenter().y(),
                        state.targetRotation(), 520.0, 820.0, 0.22,
                        aligned ? 0.30F : 1.0F, aligned ? 1.0F : 0.84F, aligned ? 0.52F : 0.22F);
                drawAngleNeedle(lines, mat, kind, facing, state.gemCenter().x(), state.gemCenter().y(),
                        state.gemRotation(), 180.0, 660.0, 0.26, 1.0F, 1.0F, 1.0F);
            }

            for (int i = 0; i < state.facets().size(); i++) {
                CuttingState.Facet f = state.facets().get(i);
                boolean active = i == state.activeFacet();
                float fr = f.locked() ? 0.35F : (active ? 1.0F : 0.58F);
                float fg = f.locked() ? 0.96F : (active ? 0.88F : 0.68F);
                float fb = f.locked() ? 0.62F : (active ? 0.25F : 0.78F);
                StationScene.drawWorkPoint(pose, lines, kind, facing, f.contact().x(), f.contact().y(),
                        active ? 0.95 : 0.50, fr, fg, fb, active ? 1.0F : 0.45F);

                // GRIND_FACETS: curved emerald depth target bracket [0.90..1.04] + live depth fill around active facet!
                if (active && state.stage() == WorkStage.GRIND_FACETS) {
                    double ratio = f.targetDepth() > 1e-4 ? f.depth() / f.targetDepth() : 0.0;
                    boolean inBand = ratio >= 0.90 && ratio <= 1.06;
                    boolean overcut = ratio > 1.06;
                    double base = -Math.PI * 0.5;
                    StationScene.drawWorkArc(pose, lines, kind, facing, f.contact().x(), f.contact().y(),
                            200.0, base + Math.PI * 2.0 * 0.88, base + Math.PI * 2.0 * 1.0,
                            0.22, 0.30F, 1.0F, 0.54F, 1.0F);
                    if (ratio > 0.02) {
                        StationScene.drawWorkArc(pose, lines, kind, facing, f.contact().x(), f.contact().y(),
                                155.0, base, base + Math.PI * 2.0 * Math.min(1.05, ratio),
                                0.25, overcut ? 1.0F : (inBand ? 0.35F : 0.45F),
                                overcut ? 0.24F : (inBand ? 1.0F : 0.88F),
                                overcut ? 0.20F : (inBand ? 0.55F : 1.0F), 1.0F);
                    }
                }

                // POLISH_FACETS: 12 crisp sector ticks around active facet
                if (active && state.stage() == WorkStage.POLISH_FACETS) {
                    for (int s = 0; s < 12; s++) {
                        boolean polished = (f.polishMask() & (1 << s)) != 0;
                        double a = -Math.PI + (s + 0.5) * (Math.PI * 2.0 / 12.0);
                        int sx = (int) Math.round(Math.max(0, Math.min(4095, f.contact().x() + Math.cos(a) * 185.0)));
                        int sy = (int) Math.round(Math.max(0, Math.min(4095, f.contact().y() + Math.sin(a) * 185.0)));
                        StationScene.drawWorkPoint(pose, lines, kind, facing, sx, sy, 0.38,
                                polished ? 0.42F : 1.0F, polished ? 0.98F : 0.84F, polished ? 1.0F : 0.32F, 0.95F);
                    }
                }
            }
        }
    }

    private static void drawAngleNeedle(VertexConsumer lines, Matrix4f mat, StationKind kind, byte facing,
                                        int cx, int cy, int degrees, double r0, double r1, double yLift,
                                        float r, float g, float b) {
        double rad = Math.toRadians(degrees);
        int x0 = (int) Math.round(Math.max(0, Math.min(4095, cx + Math.cos(rad) * r0)));
        int y0 = (int) Math.round(Math.max(0, Math.min(4095, cy + Math.sin(rad) * r0)));
        int x1 = (int) Math.round(Math.max(0, Math.min(4095, cx + Math.cos(rad) * r1)));
        int y1 = (int) Math.round(Math.max(0, Math.min(4095, cy + Math.sin(rad) * r1)));
        Vec3 l0 = StationLayout.workToLocal(kind, x0, y0);
        Vec3 l1 = StationLayout.workToLocal(kind, x1, y1);
        Vec3 w0 = StationLayout.localToWorld(BlockPos.ZERO, facing, l0.x, kind.inlayHeight + .72 + yLift, l0.z);
        Vec3 w1 = StationLayout.localToWorld(BlockPos.ZERO, facing, l1.x, kind.inlayHeight + .72 + yLift, l1.z);
        StationScene.line(lines, mat, w0.x, w0.y, w0.z, w1.x, w1.y, w1.z, r, g, b, 1.0F);
    }

    private CuttingScene() {}
}
