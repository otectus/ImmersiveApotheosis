package com.otectus.immersiveapotheosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registers and renders the 11 baked hands-on station tool models, transparent etched surface inlays,
 * diegetic {@code marks.png} icons, and beveled front return handle (§6.2).
 */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class StationArt {
    public static final ResourceLocation SHEET_INLAY = ImmersiveApotheosis.id("textures/station/inlay.png");
    public static final ResourceLocation SHEET_MARKS = ImmersiveApotheosis.id("textures/station/marks.png");
    public static final ResourceLocation SHEET_FEEDBACK = ImmersiveApotheosis.id("textures/station/feedback.png");
    public static final ResourceLocation SHEET_TOOLS = ImmersiveApotheosis.id("textures/station/tools.png");
    public static final ResourceLocation SHEET_HINTS = ImmersiveApotheosis.id("textures/gui/station_hints.png");

    // Cell indices inside textures/station/marks.png (4x4 grid of 32x32 cells)
    public static final int MARK_ROMAN_I = 0;
    public static final int MARK_ROMAN_II = 1;
    public static final int MARK_ROMAN_III = 2;
    public static final int MARK_AFFIX = 3;
    public static final int MARK_UPGRADE = 4;
    public static final int MARK_REROLL = 5;
    public static final int MARK_PREV = 6;
    public static final int MARK_NEXT = 7;
    public static final int MARK_SEAL = 8;
    public static final int MARK_SOCKET = 9;
    public static final int MARK_CANCEL = 10;
    public static final int MARK_UNNAME = 11;
    public static final int MARK_RETURN = 12;
    public static final int MARK_CHECK = 13;
    public static final int MARK_LOCK = 14;
    public static final int MARK_OVERFLOW = 15;

    public static final long HAMMER_DOWNSWING_MS = 85L;
    public static final long HAMMER_IMPACT_HOLD_MS = 140L;
    public static final long HAMMER_SLAM_MS = 260L;

    /** Computed hammer height and swing angle for windup, downward slam, impact dwell, and rebound. */
    public record HammerPose(double lift, float angleDeg, boolean slamming, boolean impactLocked) {}

    /** Live physical motion snapshot driving realistic tool animations without 5 Hz view-sequence stutter. */
    public record ToolAnimContext(
            float continuousTicks,
            float charge,
            float strikeCharge,
            float heat,
            float bend,
            long msSinceStrike,
            long msSinceBeat
    ) {
        public ToolAnimContext(float continuousTicks, float charge, float heat, float bend,
                               long msSinceStrike, long msSinceBeat) {
            this(continuousTicks, charge, 0.75F, heat, bend, msSinceStrike, msSinceBeat);
        }

        public static ToolAnimContext idle(float ticks) {
            return new ToolAnimContext(ticks, 0F, 0F, 0F, 0F, 9999L, 9999L);
        }
    }

    /**
     * Pure deterministic hammer motion curve:
     * windup raises & cocks back ({@code 90 - 42 * charge}); on release, accelerates downward ({@code u^3})
     * to flush impact ({@code lift = 0.22, angle = 97°}), holds firmly on the stud, then rebounds to hover.
     */
    public static HammerPose hammerPose(boolean pressed, float charge, float strikeCharge,
                                        long msSinceStrike, boolean reducedMotion) {
        boolean activeSlam = msSinceStrike >= 0L && msSinceStrike < HAMMER_SLAM_MS
                && !(pressed && charge > 0.04F && msSinceStrike >= HAMMER_IMPACT_HOLD_MS);
        if (reducedMotion) {
            return new HammerPose(activeSlam ? 0.26 : 0.65, 90.0F, activeSlam,
                    activeSlam && msSinceStrike <= HAMMER_IMPACT_HOLD_MS);
        }
        if (activeSlam) {
            float c = Mth.clamp(strikeCharge, 0.35F, 1.0F);
            double startLift = 0.85 + 2.4 * c;
            float startAngle = 90.0F - 42.0F * c;
            double impactLift = 0.22;
            float impactAngle = 97.0F;
            if (msSinceStrike <= HAMMER_DOWNSWING_MS) {
                float u = msSinceStrike / (float) HAMMER_DOWNSWING_MS;
                float easeIn = u * u * u;
                return new HammerPose(
                        startLift + (impactLift - startLift) * easeIn,
                        startAngle + (impactAngle - startAngle) * easeIn,
                        true, true);
            }
            if (msSinceStrike <= HAMMER_IMPACT_HOLD_MS) {
                float u = (msSinceStrike - HAMMER_DOWNSWING_MS) / (float) (HAMMER_IMPACT_HOLD_MS - HAMMER_DOWNSWING_MS);
                return new HammerPose(impactLift + 0.06 * u, impactAngle - 4.0F * u, true, true);
            }
            float u = (msSinceStrike - HAMMER_IMPACT_HOLD_MS) / (float) (HAMMER_SLAM_MS - HAMMER_IMPACT_HOLD_MS);
            float easeOut = 1.0F - (1.0F - u) * (1.0F - u);
            return new HammerPose(
                    (impactLift + 0.06) + (0.85 - (impactLift + 0.06)) * easeOut,
                    93.0F + (90.0F - 93.0F) * easeOut,
                    true, false);
        }
        if (pressed) {
            float c = Mth.clamp(charge, 0.0F, 1.0F);
            return new HammerPose(0.85 + 2.4 * c, 90.0F - 42.0F * c, false, false);
        }
        return new HammerPose(0.85, 90.0F, false, false);
    }

    public enum Tool {
        BELLOWS("bellows"),
        HAMMER("hammer"),
        CUTTER("cutter"),
        TONGS("tongs"),
        WHEEL("wheel"),
        POLISHER("polisher"),
        STYLUS("stylus"),
        PRESS("press"),
        DIE("die"),
        PULLER("puller"),
        STAMP("stamp");

        public final String id;
        public final ResourceLocation modelId;
        public final ModelResourceLocation standaloneModel;

        Tool(String id) {
            this.id = id;
            this.modelId = ImmersiveApotheosis.id("station/" + id);
            this.standaloneModel = ModelResourceLocation.standalone(this.modelId);
        }
    }

    private static final Set<ResourceLocation> LOGGED_MISSING = ConcurrentHashMap.newKeySet();
    private static final Map<StationKind, Integer> INLAY_CELL = new EnumMap<>(StationKind.class);

    static {
        INLAY_CELL.put(StationKind.SIMPLE_REFORGING, 0);
        INLAY_CELL.put(StationKind.REFORGING, 1);
        INLAY_CELL.put(StationKind.SALVAGING, 2);
        INLAY_CELL.put(StationKind.GEM_CUTTING, 3);
        INLAY_CELL.put(StationKind.AUGMENTING, 4);
        INLAY_CELL.put(StationKind.SOCKETING, 5);
    }

    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        for (Tool tool : Tool.values()) {
            event.register(tool.standaloneModel);
        }
    }

    @SubscribeEvent
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Map.Entry<ModelResourceLocation, BakedModel> entry : models.entrySet()) {
            ModelResourceLocation key = entry.getKey();
            if ("apotheosis".equals(key.id().getNamespace())
                    && "gem_cutting_table".equals(key.id().getPath())
                    && !ModelResourceLocation.INVENTORY_VARIANT.equals(key.getVariant())) {
                BakedModel original = entry.getValue();
                if (original != null && !(original instanceof CleanGemCuttingModel)) {
                    entry.setValue(new CleanGemCuttingModel(original));
                }
            }
        }
    }

    @SubscribeEvent
    public static void onBakingCompleted(ModelEvent.BakingCompleted event) {
        LOGGED_MISSING.clear();
    }

    /** True iff any vertex of a baked block quad protrudes above the flat {@code y = 16} tabletop plane. */
    public static boolean protrudesAboveTabletop(@Nullable int[] vertices) {
        if (vertices == null || vertices.length < 12) return false;
        int stride = vertices.length / 4;
        if (stride < 3) return false;
        for (int i = 0; i < 4; i++) {
            if (Float.intBitsToFloat(vertices[i * stride + 1]) > 1.0005F) return true;
        }
        return false;
    }

    /**
     * Strips static decorative 3D surface clutter above {@code y = 16} on placed {@code apotheosis:gem_cutting_table}
     * blocks while hands-on Gem Cutting is active, preserving the legs, slate slab, drawer pull, and resource-pack textures.
     */
    private static final class CleanGemCuttingModel extends BakedModelWrapper<BakedModel> {
        private record CacheKey(@Nullable Direction side, @Nullable RenderType renderType) {}
        private final Map<CacheKey, List<BakedQuad>> filteredCache = new ConcurrentHashMap<>();

        CleanGemCuttingModel(BakedModel original) {
            super(original);
        }

        private static List<BakedQuad> filter(List<BakedQuad> raw) {
            if (raw.isEmpty()) return raw;
            List<BakedQuad> kept = null;
            for (int i = 0; i < raw.size(); i++) {
                BakedQuad q = raw.get(i);
                if (protrudesAboveTabletop(q.getVertices())) {
                    if (kept == null) {
                        kept = new ArrayList<>(raw.size());
                        for (int j = 0; j < i; j++) kept.add(raw.get(j));
                    }
                } else if (kept != null) {
                    kept.add(q);
                }
            }
            return kept != null ? List.copyOf(kept) : raw;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            if (state == null || !StationCache.rules().isStationActive(StationKind.GEM_CUTTING)) {
                return super.getQuads(state, side, rand);
            }
            return filteredCache.computeIfAbsent(new CacheKey(side, null),
                    k -> filter(super.getQuads(state, side, rand)));
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                        ModelData extraData, @Nullable RenderType renderType) {
            if (state == null || !StationCache.rules().isStationActive(StationKind.GEM_CUTTING)) {
                return super.getQuads(state, side, rand, extraData, renderType);
            }
            return filteredCache.computeIfAbsent(new CacheKey(side, renderType),
                    k -> filter(super.getQuads(state, side, rand, extraData, renderType)));
        }
    }

    /** Backwards-compatible overload when stage is unavailable (observer fallback). */
    public static Tool toolFor(StationKind kind, StationRecord.Op op, int pressedMask) {
        return toolFor(kind, op, null, pressedMask);
    }

    /** Stage-driven contextual tool selector so tools never morph erratically on button lift and TONGS renders properly. */
    public static Tool toolFor(StationKind kind, StationRecord.Op op, @Nullable WorkStage stage, int pressedMask) {
        boolean secondary = (pressedMask & 2) != 0;
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> {
                if (stage == WorkStage.HEAT_BINDINGS) yield Tool.BELLOWS;
                if (stage == WorkStage.TRACE_SEAL) yield Tool.STYLUS;
                yield secondary ? Tool.BELLOWS : Tool.HAMMER;
            }
            case SALVAGING -> stage == WorkStage.EXTRACT_COMPONENTS ? Tool.TONGS : Tool.CUTTER;
            case GEM_CUTTING -> {
                if (stage == WorkStage.ALIGN_FACETS) yield Tool.TONGS;
                if (stage == WorkStage.POLISH_FACETS) yield Tool.POLISHER;
                if (stage == WorkStage.GRIND_FACETS) yield Tool.WHEEL;
                yield secondary ? Tool.POLISHER : Tool.WHEEL;
            }
            case AUGMENTING -> Tool.STYLUS;
            case SOCKETING -> switch (op) {
                case ADD -> Tool.DIE;
                case WITHDRAW -> Tool.PULLER;
                case UNNAME -> Tool.STAMP;
                default -> Tool.PRESS;
            };
        };
    }

    /**
     * Renders the baked 3D tool model using opaque {@link RenderType#cutout()}, proper centered pivot math,
     * and continuous live simulation motion.
     */
    public static void renderTool(Tool tool, StationKind kind, byte facing, int workX, int workY,
                                  boolean pressed, ToolAnimContext anim, PoseStack pose,
                                  MultiBufferSource buffers, int packedLight) {
        Minecraft mc = Minecraft.getInstance();
        ModelManager mm = mc.getModelManager();
        BakedModel model = mm.getModel(tool.standaloneModel);
        boolean missing = model == null || model == mm.getMissingModel();

        Vec3 loc = StationLayout.workToLocal(kind, workX, workY);
        double lift = pressed ? 0.34 : 0.62;
        if (tool == Tool.PULLER) {
            lift = 0.42 + (pressed ? 0.30 * Mth.clamp(anim.bend(), 0F, 1F) : 0.20);
        } else if (tool == Tool.DIE || tool == Tool.PRESS || tool == Tool.STAMP) {
            lift = pressed ? Math.max(0.20, 0.48 - 0.24 * Mth.clamp(anim.bend(), 0F, 1F)) : 0.68;
        } else if (tool == Tool.WHEEL) {
            lift = pressed ? 0.32 : 0.52;
        } else if (tool == Tool.BELLOWS) {
            lift = pressed ? 0.45 : 0.62;
        } else if (tool == Tool.TONGS && pressed) {
            lift = 0.56;
        }
        boolean still = com.otectus.immersiveapotheosis.config.ClientConfig.get(
                com.otectus.immersiveapotheosis.config.ClientConfig.REDUCED_MOTION);
        HammerPose hammerPose = tool == Tool.HAMMER
                ? hammerPose(pressed, anim.charge(), anim.strikeCharge(), anim.msSinceStrike(), still)
                : null;
        if (hammerPose != null) lift = hammerPose.lift();
        Vec3 worldOff = StationLayout.localToWorld(BlockPos.ZERO, facing, loc.x, kind.inlayHeight + lift, loc.z);

        if (missing) {
            if (LOGGED_MISSING.add(tool.modelId)) {
                ImmersiveApotheosis.LOGGER.warn("Missing baked station tool model {}; using wireframe fallback", tool.modelId);
            }
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            Matrix4f mat = pose.last().pose();
            double s = 0.05;
            StationScene.line(lines, mat, worldOff.x - s, worldOff.y, worldOff.z, worldOff.x + s, worldOff.y, worldOff.z, 1F, 0.9F, 0.3F, 1F);
            StationScene.line(lines, mat, worldOff.x, worldOff.y, worldOff.z - s, worldOff.x, worldOff.y, worldOff.z + s, 1F, 0.9F, 0.3F, 1F);
            return;
        }

        float t = still ? 0 : anim.continuousTicks();
        pose.pushPose();
        try {
            pose.translate(worldOff.x, worldOff.y, worldOff.z);
            pose.mulPose(Axis.YP.rotationDegrees(-StationScene.facingDegrees(facing)));
            float scale = tool == Tool.HAMMER ? .31f : .27f;
            pose.scale(scale, scale, scale);

            // Tool-specific physically grounded pivot transforms (all tips rest near model-space (0.5, 0.0, 0.5)).
            switch (tool) {
                case BELLOWS -> {
                    pose.mulPose(Axis.YP.rotationDegrees(126));
                    pose.mulPose(Axis.XP.rotationDegrees(-25));
                    pose.scale(1, pressed ? (float)(1-.22*Math.pow(Math.sin(t*.45),2)) : 1, 1);
                    pose.translate(-.5,-4.4/16,-.8/16);
                }
                case HAMMER -> {
                    // Rotate about the striking face at x=3.2 so the face drives squarely onto the hot stud.
                    pose.mulPose(Axis.YP.rotationDegrees(33));
                    float angle = hammerPose != null ? hammerPose.angleDeg() : 90.0F;
                    pose.mulPose(Axis.ZP.rotationDegrees(angle));
                    pose.translate(-3.2 / 16, -12.6 / 16, -.5);
                }
                case CUTTER -> {
                    float saw = pressed ? Mth.sin(t * 1.35F) * 6.5F : 0.0F;
                    pose.mulPose(Axis.XP.rotationDegrees(-24.0F + saw));
                    pose.translate(-0.5, 0.0, -0.5);
                }
                case TONGS -> {
                    float tilt = pressed ? -14.0F : -22.0F;
                    pose.mulPose(Axis.XP.rotationDegrees(tilt));
                    pose.translate(-0.5, 0.0, -0.5);
                }
                case WHEEL -> {
                    // Spin cleanly around the wheel's true central axle (0.5, 0.5, 0.5)!
                    float spin = pressed ? (t * 34.0F) % 360.0F : (t * 6.0F) % 360.0F;
                    pose.translate(0.0, 0.28, 0.0);
                    pose.mulPose(Axis.ZP.rotationDegrees(spin));
                    pose.translate(-0.5, -0.5, -0.5);
                }
                case POLISHER -> {
                    float spin = pressed ? (t * 44.0F) % 360.0F : (t * 5.0F) % 360.0F;
                    if (pressed) {
                        pose.translate(Mth.cos(t * 0.6F) * 0.06, 0.0, Mth.sin(t * 0.6F) * 0.06);
                    }
                    pose.mulPose(Axis.YP.rotationDegrees(spin));
                    pose.translate(-0.5, 0.0, -0.5);
                }
                case STYLUS -> {
                    float dip = !still && anim.msSinceBeat() < 150L ? -0.16F * (1.0F - anim.msSinceBeat() / 150.0F) : 0.0F;
                    pose.translate(0.0, dip, 0.0);
                    pose.mulPose(Axis.XP.rotationDegrees(-18.0F));
                    pose.mulPose(Axis.ZP.rotationDegrees(10.0F));
                    pose.translate(-0.5, 0.0, -0.5);
                }
                case PRESS, DIE, PULLER, STAMP -> {
                    pose.mulPose(Axis.ZP.rotationDegrees(-13));
                    pose.translate(-0.5, 0.0, -0.5);
                }
            }

            // Solid cutout rendering (zero translucent depth-sort bugs!) + emissive crystal boost for Stylus.
            RenderType rt = RenderType.cutout();
            int toolLight = (tool == Tool.STYLUS || (tool == Tool.WHEEL && anim.heat() > 0.76F))
                    ? LightTexture.FULL_BRIGHT : packedLight;
            mc.getBlockRenderer().getModelRenderer().renderModel(
                    pose.last(), buffers.getBuffer(rt), null, model,
                    1.0F, 1.0F, 1.0F, toolLight, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, rt);
        } finally {
            pose.popPose();
        }
    }

    /**
     * Renders the transparent etched surface inlay quad from {@link #SHEET_INLAY} spanning {@code u,v = 0.5..15.5},
     * aligned pixel-for-pixel with {@link StationLayout} zones.
     */
    public static void renderInlayQuad(StationKind kind, byte facing, boolean workingGroove, float alpha,
                                       boolean emissive, PoseStack pose, MultiBufferSource buffers, int packedLight) {
        int baseCell = INLAY_CELL.getOrDefault(kind, 0);
        int cell = workingGroove ? baseCell + 6 : baseCell;
        int col = cell % 4;
        int row = cell / 4;
        float u0 = (col * 32.0F + 1.0F) / 128.0F;
        float v0 = (row * 32.0F + 1.0F) / 128.0F;
        float u1 = ((col + 1) * 32.0F - 1.0F) / 128.0F;
        float v1 = ((row + 1) * 32.0F - 1.0F) / 128.0F;

        double y = kind.inlayHeight;
        Vec3 p0 = StationLayout.localToWorld(BlockPos.ZERO, facing, 0.5, y, 0.5);
        Vec3 p1 = StationLayout.localToWorld(BlockPos.ZERO, facing, 15.5, y, 0.5);
        Vec3 p2 = StationLayout.localToWorld(BlockPos.ZERO, facing, 15.5, y, 15.5);
        Vec3 p3 = StationLayout.localToWorld(BlockPos.ZERO, facing, 0.5, y, 15.5);

        int light = emissive ? LightTexture.FULL_BRIGHT : packedLight;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(SHEET_INLAY));
        PoseStack.Pose last = pose.last();
        Matrix4f mat = last.pose();

        vc.addVertex(mat, (float) p0.x, (float) p0.y, (float) p0.z).setColor(1F, 1F, 1F, alpha).setUv(u0, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p3.x, (float) p3.y, (float) p3.z).setColor(1F, 1F, 1F, alpha).setUv(u0, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p2.x, (float) p2.y, (float) p2.z).setColor(1F, 1F, 1F, alpha).setUv(u1, v1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).setColor(1F, 1F, 1F, alpha).setUv(u1, v0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
    }

    /** Renders a diegetic glyph from {@link #SHEET_MARKS} (4x4 32x32 sheet) flat onto a tabletop mark. */
    public static void renderMarkQuad(int cellIndex, byte facing, double u0, double u1, double v0, double v1,
                                      double y, float r, float g, float b, float alpha, boolean emissive,
                                      PoseStack pose, MultiBufferSource buffers, int packedLight) {
        int col = cellIndex & 3;
        int row = (cellIndex >> 2) & 3;
        float tu0 = (col * 32.0F + 1.0F) / 128.0F;
        float tv0 = (row * 32.0F + 1.0F) / 128.0F;
        float tu1 = ((col + 1) * 32.0F - 1.0F) / 128.0F;
        float tv1 = ((row + 1) * 32.0F - 1.0F) / 128.0F;

        Vec3 p0 = StationLayout.localToWorld(BlockPos.ZERO, facing, u0, y, v0);
        Vec3 p1 = StationLayout.localToWorld(BlockPos.ZERO, facing, u1, y, v0);
        Vec3 p2 = StationLayout.localToWorld(BlockPos.ZERO, facing, u1, y, v1);
        Vec3 p3 = StationLayout.localToWorld(BlockPos.ZERO, facing, u0, y, v1);

        int light = emissive ? LightTexture.FULL_BRIGHT : packedLight;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(SHEET_MARKS));
        PoseStack.Pose last = pose.last();
        Matrix4f mat = last.pose();

        vc.addVertex(mat, (float) p0.x, (float) p0.y, (float) p0.z).setColor(r, g, b, alpha).setUv(tu0, tv0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p3.x, (float) p3.y, (float) p3.z).setColor(r, g, b, alpha).setUv(tu0, tv1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p2.x, (float) p2.y, (float) p2.z).setColor(r, g, b, alpha).setUv(tu1, tv1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
        vc.addVertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).setColor(r, g, b, alpha).setUv(tu1, tv0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 1F, 0F);
    }

    /** Renders the beveled vertical front Return Rim badge with the {@code ↩} glyph on the operator-facing side. */
    public static void renderFrontRimBadge(byte facing, double surfaceH, boolean aimed,
                                           PoseStack pose, MultiBufferSource buffers, int packedLight) {
        double y0 = surfaceH - 2.6;
        double y1 = surfaceH - 0.3;
        double u0 = 6.6;
        double u1 = 9.4;
        double v = 16.05;

        int col = MARK_RETURN & 3;
        int row = (MARK_RETURN >> 2) & 3;
        float tu0 = (col * 32.0F + 1.0F) / 128.0F;
        float tv0 = (row * 32.0F + 1.0F) / 128.0F;
        float tu1 = ((col + 1) * 32.0F - 1.0F) / 128.0F;
        float tv1 = ((row + 1) * 32.0F - 1.0F) / 128.0F;

        Vec3 pTopL = StationLayout.localToWorld(BlockPos.ZERO, facing, u0, y1, v);
        Vec3 pTopR = StationLayout.localToWorld(BlockPos.ZERO, facing, u1, y1, v);
        Vec3 pBotR = StationLayout.localToWorld(BlockPos.ZERO, facing, u1, y0, v);
        Vec3 pBotL = StationLayout.localToWorld(BlockPos.ZERO, facing, u0, y0, v);

        float r = aimed ? 1.0F : 0.88F;
        float g = aimed ? 0.82F : 0.64F;
        float b = aimed ? 0.42F : 0.36F;
        float a = aimed ? 1.0F : 0.72F;
        int light = aimed ? LightTexture.FULL_BRIGHT : packedLight;

        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(SHEET_MARKS));
        PoseStack.Pose last = pose.last();
        Matrix4f mat = last.pose();

        vc.addVertex(mat, (float) pTopL.x, (float) pTopL.y, (float) pTopL.z).setColor(r, g, b, a).setUv(tu0, tv0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 0F, 1F);
        vc.addVertex(mat, (float) pBotL.x, (float) pBotL.y, (float) pBotL.z).setColor(r, g, b, a).setUv(tu0, tv1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 0F, 1F);
        vc.addVertex(mat, (float) pBotR.x, (float) pBotR.y, (float) pBotR.z).setColor(r, g, b, a).setUv(tu1, tv1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 0F, 1F);
        vc.addVertex(mat, (float) pTopR.x, (float) pTopR.y, (float) pTopR.z).setColor(r, g, b, a).setUv(tu1, tv0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, 0F, 0F, 1F);
    }

    private StationArt() {}
}
