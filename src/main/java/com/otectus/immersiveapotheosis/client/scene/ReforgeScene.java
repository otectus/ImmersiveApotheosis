package com.otectus.immersiveapotheosis.client.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.ReforgeState;
import com.otectus.immersiveapotheosis.minigame.WorkPoint;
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
import java.util.List;

/**
 * Diegetic 3D work visualization for Simple (bronze/ember) and Full (silver/amethyst) Reforging Tables:
 * glowing radial heat bracket arcs, concentric hammer force target ring, and luminous traced arcane seal.
 */
public final class ReforgeScene {

    public static void register() {
        StationScene.registerFamilyRenderer(StationKind.SIMPLE_REFORGING, ReforgeScene::render);
        StationScene.registerFamilyRenderer(StationKind.REFORGING, ReforgeScene::render);
    }

    private static void render(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                               @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                               MultiBufferSource buffers, int packedLight, float partialTick) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        Matrix4f mat = pose.last().pose();
        boolean full = kind == StationKind.REFORGING;

        if (localWork != null && localWork.sim.legacyState() instanceof ReforgeState state) {
            for (ReforgeState.Anchor a : state.anchors()) {
                boolean active = a.index() == state.activeAnchor();
                float heat = (float) Math.min(1.0, a.heat());
                boolean hot = heat >= state.heatLow() && heat <= state.heatHigh();
                boolean overheated = heat > state.heatHigh();

                float r = a.struck() ? (full ? 0.78F : 0.96F)
                        : (overheated ? 1.0F : (hot ? 0.35F : Math.min(1.0F, 0.55F + 0.45F * heat)));
                float g = a.struck() ? (full ? 0.56F : 0.76F)
                        : (overheated ? 0.20F : (hot ? 1.0F : 0.32F + 0.50F * heat));
                float b = a.struck() ? (full ? 1.0F : 0.35F)
                        : (overheated ? 0.15F : (hot ? 0.52F : 0.16F));

                StationScene.drawWorkPoint(pose, lines, kind, facing, a.point().x(), a.point().y(),
                        active ? 1.05 : 0.60, r, g, b, active ? 1.0F : 0.55F);

                if (active && state.stage() == WorkStage.HEAT_BINDINGS) {
                    // Radial temperature gauge around active anchor with crisp emerald target bracket [heatLow..heatHigh]!
                    double baseAng = -Math.PI * 0.5;
                    double targetStart = baseAng + Math.PI * 2.0 * state.heatLow();
                    double targetEnd = baseAng + Math.PI * 2.0 * state.heatHigh();
                    StationScene.drawWorkArc(pose, lines, kind, facing, a.point().x(), a.point().y(),
                            195.0, targetStart, targetEnd, 0.22, 0.30F, 1.0F, 0.52F, 1.0F);
                    if (heat > 0.02F) {
                        double fillEnd = baseAng + Math.PI * 2.0 * Math.min(1.0, heat);
                        StationScene.drawWorkArc(pose, lines, kind, facing, a.point().x(), a.point().y(),
                                155.0, baseAng, fillEnd, 0.24,
                                overheated ? 1.0F : (hot ? 0.38F : 1.0F),
                                overheated ? 0.22F : (hot ? 1.0F : 0.62F),
                                overheated ? 0.12F : (hot ? 0.48F : 0.16F), 1.0F);
                    }
                } else if (active && state.stage() == WorkStage.STRIKE_ANCHORS) {
                    // Fixed emerald target force ring + contracting hammer charge ring!
                    double targetRadius = 210.0 * (1.0 - 0.62 * Math.min(1.0, a.targetForce()));
                    double chargeRadius = 210.0 * (1.0 - 0.62 * Math.min(1.0, state.hammerCharge()));
                    boolean inForceBand = Math.abs(state.hammerCharge() - a.targetForce()) <= state.forceTolerance();
                    StationScene.drawWorkRing(pose, lines, kind, facing, a.point().x(), a.point().y(),
                            targetRadius, 0.30F, 1.0F, 0.54F, 0.95F);
                    StationScene.drawWorkRing(pose, lines, kind, facing, a.point().x(), a.point().y(),
                            chargeRadius, inForceBand ? 0.35F : 1.0F, inForceBand ? 1.0F : 0.82F, inForceBand ? 0.55F : 0.24F, 1.0F);
                }
            }

            if (state.stage() == WorkStage.TRACE_SEAL) {
                List<WorkPoint> path = state.sealPath();
                int doneIdx = (int) Math.floor(state.traceProgress() * path.size());
                for (int i = 0; i < path.size() - 1; i++) {
                    WorkPoint p0 = path.get(i);
                    WorkPoint p1 = path.get(i + 1);
                    Vec3 l0 = StationLayout.workToLocal(kind, p0.x(), p0.y());
                    Vec3 l1 = StationLayout.workToLocal(kind, p1.x(), p1.y());
                    Vec3 w0 = StationLayout.localToWorld(BlockPos.ZERO, facing, l0.x, kind.inlayHeight + .91, l0.z);
                    Vec3 w1 = StationLayout.localToWorld(BlockPos.ZERO, facing, l1.x, kind.inlayHeight + .91, l1.z);
                    boolean traced = i < doneIdx;
                    float r = traced ? (full ? 0.80F : 1.0F) : 0.58F;
                    float g = traced ? (full ? 0.56F : 0.78F) : 0.52F;
                    float b = traced ? (full ? 1.0F : 0.32F) : 0.48F;
                    StationScene.line(lines, mat, w0.x, w0.y, w0.z, w1.x, w1.y, w1.z, r, g, b, traced ? 1.0F : 0.42F);
                }
                if (doneIdx < path.size()) {
                    WorkPoint next = path.get(doneIdx);
                    StationScene.drawWorkPoint(pose, lines, kind, facing, next.x(), next.y(), 0.95, 1.0F, 0.94F, 0.36F, 1.0F);
                }
            }
        }
    }

    private ReforgeScene() {}
}
