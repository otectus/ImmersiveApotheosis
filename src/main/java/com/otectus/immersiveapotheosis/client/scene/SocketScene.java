package com.otectus.immersiveapotheosis.client.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.SocketState;
import com.otectus.immersiveapotheosis.minigame.WorkPoint;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;

/**
 * Diegetic 3D Socketing & Sigils scene on {@code minecraft:smithing_table} (§3.6):
 * distinct operation palettes (emerald SOCKET, cyan ADD, crimson outward WITHDRAW, silver UNNAME),
 * clean alignment needles, and pressure-bracket retainer bars (no debug vertical sticks).
 */
public final class SocketScene implements StationScene.FamilyWorkRenderer {
    public static final SocketScene INSTANCE = new SocketScene();

    private SocketScene() {}

    @Override
    public void renderWork(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                           @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                           MultiBufferSource buffers, int packedLight, float partialTick) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        Matrix4f mat = pose.last().pose();
        double yBase = kind.inlayHeight + .91;

        StationRecord.Op op = localWork != null ? localWork.start.op() : StationScene.observerOperation(view);

        if (localWork != null && localWork.sim.legacyState() instanceof SocketState state) {
            float[] accent = switch (op) {
                case WITHDRAW -> new float[]{1.0F, 0.42F, 0.34F};
                case ADD -> new float[]{0.34F, 0.88F, 1.0F};
                case UNNAME -> new float[]{0.94F, 0.94F, 0.88F};
                default -> new float[]{0.38F, 0.96F, 0.64F};
            };

            StationScene.drawWorkRing(pose, lines, kind, facing, state.seat().x(), state.seat().y(),
                    280.0, accent[0], accent[1], accent[2], 0.95F);

            if (state.stage() == WorkStage.POSITION_GEM) {
                drawAngleTick(lines, mat, kind, facing, state.seat(), state.targetRotation(), 340.0, yBase, 0.32F, 1.0F, 0.50F);
                StationScene.drawWorkPoint(pose, lines, kind, facing, state.gemCenter().x(), state.gemCenter().y(),
                        0.85, 1.0F, 0.92F, 0.34F, 1.0F);
                drawAngleTick(lines, mat, kind, facing, state.gemCenter(), state.gemRotation(), 250.0, yBase + 0.06, 1.0F, 0.86F, 0.25F);

                if (state.seating() > 0.01) {
                    StationScene.drawWorkRing(pose, lines, kind, facing, state.seat().x(), state.seat().y(),
                            140.0 + 140.0 * state.seating(), 1.0F, 0.96F, 0.38F, 1.0F);
                }
            } else {
                for (SocketState.Prong p : state.prongs()) {
                    boolean active = p.index() == state.activeProng();
                    boolean inBand = p.pressure() >= state.pressureLow() && p.pressure() <= state.pressureHigh();
                    boolean over = p.pressure() > state.pressureHigh();

                    float pr = over ? 1.0F : (inBand ? 0.32F : (active ? 1.0F : 0.58F));
                    float pg = over ? 0.24F : (inBand ? 1.0F : (active ? 0.88F : 0.64F));
                    float pb = over ? 0.18F : (inBand ? 0.48F : (active ? 0.26F : 0.72F));
                    float pa = active ? 1.0F : 0.50F;

                    Vec3 hingeLoc = StationLayout.workToLocal(kind, p.hinge().x(), p.hinge().y());
                    Vec3 targLoc = StationLayout.workToLocal(kind, p.target().x(), p.target().y());
                    double t = Math.max(0.0, Math.min(1.0, p.bend()));
                    double curU = hingeLoc.x + (targLoc.x - hingeLoc.x) * t;
                    double curV = hingeLoc.z + (targLoc.z - hingeLoc.z) * t;

                    Vec3 wHinge = StationLayout.localToWorld(BlockPos.ZERO, facing, hingeLoc.x, yBase, hingeLoc.z);
                    Vec3 wTarg = StationLayout.localToWorld(BlockPos.ZERO, facing, targLoc.x, yBase, targLoc.z);
                    Vec3 wCur = StationLayout.localToWorld(BlockPos.ZERO, facing, curU, yBase + 0.10, curV);

                    StationScene.line(lines, mat, wHinge.x, wHinge.y, wHinge.z, wTarg.x, wTarg.y, wTarg.z,
                            accent[0], accent[1], accent[2], active ? 0.80F : 0.28F);
                    StationScene.line(lines, mat, wHinge.x, wHinge.y + 0.06, wHinge.z, wCur.x, wCur.y, wCur.z,
                            pr, pg, pb, pa);

                    if (active) {
                        StationScene.drawWorkPoint(pose, lines, kind, facing, p.hinge().x(), p.hinge().y(),
                                0.55, 1.0F, 0.90F, 0.32F, 1.0F);
                        StationScene.drawWorkPoint(pose, lines, kind, facing, p.target().x(), p.target().y(),
                                0.70, inBand ? 0.35F : accent[0], inBand ? 1.0F : accent[1], inBand ? 0.55F : accent[2], 1.0F);
                    }
                }
            }
        }
    }

    private static void drawAngleTick(VertexConsumer lines, Matrix4f mat, StationKind kind, byte facing,
                                      WorkPoint center, int degrees, double lenWork, double y,
                                      float r, float g, float b) {
        double rad = Math.toRadians(degrees);
        int ex = (int) Math.round(Math.max(0, Math.min(4095, center.x() + Math.cos(rad) * lenWork)));
        int ey = (int) Math.round(Math.max(0, Math.min(4095, center.y() + Math.sin(rad) * lenWork)));
        Vec3 a = StationLayout.workToLocal(kind, center.x(), center.y());
        Vec3 bLoc = StationLayout.workToLocal(kind, ex, ey);
        Vec3 wa = StationLayout.localToWorld(BlockPos.ZERO, facing, a.x, y, a.z);
        Vec3 wb = StationLayout.localToWorld(BlockPos.ZERO, facing, bLoc.x, y, bLoc.z);
        StationScene.line(lines, mat, wa.x, wa.y, wa.z, wb.x, wb.y, wb.z, r, g, b, 1.0F);
    }
}
