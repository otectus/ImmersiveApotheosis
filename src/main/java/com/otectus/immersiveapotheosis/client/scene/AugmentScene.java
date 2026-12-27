package com.otectus.immersiveapotheosis.client.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationScene;
import com.otectus.immersiveapotheosis.minigame.AugmentState;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;

/**
 * Diegetic 3D work visualization for the Augmenting Table (§3.5):
 * smooth continuous star-cube crystal motif (gold clockwise for UPGRADE vs violet counter-clockwise for REROLL),
 * attunement charge bracket ring [0.75..1.00], and rhythmic closing beat halo during {@code BIND_RUNE}.
 */
public final class AugmentScene {

    public static void register() {
        StationScene.registerFamilyRenderer(StationKind.AUGMENTING, AugmentScene::render);
    }

    private static void render(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                               @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                               MultiBufferSource buffers, int packedLight, float partialTick) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        Matrix4f mat = pose.last().pose();
        Minecraft mc = Minecraft.getInstance();
        double continuousTicks = (mc.level != null ? (mc.level.getGameTime() % 24000L) : view.sequence()) + partialTick;

        if (com.otectus.immersiveapotheosis.config.ClientConfig.get(
                com.otectus.immersiveapotheosis.config.ClientConfig.REDUCED_MOTION)) continuousTicks=0;
        boolean reroll = localWork != null && localWork.sim.customState() instanceof AugmentState st && st.reroll();
        double spinDir = reroll ? -1.0 : 1.0;

        // Smooth continuous dual rotating star-cube prism above center (zero 5 Hz view.sequence() stutter!)
        drawStarCube(lines, mat, facing, kind.inlayHeight + 2.2, continuousTicks * 0.08 * spinDir, reroll);

        if (localWork != null && localWork.sim.customState() instanceof AugmentState state) {
            float baseR = reroll ? 0.78F : 1.0F;
            float baseG = reroll ? 0.42F : 0.84F;
            float baseB = reroll ? 1.0F : 0.24F;

            // Main resonance ring + orbiting directional arcs distinguishing Upgrade (clockwise gold) vs Reroll (CCW violet)
            StationScene.drawWorkRing(pose, lines, kind, facing, 2048, 2048, 1150.0,
                    baseR * 0.78F, baseG * 0.78F, baseB * 0.78F, 0.72F);
            double arcPhase = continuousTicks * 0.07 * spinDir;
            for (int k = 0; k < (reroll ? 6 : 3); k++) {
                double a0 = arcPhase + k * (Math.PI * 2.0 / (reroll ? 6 : 3));
                StationScene.drawWorkArc(pose, lines, kind, facing, 2048, 2048, 1280.0,
                        a0, a0 + (reroll ? .32 : .92) * spinDir, 0.22, baseR, baseG, baseB, 0.90F);
            }

            for (AugmentState.Node n : state.nodes()) {
                boolean active = n.index() == state.activeNode();
                float r = n.bound() ? 0.35F : (n.attuned() ? baseR : (active ? 1.0F : 0.52F));
                float g = n.bound() ? 1.0F : (n.attuned() ? baseG : (active ? 0.94F : 0.50F));
                float b = n.bound() ? 0.62F : (n.attuned() ? baseB : (active ? 0.40F : 0.60F));
                StationScene.drawWorkPoint(pose, lines, kind, facing, n.point().x(), n.point().y(),
                        active ? 1.05 : 0.60, r, g, b, active ? 1.0F : 0.52F);

                if (active && state.stage() == WorkStage.ATTUNE) {
                    // Fixed emerald target ring at 0.88 charge + expanding charge ring!
                    StationScene.drawWorkRing(pose, lines, kind, facing, n.point().x(), n.point().y(),
                            175.0 * 0.88, 0.32F, 1.0F, 0.55F, 0.88F);
                    double rad = 175.0 * Math.max(0.15, Math.min(1.15, n.charge()));
                    boolean inBracket = n.charge() >= 0.75 && n.charge() <= 1.00;
                    StationScene.drawWorkRing(pose, lines, kind, facing, n.point().x(), n.point().y(), rad,
                            inBracket ? 0.32F : 1.0F, inBracket ? 1.0F : 0.80F, inBracket ? 0.54F : 0.24F, 1.0F);
                } else if (active && state.stage() == WorkStage.BIND_RUNE) {
                    // Crisp closing beat halo locking into fixed target ring!
                    StationScene.drawWorkRing(pose, lines, kind, facing, n.point().x(), n.point().y(),
                            110.0, baseR, baseG, baseB, 0.90F);
                    int distSteps = Math.abs(state.elapsedSteps() - state.nextBeatStep());
                    boolean onBeat = distSteps <= state.beatWindowSteps();
                    double pulse = 110.0 + 210.0 * Math.min(1.0, distSteps / 40.0);
                    StationScene.drawWorkRing(pose, lines, kind, facing, n.point().x(), n.point().y(), pulse,
                            onBeat ? 0.30F : baseR, onBeat ? 1.0F : baseG, onBeat ? 0.58F : baseB, onBeat ? 1.0F : 0.85F);
                }
            }
        }
    }

    private static void drawStarCube(VertexConsumer lines, Matrix4f mat, byte facing, double yUnits, double spin, boolean reroll) {
        Vec3 center = StationLayout.localToWorld(BlockPos.ZERO, facing, 8.0, yUnits, 8.0);
        double r = 0.14;
        double c = Math.cos(spin) * r;
        double s = Math.sin(spin) * r;
        float rTop = reroll ? 0.82F : 1.0F, gTop = reroll ? 0.45F : 0.86F, bTop = reroll ? 1.0F : 0.30F;
        float rBot = reroll ? 0.58F : 0.96F, gBot = reroll ? 0.25F : 0.62F, bBot = reroll ? 0.95F : 0.18F;
        double[][] v = {
                {center.x + c, center.y + r * 0.65, center.z + s},
                {center.x - s, center.y + r * 0.65, center.z + c},
                {center.x - c, center.y + r * 0.65, center.z - s},
                {center.x + s, center.y + r * 0.65, center.z - c},
                {center.x + c, center.y - r * 0.65, center.z + s},
                {center.x - s, center.y - r * 0.65, center.z + c},
                {center.x - c, center.y - r * 0.65, center.z - s},
                {center.x + s, center.y - r * 0.65, center.z - c}
        };
        for (int i = 0; i < 4; i++) {
            int n = (i + 1) % 4;
            StationScene.line(lines, mat, v[i][0], v[i][1], v[i][2], v[n][0], v[n][1], v[n][2], rTop, gTop, bTop, 0.95F);
            StationScene.line(lines, mat, v[i + 4][0], v[i + 4][1], v[i + 4][2], v[n + 4][0], v[n + 4][1], v[n + 4][2], rBot, gBot, bBot, 0.95F);
            StationScene.line(lines, mat, v[i][0], v[i][1], v[i][2], v[i + 4][0], v[i + 4][1], v[i + 4][2], rTop, gTop, bTop, 0.88F);
            // Cross-braces forming inner star octahedron
            StationScene.line(lines, mat, v[i][0], v[i][1], v[i][2], v[n + 4][0], v[n + 4][1], v[n + 4][2], 1.0F, 0.96F, 0.72F, 0.65F);
        }
    }

    private AugmentScene() {}
}
