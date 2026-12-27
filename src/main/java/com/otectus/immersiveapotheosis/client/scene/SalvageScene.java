package com.otectus.immersiveapotheosis.client.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.SalvageState;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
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
 * Diegetic 3D work visualization for the Salvaging Table (§3.3):
 * glowing seam traces, moving white cut target, outward extraction arrows with moving component ring, or short-sever target.
 */
public final class SalvageScene {

    public static void register() {
        StationScene.registerFamilyRenderer(StationKind.SALVAGING, SalvageScene::render);
    }

    private static void render(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                               @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                               MultiBufferSource buffers, int packedLight, float partialTick) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        Matrix4f mat = pose.last().pose();

        if (localWork != null && localWork.sim.customState() instanceof ShortSeverSimulation sever) {
            StationScene.renderGenericWorkMarker(kind, facing, view, localWork, pose, buffers);
            return;
        }

        if (localWork != null && localWork.sim.legacyState() instanceof SalvageState state) {
            List<SalvageState.Component> parts = state.components();
            for (int i = 0; i < parts.size(); i++) {
                SalvageState.Component c = parts.get(i);
                if (c.removed()) continue;
                boolean active = i == state.activeComponent();

                if (state.stage() == WorkStage.CUT_SEAMS) {
                    List<WorkPoint> seam = c.seam();
                    int doneIdx = (int) Math.floor(c.seamProgress() * seam.size());
                    for (int s = 0; s < seam.size() - 1; s++) {
                        WorkPoint p0 = seam.get(s);
                        WorkPoint p1 = seam.get(s + 1);
                        Vec3 l0 = StationLayout.workToLocal(kind, p0.x(), p0.y());
                        Vec3 l1 = StationLayout.workToLocal(kind, p1.x(), p1.y());
                        Vec3 w0 = StationLayout.localToWorld(BlockPos.ZERO, facing, l0.x, kind.inlayHeight + .91, l0.z);
                        Vec3 w1 = StationLayout.localToWorld(BlockPos.ZERO, facing, l1.x, kind.inlayHeight + .91, l1.z);
                        boolean cut = s < doneIdx;
                        float r = cut ? 0.34F : (active ? 1.0F : 0.45F);
                        float g = cut ? 0.96F : (active ? 0.80F : 0.45F);
                        float b = cut ? 0.52F : (active ? 0.22F : 0.45F);
                        StationScene.line(lines, mat, w0.x, w0.y, w0.z, w1.x, w1.y, w1.z, r, g, b, active ? 1.0F : 0.42F);
                    }
                    if (active && doneIdx < seam.size()) {
                        WorkPoint next = seam.get(doneIdx);
                        StationScene.drawWorkPoint(pose, lines, kind, facing, next.x(), next.y(), 0.85, 1.0F, 1.0F, 1.0F, 1.0F);
                    }
                } else if (state.stage() == WorkStage.EXTRACT_COMPONENTS) {
                    WorkPoint cur = new WorkPoint(
                            (int) Math.round(c.center().x() + (c.extractionTarget().x() - c.center().x()) * c.extractionProgress()),
                            (int) Math.round(c.center().y() + (c.extractionTarget().y() - c.center().y()) * c.extractionProgress()));
                    Vec3 lc = StationLayout.workToLocal(kind, cur.x(), cur.y());
                    Vec3 lt = StationLayout.workToLocal(kind, c.extractionTarget().x(), c.extractionTarget().y());
                    Vec3 wc = StationLayout.localToWorld(BlockPos.ZERO, facing, lc.x, kind.inlayHeight + .94, lc.z);
                    Vec3 wt = StationLayout.localToWorld(BlockPos.ZERO, facing, lt.x, kind.inlayHeight + .94, lt.z);
                    float alpha = active ? 1.0F : 0.32F;
                    StationScene.line(lines, mat, wc.x, wc.y, wc.z, wt.x, wt.y, wt.z, 0.35F, 0.84F, 1.0F, alpha);
                    if (active) {
                        StationScene.drawWorkRing(pose, lines, kind, facing, cur.x(), cur.y(), 120.0, 1.0F, 0.92F, 0.32F, 1.0F);
                        StationScene.drawWorkPoint(pose, lines, kind, facing, c.extractionTarget().x(), c.extractionTarget().y(), 0.78, 0.35F, 1.0F, 0.62F, 1.0F);
                    }
                }
            }
        }
    }

    private SalvageScene() {}
}
