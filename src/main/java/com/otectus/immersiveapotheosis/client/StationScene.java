package com.otectus.immersiveapotheosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.minigame.AugmentState;
import com.otectus.immersiveapotheosis.minigame.CuttingState;
import com.otectus.immersiveapotheosis.minigame.ReforgeState;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
import com.otectus.immersiveapotheosis.minigame.SocketState;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.minigame.WorkState;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.network.StationWire;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationZone;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared diegetic 3D in-world station scene renderer (§2.4 & §6.2).
 * Renders transparent etched inlays, {@code marks.png} glyphs, physically layered consumables,
 * fanned salvage batches, live-animated workpieces, selective emissives, and continuous 3D tools.
 */
public final class StationScene {
    public static final double PUBLIC_RENDER_RANGE_SQ = 24.0 * 24.0;
    public static final double FINE_DETAIL_RANGE_SQ = 6.0 * 6.0;

    @FunctionalInterface
    public interface FamilyWorkRenderer {
        void renderWork(StationKind kind, BlockPos pos, byte facing, StationViewS2C view,
                        @Nullable StationClient.ActiveWork localWork, PoseStack pose,
                        MultiBufferSource buffers, int packedLight, float partialTick);
    }

    private static final Map<StationKind, FamilyWorkRenderer> FAMILY_RENDERERS = new EnumMap<>(StationKind.class);

    private static final class ObserverHammerState {
        int lastStage = -1;
        int lastPressed;
        int lastX = 2048;
        int lastY = 2048;
        long lastStrikeMs;
        int strikeX = 2048;
        int strikeY = 2048;
    }

    private static final Map<StationCache.Key, ObserverHammerState> OBSERVER_HAMMERS = new ConcurrentHashMap<>();

    public static void clearObserverState() {
        OBSERVER_HAMMERS.clear();
    }

    /**
     * Outer corner rest positions (u, v, scale) for secondary consumables during WORKING so they never
     * intrude on the active circular work ring, anchors, rune nodes, or facet gauges.
     */
    @Nullable
    public static double[] workingConsumableSlot(StationKind kind, StationRecord.Role role) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> switch (role) {
                case MATERIAL -> new double[]{2.0, 2.0, 0.21};
                case REBIRTH -> new double[]{14.0, 2.0, 0.21};
                default -> null;
            };
            case GEM_CUTTING -> switch (role) {
                case TWIN -> new double[]{14.0, 2.0, 0.21};
                case DUST -> new double[]{2.0, 14.0, 0.21};
                case MATERIAL -> new double[]{14.0, 14.0, 0.21};
                default -> null;
            };
            case AUGMENTING -> role == StationRecord.Role.ENHANCEMENT ? new double[]{2.0, 2.0, 0.21} : null;
            default -> null;
        };
    }

    public static void registerFamilyRenderer(StationKind kind, FamilyWorkRenderer renderer) {
        FAMILY_RENDERERS.put(kind, renderer);
    }

    public static void renderHost(Level level, BlockPos pos, StationKind kind, byte facing,
                                  @Nullable StationViewS2C view, @Nullable OwnerViewS2C ownerView,
                                  @Nullable StationRay.PickResult aimedZone,
                                  PoseStack pose, MultiBufferSource buffers, int packedLight, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        double distSq = mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (distSq > PUBLIC_RENDER_RANGE_SQ) return;

        StationRecord.Phase phase = view != null ? view.phase() : StationRecord.Phase.EMPTY;
        int page = ownerView != null ? ownerView.page() : 0;
        int totalEntries = ownerView != null ? ownerView.totalEntries() : 0;
        List<StationZone> zones = StationLayout.zones(kind, phase, page, totalEntries);
        List<StationZone> stagedZones = (phase == StationRecord.Phase.WORKING || phase == StationRecord.Phase.OUTPUT)
                ? StationLayout.zones(kind, StationRecord.Phase.STAGED, page, totalEntries)
                : zones;

        boolean highContrast = ClientConfig.get(ClientConfig.HIGH_CONTRAST);
        boolean colorIndep = ClientConfig.get(ClientConfig.COLOR_INDEPENDENT);
        boolean reducedMotion = ClientConfig.get(ClientConfig.REDUCED_MOTION);
        float continuousTicks = (level.getGameTime() % 24000L) + partialTick;
        double dY = kind.inlayHeight;

        StationClient.ActiveWork localWork = StationClient.activeWork();
        StationClient.ActiveWork ownerWork = (localWork != null && localWork.start.header().host().pos().equals(pos))
                ? localWork : null;

        pose.pushPose();
        try {
            // 0. Transparent etched inlay quad: hide on EMPTY tables unless player holds an item so native art stays pristine!
            boolean holdingItem = !mc.player.getMainHandItem().isEmpty();
            var receiver = aimedZone != null && holdingItem && phase != StationRecord.Phase.WORKING
                    ? StationHints.receiver(kind,mc.player.getMainHandItem(),view) : null;
            if (distSq <= FINE_DETAIL_RANGE_SQ && (phase != StationRecord.Phase.EMPTY || (aimedZone != null && holdingItem))) {
                boolean working = phase == StationRecord.Phase.WORKING;
                boolean emissiveInlay = working || phase == StationRecord.Phase.READY || phase == StationRecord.Phase.ARMING;
                StationArt.renderInlayQuad(kind, facing, working,
                        phase == StationRecord.Phase.EMPTY ? 0.55F : 0.92F, emissiveInlay, pose, buffers, packedLight);
            }

            // 1. Render zone outlines + diegetic marks.png icons in separate non-interleaved render passes
            //    (MultiBufferSource.BufferSource reuses its shared BufferBuilder when switching RenderTypes!).
            if (distSq <= FINE_DETAIL_RANGE_SQ || phase != StationRecord.Phase.EMPTY) {
                float[] rarityRgb = resolveStagedRarityColor(view, ownerView);

                // Pass 1A: All RenderType.lines() zone outlines in one batch.
                VertexConsumer lines = buffers.getBuffer(RenderType.lines());
                for (StationZone z : zones) {
                    boolean isAimed = aimedZone != null && aimedZone.zone().role() == z.role()
                            && aimedZone.zone().index() == z.index();
                    boolean isSelected = isZoneSelected(z, ownerView);
                    boolean isHighlighted = z.role()==receiver || ownerView != null && ownerView.markRole() == z.role().wireId()
                            && ownerView.markIndex() == z.index();
                    boolean hasItem = hasItemInRole(view, z.role(), z.index());
                    if (phase == StationRecord.Phase.EMPTY && !isHighlighted && !(isAimed && StationHud.hasNotice(pos))) continue;
                    if (kind == StationKind.GEM_CUTTING && z.role() == StationRecord.Role.WHEEL && phase != StationRecord.Phase.WORKING) {
                        drawLocalRing(pose, lines, facing, z.centerU(), z.centerV(), dY + 0.03, 1.85,
                                0.92F, 0.78F, 0.42F, 0.38F);
                        continue;
                    }

                    if (z.verticalFrontRim()) {
                        if (isAimed || isHighlighted) {
                            drawZoneOutline(pose, lines, facing, z, dY, 1.0F, 0.80F, 0.38F, 0.95F, false);
                        }
                        continue;
                    }
                    boolean emphasize = isAimed || isSelected || isHighlighted;
                    float alpha = emphasize ? 0.95F : (hasItem ? 0.40F : 0.22F);
                    float[] rgb = isAimed && StationHud.hasNotice(pos) ? new float[]{1f,.36f,.19f}
                            : colorForZone(kind, z, phase, emphasize, highContrast, rarityRgb);
                    if (isSelected || isHighlighted)
                        drawZoneOutline(pose, lines, facing, z, dY+.21, 1f,.91f,.58f,1f,true);
                    drawZoneOutline(pose, lines, facing, z, dY, rgb[0], rgb[1], rgb[2], alpha, colorIndep && emphasize);
                }

                // Pass 1B: All SHEET_MARKS diegetic glyphs & front return rim badge in one textured batch.
                for (StationZone z : zones) {
                    boolean isAimed = aimedZone != null && aimedZone.zone().role() == z.role()
                            && aimedZone.zone().index() == z.index();
                    boolean isSelected = isZoneSelected(z, ownerView);
                    boolean isHighlighted = z.role()==receiver || ownerView != null && ownerView.markRole() == z.role().wireId()
                            && ownerView.markIndex() == z.index();
                    if (phase == StationRecord.Phase.EMPTY && !isHighlighted && !(isAimed && StationHud.hasNotice(pos))) continue;

                    if (z.verticalFrontRim()) {
                        StationArt.renderFrontRimBadge(facing, kind.surfaceHeight, isAimed || isHighlighted, pose, buffers, packedLight);
                        continue;
                    }
                    boolean emphasize = isAimed || isSelected || isHighlighted;
                    renderMarkGlyphForZone(kind, facing, z, phase, ownerView, emphasize, isSelected,
                            rarityRgb, continuousTicks, reducedMotion, pose, buffers, packedLight);
                }
            }

            // 2. Render staged / working / output items cleanly with physical stack layering & zero center-clipping!
            if (view != null && !view.views().isEmpty()) {
                ItemRenderer itemRenderer = mc.getItemRenderer();
                boolean working = phase == StationRecord.Phase.WORKING;
                int batchCount = 0;
                for (StationWire.VisibleRole vr : view.views()) {
                    if (vr.role() == StationRecord.Role.BATCH) batchCount++;
                }
                int selectedBatchSlot = batchCount > 0 ? Math.floorMod(page, batchCount) : 0;

                for (StationWire.VisibleRole vr : view.views()) {
                    ItemStack cosmetic = StationCache.buildCosmeticStack(vr);
                    if (cosmetic.isEmpty()) continue;

                    // Live 3D gem / sigil animation during Socketing WORKING (physically follows gemCenter & gemRotation!).
                    if (working && kind == StationKind.SOCKETING && vr.role() == StationRecord.Role.ADDITION
                            && ownerWork != null && ownerWork.sim.legacyState() instanceof SocketState ss) {
                        Vec3 gLoc = StationLayout.workToLocal(kind, ss.gemCenter().x(), ss.gemCenter().y());
                        double liftY = dY + 0.42;
                        if (ss.withdraw() && ss.stage() == WorkStage.BEND_PRONGS) {
                            double avgBend = ss.prongs().stream().mapToDouble(SocketState.Prong::bend).average().orElse(0.0);
                            liftY += avgBend * 1.4; // gem visibly lifts out as clamps pull open!
                        } else if (ss.stage() == WorkStage.POSITION_GEM) {
                            liftY += (1.0 - ss.seating()) * 0.35;
                        }
                        renderItemFlat(itemRenderer, level, pos, facing, gLoc.x, liftY, gLoc.z,
                                (float) ss.gemRotation(), 0.28F, cosmetic, pose, buffers, packedLight);
                        continue;
                    }

                    // Determine zone: primary workpiece centers during WORKING; secondary consumables stay on their outer STAGED cradles!
                    StationZone zone = resolveRenderZone(zones, stagedZones, vr, phase, kind);
                    if (zone == null) continue;

                    double u = zone.centerU();
                    double v = zone.centerV();
                    double y = dY + 0.36;
                    float extraYaw = 0.0F;
                    float scale = (float) Math.max(0.20, Math.min(0.44, Math.min(zone.widthU(), zone.depthV()) * 0.78 / 16.0));

                    if (working && isPrimaryWorkpiece(kind, vr.role())) {
                        u = 8.0;
                        v = 8.0;
                        scale = 0.34F;
                        if (kind == StationKind.SOCKETING || kind == StationKind.SALVAGING) {
                            u = 2.2;
                            v = 2.2;
                            scale = 0.23F;
                            extraYaw = -20;
                        }
                        if (kind == StationKind.GEM_CUTTING && ownerWork != null
                                && ownerWork.sim.legacyState() instanceof CuttingState cs) {
                            extraYaw = (float) cs.gemRotation();
                            scale = 0.34F;
                        }
                    } else if (working) {
                        double[] parked = workingConsumableSlot(kind, vr.role());
                        if (parked != null) {
                            u = parked[0];
                            v = parked[1];
                            scale = (float) parked[2];
                        }
                    } else if (vr.role() == StationRecord.Role.TRAY && kind == StationKind.SALVAGING) {
                        // Crisp 3x2 inset trough layout (u=3.6, 8.0, 12.4; v=5.0, 9.0) — zero overhang off block edge!
                        int slot = vr.index() % 6;
                        u = 3.6 + (slot % 3) * 4.4;
                        v = 5.0 + (slot / 3) * 4.0;
                        scale = 0.26F;
                    } else if (vr.role() == StationRecord.Role.BATCH && !working) {
                        // Fanned organic cluster inside dismantling bed; highlight selected page item cleanly!
                        int idx = vr.index();
                        double angle = idx * 2.15;
                        double rad = batchCount <= 1 ? 0.0 : Math.min(2.6, 1.0 + (idx % 4) * 0.45);
                        u = Mth.clamp(6.0 + Math.cos(angle) * rad, 2.5, 9.5);
                        v = Mth.clamp(6.0 + Math.sin(angle) * rad, 2.5, 9.5);
                        y = dY + 0.34 + (idx % 6) * 0.09;
                        extraYaw = ((idx % 5) - 2) * 11.0F;
                        scale = 0.34F;
                        if (idx == selectedBatchSlot) {
                            y += 0.48;
                            // Gold halo around currently focused batch item
                            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
                            drawLocalRing(pose, lines, facing, u, v, dY + 0.14, 1.35, 1.0F, 0.86F, 0.28F, 0.95F);
                        }
                    } else if (phase == StationRecord.Phase.OUTPUT && vr.role() == StationRecord.Role.TRAY && !reducedMotion) {
                        var receipt = StationCache.anchoredVerdict();
                        if (receipt != null && receipt.resolved().host().equals(view.host())) {
                            double remaining = Mth.clamp(1.0-(Util.getMillis()-receipt.receivedMs())/285.0,0,1);
                            v -= remaining*remaining*1.6;
                            y += remaining*.32;
                        }
                    }

                    // Physical stack layering (1..4 layers for counts 1 / 2..7 / 8..31 / 32..64)
                    int layers = (!working && vr.role() != StationRecord.Role.BATCH && vr.role() != StationRecord.Role.TARGET && vr.role() != StationRecord.Role.BASE)
                            ? stackLayerCount(vr.count()) : 1;
                    for (int l = 0; l < layers; l++) {
                        double lu = u + (l == 0 ? 0.0 : ((l % 2 == 1 ? 0.22 : -0.20) * l * 0.45));
                        double lv = v + (l == 0 ? 0.0 : ((l % 2 == 1 ? -0.18 : 0.20) * l * 0.45));
                        double ly = y + l * 0.18;
                        float lyaw = extraYaw + l * 9.0F;
                        renderItemFlat(itemRenderer, level, pos, facing, lu, ly, lv, lyaw, scale, cosmetic, pose, buffers, packedLight);
                    }
                }
            }

            // 3. Render active work geometry & baked contextual tool driven by continuous time & simulation state.
            if (phase == StationRecord.Phase.WORKING && view != null) {
                if (ownerWork != null) StationFixtures.render(kind, facing, ownerWork, pose, buffers, packedLight);
                FamilyWorkRenderer family = FAMILY_RENDERERS.get(kind);
                if (family != null) {
                    family.renderWork(kind, pos, facing, view, ownerWork, pose, buffers, packedLight, partialTick);
                } else {
                    renderGenericWorkMarker(kind, facing, view, ownerWork, pose, buffers);
                }

                int tx = ownerWork != null ? ownerWork.lastWorkX : view.toolX();
                int ty = ownerWork != null ? ownerWork.lastWorkY : view.toolY();
                int mask = ownerWork != null ? ownerWork.lastActions : view.pressed();
                StationRecord.Op op = ownerWork != null ? ownerWork.start.op() : observerOperation(view);
                WorkStage activeStage = resolveWorkStage(ownerWork, view.stageWire());
                StationArt.ToolAnimContext animCtx = ownerWork != null
                        ? buildAnimContext(continuousTicks, ownerWork)
                        : buildObserverAnimContext(continuousTicks, view);

                boolean hammerStation = kind == StationKind.SIMPLE_REFORGING || kind == StationKind.REFORGING;
                boolean primaryPressed = (mask & 1) != 0;
                StationArt.HammerPose hammerPose = hammerStation
                        ? StationArt.hammerPose(primaryPressed, animCtx.charge(), animCtx.strikeCharge(),
                                animCtx.msSinceStrike(), reducedMotion)
                        : null;
                boolean hammerSlamming = hammerPose != null && hammerPose.slamming();
                StationArt.Tool tool = hammerSlamming
                        ? StationArt.Tool.HAMMER
                        : StationArt.toolFor(kind, op, activeStage, mask);

                int renderX = tx;
                int renderY = ty;
                if (hammerSlamming) {
                    int sx = ownerWork != null ? ownerWork.lastStrikeWorkX : observerStrikeX(view);
                    int sy = ownerWork != null ? ownerWork.lastStrikeWorkY : observerStrikeY(view);
                    if (hammerPose.impactLocked()) {
                        renderX = sx;
                        renderY = sy;
                    } else {
                        double blend = Mth.clamp((animCtx.msSinceStrike() - StationArt.HAMMER_IMPACT_HOLD_MS)
                                / (double) (StationArt.HAMMER_SLAM_MS - StationArt.HAMMER_IMPACT_HOLD_MS), 0.0, 1.0);
                        renderX = (int) Math.round(sx + (tx - sx) * blend);
                        renderY = (int) Math.round(sy + (ty - sy) * blend);
                    }
                }
                StationArt.renderTool(tool, kind, facing, renderX, renderY, mask != 0, animCtx, pose, buffers, packedLight);

                // Crisp subtle ground contact reticle on work plane (replaces old vertical debug wireframe sticks!)
                VertexConsumer lines = buffers.getBuffer(RenderType.lines());
                Vec3 pt = StationLayout.workToLocal(kind, tx, ty);
                drawLocalRing(pose, lines, facing, pt.x, pt.z, kind.inlayHeight + 1.02,
                        mask != 0 ? .53 : .70, .05f,.04f,.08f,1f);
                drawLocalRing(pose, lines, facing, pt.x, pt.z, kind.inlayHeight + 1.03,
                        mask != 0 ? 0.45 : 0.62,
                        mask != 0 ? 1.0F : 0.90F, mask != 0 ? 0.88F : 0.95F, mask != 0 ? 0.30F : 1.0F,
                        mask != 0 ? 0.90F : 0.55F);
            }
        } finally {
            pose.popPose();
        }
    }

    /** Smithing retains its public addition until settlement. No outcome or owner data required. */
    public static StationRecord.Op observerOperation(StationViewS2C view) {
        if (view.kind() == StationKind.SOCKETING) {
            for (var item : view.views()) if (item.role()==StationRecord.Role.ADDITION) {
                if (item.model()==StationWire.VisibleRole.MODEL_GEM) return StationRecord.Op.SOCKET;
                return switch (item.item().toString()) {
                    case "apotheosis:sigil_of_withdrawal" -> StationRecord.Op.WITHDRAW;
                    case "apotheosis:sigil_of_unnaming" -> StationRecord.Op.UNNAME;
                    default -> StationRecord.Op.ADD;
                };
            }
            return StationRecord.Op.SOCKET;
        }
        return StationRecord.Op.REFORGE;
    }

    private static void renderMarkGlyphForZone(StationKind kind, byte facing, StationZone z, StationRecord.Phase phase,
                                               @Nullable OwnerViewS2C ov, boolean emphasize, boolean selected,
                                               float[] rarityRgb, float continuousTicks, boolean reducedMotion,
                                               PoseStack pose, MultiBufferSource buffers, int packedLight) {
        double y = kind.inlayHeight + 0.04;
        double pad = 0.45;
        double u0 = z.u0() + pad, u1 = z.u1() - pad, v0 = z.v0() + pad, v1 = z.v1() - pad;

        switch (z.role()) {
            case CHOICE -> {
                int cell = Math.min(2, Math.max(0, z.index()));
                boolean avail = isOfferAvailable(ov, z.index());
                float a = selected ? 1.0F : (emphasize ? 0.95F : (avail ? 0.72F : 0.32F));
                float r = avail ? rarityRgb[0] : 0.55F;
                float g = avail ? rarityRgb[1] : 0.50F;
                float b = avail ? rarityRgb[2] : 0.50F;
                StationArt.renderMarkQuad(cell, facing, u0 + 0.3, u1 - 0.3, v0 + 0.1, v1 - 0.1, y,
                        r, g, b, a, selected || emphasize, pose, buffers, packedLight);
            }
            case AFFIX -> {
                float a = selected ? 1.0F : (emphasize ? 0.95F : 0.68F);
                StationArt.renderMarkQuad(StationArt.MARK_AFFIX, facing, u0 + 0.3, u1 - 0.3, v0 + 0.1, v1 - 0.1, y,
                        selected ? 1.0F : rarityRgb[0], selected ? 0.88F : rarityRgb[1], selected ? 0.32F : rarityRgb[2],
                        a, selected || emphasize, pose, buffers, packedLight);
            }
            case MODE -> {
                int cell = z.index() == 0 ? StationArt.MARK_UPGRADE : StationArt.MARK_REROLL;
                float r = z.index() == 0 ? 1.0F : 0.78F;
                float g = z.index() == 0 ? 0.84F : 0.48F;
                float b = z.index() == 0 ? 0.28F : 1.0F;
                float a = selected ? 1.0F : (emphasize ? 0.92F : 0.58F);
                StationArt.renderMarkQuad(cell, facing, u0 + 0.3, u1 - 0.3, v0 + 0.1, v1 - 0.1, y,
                        r, g, b, a, selected || emphasize, pose, buffers, packedLight);
            }
            case PAGE -> {
                int cell = z.index() == 0 ? StationArt.MARK_PREV : StationArt.MARK_NEXT;
                float a = emphasize ? 0.98F : 0.60F;
                StationArt.renderMarkQuad(cell, facing, u0 + 0.2, u1 - 0.2, v0, v1, y,
                        0.95F, 0.86F, 0.62F, a, emphasize, pose, buffers, packedLight);
            }
            case SEAL -> {
                boolean ready = phase == StationRecord.Phase.READY || phase == StationRecord.Phase.ARMING;
                float pulse = (ready && !reducedMotion) ? (0.82F + 0.18F * Mth.sin(continuousTicks * 0.24F)) : 1.0F;
                float r = ready ? 0.35F : 0.55F;
                float g = ready ? 1.0F : 0.55F;
                float b = ready ? 0.58F : 0.60F;
                StationArt.renderMarkQuad(StationArt.MARK_SEAL, facing, u0 + 0.2, u1 - 0.2, v0 + 0.1, v1 - 0.1, y,
                        r, g, b, ready ? pulse : 0.38F, ready, pose, buffers, packedLight);
            }
            case OVERFLOW -> {
                StationArt.renderMarkQuad(StationArt.MARK_OVERFLOW, facing, u0, u1, v0, v1, y,
                        0.45F, 0.90F, 1.0F, emphasize ? 1.0F : 0.72F, emphasize, pose, buffers, packedLight);
            }
            case SOCKET -> {
                // Live engraved socket medallions on Smithing Table (hollow = empty, glowing = filled, cyan = +1 preview).
                if (ov != null && !ov.entries().isEmpty()) {
                    Quote.Entry e = ov.entries().get(0);
                    int before = Math.max(0, Math.min(4, e.maxYield()));
                    int after = Math.max(before, Math.min(4, e.sockets()));
                    int filled = Math.max(0, Math.min(before, e.alternatives()));
                    int count = Math.max(1, after);
                    double span = 1.6;
                    double startU = 8.0 - (count - 1) * span * 0.5;
                    for (int i = 0; i < count; i++) {
                        double cu = startU + i * span;
                        boolean isFilled = i < filled;
                        boolean isNewPreview = i >= before;
                        float r = isNewPreview ? 0.38F : (isFilled ? 0.35F : 0.72F);
                        float g = isNewPreview ? 0.90F : (isFilled ? 1.0F : 0.76F);
                        float b = isNewPreview ? 1.0F : (isFilled ? 0.62F : 0.82F);
                        StationArt.renderMarkQuad(StationArt.MARK_SOCKET, facing, cu - 0.65, cu + 0.65, 10.1, 11.4, y,
                                r, g, b, isFilled || isNewPreview ? 0.95F : 0.55F, isFilled || isNewPreview, pose, buffers, packedLight);
                    }
                }
            }
            default -> { }
        }
    }

    private static void renderItemFlat(ItemRenderer itemRenderer, Level level, BlockPos pos, byte facing,
                                       double u, double y, double v, float extraYaw, float scale,
                                       ItemStack cosmetic, PoseStack pose, MultiBufferSource buffers, int packedLight) {
        Vec3 localPos = StationLayout.localToWorld(BlockPos.ZERO, facing, u, y, v);
        pose.pushPose();
        pose.translate(localPos.x, localPos.y, localPos.z);
        pose.mulPose(Axis.YP.rotationDegrees(-facingDegrees(facing) + extraYaw));
        pose.mulPose(Axis.XP.rotationDegrees(84.0F));
        pose.scale(scale, scale, scale);
        itemRenderer.renderStatic(cosmetic, ItemDisplayContext.FIXED, packedLight,
                OverlayTexture.NO_OVERLAY, pose, buffers, level, (int) pos.asLong());
        pose.popPose();
    }

    private static StationArt.ToolAnimContext buildAnimContext(float ticks, @Nullable StationClient.ActiveWork ownerWork) {
        if (ownerWork == null) return StationArt.ToolAnimContext.idle(ticks);
        float charge = 0F;
        float heat = 0F;
        float bend = 0F;
        WorkState ws = ownerWork.sim.legacyState();
        if (ws instanceof ReforgeState rs) {
            charge = (float) rs.hammerCharge();
            heat = (float) rs.heat();
        } else if (ws instanceof CuttingState cs) {
            heat = (float) cs.heat();
        } else if (ws instanceof SocketState ss) {
            if (ss.stage() == WorkStage.POSITION_GEM) {
                bend = (float) ss.seating();
            } else {
                for (SocketState.Prong p : ss.prongs()) {
                    if (p.index() == ss.activeProng()) {
                        bend = (float) p.bend();
                        break;
                    }
                }
            }
        }
        long nowMs = Util.getMillis();
        return new StationArt.ToolAnimContext(
                ticks, charge, ownerWork.lastStrikeCharge, heat, bend,
                ownerWork.lastStrikeMs > 0L ? Math.max(0L, nowMs - ownerWork.lastStrikeMs) : 9999L,
                ownerWork.lastBeatHitMs > 0L ? Math.max(0L, nowMs - ownerWork.lastBeatHitMs) : 9999L
        );
    }

    private static StationArt.ToolAnimContext buildObserverAnimContext(float ticks, StationViewS2C view) {
        if (view.kind() != StationKind.SIMPLE_REFORGING && view.kind() != StationKind.REFORGING) {
            return StationArt.ToolAnimContext.idle(ticks);
        }
        StationCache.Key key = new StationCache.Key(view.host().dimension(), view.host().pos());
        ObserverHammerState st = OBSERVER_HAMMERS.computeIfAbsent(key, k -> new ObserverHammerState());
        int strikeOrdinal = WorkStage.STRIKE_ANCHORS.ordinal();
        long nowMs = Util.getMillis();
        boolean releasedStrike = st.lastStage == strikeOrdinal
                && ((st.lastPressed & 1) != 0 && (view.pressed() & 1) == 0
                || view.stageWire() != strikeOrdinal);
        if (releasedStrike) {
            st.lastStrikeMs = nowMs;
            st.strikeX = st.lastX;
            st.strikeY = st.lastY;
        }
        st.lastStage = view.stageWire();
        st.lastPressed = view.pressed();
        st.lastX = view.toolX();
        st.lastY = view.toolY();
        long since = st.lastStrikeMs > 0L ? Math.max(0L, nowMs - st.lastStrikeMs) : 9999L;
        float obsCharge = view.stageWire() == strikeOrdinal && (view.pressed() & 1) != 0 ? 0.72F : 0.0F;
        return new StationArt.ToolAnimContext(ticks, obsCharge, 0.75F, 0F, 0F, since, 9999L);
    }

    private static int observerStrikeX(StationViewS2C view) {
        ObserverHammerState st = OBSERVER_HAMMERS.get(new StationCache.Key(view.host().dimension(), view.host().pos()));
        return st != null ? st.strikeX : view.toolX();
    }

    private static int observerStrikeY(StationViewS2C view) {
        ObserverHammerState st = OBSERVER_HAMMERS.get(new StationCache.Key(view.host().dimension(), view.host().pos()));
        return st != null ? st.strikeY : view.toolY();
    }

    @Nullable
    private static WorkStage resolveWorkStage(@Nullable StationClient.ActiveWork ownerWork, int stageWire) {
        if (ownerWork != null) {
            if (ownerWork.sim.customState() instanceof AugmentState aug) return aug.stage();
            if (ownerWork.sim.customState() instanceof ShortSeverSimulation sever) return sever.stage();
            WorkState ws = ownerWork.sim.legacyState();
            if (ws != null) return ws.stage();
        }
        WorkStage[] all = WorkStage.values();
        return stageWire >= 0 && stageWire < all.length ? all[stageWire] : null;
    }

    private static int stackLayerCount(int count) {
        if (count >= 32) return 4;
        if (count >= 8) return 3;
        if (count >= 2) return 2;
        return 1;
    }

    private static boolean isPrimaryWorkpiece(StationKind kind, StationRecord.Role role) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING, AUGMENTING -> role == StationRecord.Role.TARGET;
            case SALVAGING -> role == StationRecord.Role.BATCH;
            case GEM_CUTTING -> role == StationRecord.Role.GEM;
            case SOCKETING -> role == StationRecord.Role.BASE;
        };
    }

    @Nullable
    private static StationZone resolveRenderZone(List<StationZone> activeZones, List<StationZone> stagedZones,
                                                 StationWire.VisibleRole vr, StationRecord.Phase phase, StationKind kind) {
        for (StationZone z : activeZones) {
            if (z.role() == vr.role() && (z.index() == vr.index() || vr.role() == StationRecord.Role.BATCH || vr.role() == StationRecord.Role.TRAY)) {
                return z;
            }
        }
        // Keep leftover consumables visible in their STAGED cradles during WORKING and OUTPUT!
        for (StationZone z : stagedZones) {
            if (z.role() == vr.role() && (z.index() == vr.index() || vr.role() == StationRecord.Role.BATCH)) {
                return z;
            }
        }
        if (phase == StationRecord.Phase.WORKING && isPrimaryWorkpiece(kind, vr.role())) {
            return StationZone.top(vr.role(), 0, 5.5, 10.5, 5.5, 10.5, kind.surfaceHeight);
        }
        return null;
    }

    private static boolean isOfferAvailable(@Nullable OwnerViewS2C ov, int idx) {
        if (ov == null) return true;
        for (Quote.Entry e : ov.entries()) {
            if (e.index() == idx) return e.available();
        }
        return true;
    }

    private static float[] resolveStagedRarityColor(@Nullable StationViewS2C view, @Nullable OwnerViewS2C ov) {
        ResourceLocation rarityId = null;
        if (ov != null) {
            for (Quote.Entry e : ov.entries()) {
                if (e.rarity() != null) { rarityId = e.rarity(); break; }
            }
        }
        if (rarityId == null && view != null) {
            for (StationWire.VisibleRole vr : view.views()) {
                if (vr.rarity() != null) { rarityId = vr.rarity(); break; }
            }
        }
        if (rarityId != null) {
            try {
                Purity p = StationCache.parsePurity(rarityId);
                if (p != null) {
                    int rgb = p.getColor().getValue();
                    return new float[]{((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F};
                }
                LootRarity r = RarityRegistry.INSTANCE.getValue(rarityId);
                if (r != null) {
                    int rgb = r.color().getValue();
                    return new float[]{((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F};
                }
            } catch (Throwable ignored) {}
        }
        return new float[]{0.96F, 0.84F, 0.45F};
    }

    public static void renderGenericWorkMarker(StationKind kind, byte facing, StationViewS2C view,
                                               @Nullable StationClient.ActiveWork localWork,
                                               PoseStack pose, MultiBufferSource buffers) {
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        if (localWork != null && localWork.sim.customState() instanceof ShortSeverSimulation sever) {
            float prog = (float) sever.progress();
            drawWorkRing(pose, lines, kind, facing, ShortSeverSimulation.CENTER_X, ShortSeverSimulation.CENTER_Y,
                    220.0, 1.0F, 0.80F + 0.18F * prog, 0.22F, 1.0F);
            drawWorkRing(pose, lines, kind, facing, ShortSeverSimulation.CENTER_X, ShortSeverSimulation.CENTER_Y,
                    Math.max(40.0, 220.0 * (1.0 - prog)), 0.35F, 1.0F, 0.55F, 0.95F);
        }
    }

    public static void drawWorkRing(PoseStack pose, VertexConsumer lines, StationKind kind, byte facing,
                                    int cx, int cy, double radiusWork, float r, float g, float b, float a) {
        Matrix4f mat = pose.last().pose();
        int segs = 28;
        Vec3 prev = null;
        for (int i = 0; i <= segs; i++) {
            double ang = Math.PI * 2.0 * i / segs;
            int wx = (int) Math.round(Math.max(0, Math.min(4095, cx + Math.cos(ang) * radiusWork)));
            int wy = (int) Math.round(Math.max(0, Math.min(4095, cy + Math.sin(ang) * radiusWork)));
            Vec3 loc = StationLayout.workToLocal(kind, wx, wy);
            Vec3 cur = StationLayout.localToWorld(BlockPos.ZERO, facing, loc.x, kind.inlayHeight + .89, loc.z);
            if (prev != null) {
                line(lines, mat, prev.x, prev.y, prev.z, cur.x, cur.y, cur.z, r, g, b, a);
            }
            prev = cur;
        }
    }

    public static void drawWorkArc(PoseStack pose, VertexConsumer lines, StationKind kind, byte facing,
                                   int cx, int cy, double radiusWork, double startRad, double endRad,
                                   double yLift, float r, float g, float b, float a) {
        Matrix4f mat = pose.last().pose();
        int segs = Math.max(4, (int) Math.ceil(Math.abs(endRad - startRad) / (Math.PI / 14.0)));
        Vec3 prev = null;
        for (int i = 0; i <= segs; i++) {
            double ang = startRad + (endRad - startRad) * i / segs;
            int wx = (int) Math.round(Math.max(0, Math.min(4095, cx + Math.cos(ang) * radiusWork)));
            int wy = (int) Math.round(Math.max(0, Math.min(4095, cy + Math.sin(ang) * radiusWork)));
            Vec3 loc = StationLayout.workToLocal(kind, wx, wy);
            Vec3 cur = StationLayout.localToWorld(BlockPos.ZERO, facing, loc.x, kind.inlayHeight + .72 + yLift, loc.z);
            if (prev != null) {
                line(lines, mat, prev.x, prev.y, prev.z, cur.x, cur.y, cur.z, r, g, b, a);
            }
            prev = cur;
        }
    }

    public static void drawLocalRing(PoseStack pose, VertexConsumer lines, byte facing,
                                     double cu, double cv, double yUnits, double radUnits,
                                     float r, float g, float b, float a) {
        Matrix4f mat = pose.last().pose();
        int segs = 20;
        Vec3 prev = null;
        for (int i = 0; i <= segs; i++) {
            double ang = Math.PI * 2.0 * i / segs;
            Vec3 cur = StationLayout.localToWorld(BlockPos.ZERO, facing,
                    cu + Math.cos(ang) * radUnits, yUnits, cv + Math.sin(ang) * radUnits);
            if (prev != null) {
                line(lines, mat, prev.x, prev.y, prev.z, cur.x, cur.y, cur.z, r, g, b, a);
            }
            prev = cur;
        }
    }

    public static void drawWorkPoint(PoseStack pose, VertexConsumer lines, StationKind kind, byte facing,
                                     int wx, int wy, double radiusUnits, float r, float g, float b, float a) {
        Vec3 loc = StationLayout.workToLocal(kind, wx, wy);
        drawLocalRing(pose, lines, facing, loc.x, loc.z, kind.inlayHeight + .94, radiusUnits * 0.72, r, g, b, a);
    }

    private static void drawZoneOutline(PoseStack pose, VertexConsumer lines, byte facing, StationZone z,
                                        double inlayY, float r, float g, float b, float a, boolean notch) {
        Matrix4f mat = pose.last().pose();
        if (z.verticalFrontRim()) {
            Vec3 p0 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u0(), z.y0(), 16.03);
            Vec3 p1 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u1(), z.y0(), 16.03);
            Vec3 p2 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u1(), z.y1(), 16.03);
            Vec3 p3 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u0(), z.y1(), 16.03);
            line(lines, mat, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, r, g, b, a);
            line(lines, mat, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z, r, g, b, a);
            line(lines, mat, p2.x, p2.y, p2.z, p3.x, p3.y, p3.z, r, g, b, a);
            line(lines, mat, p3.x, p3.y, p3.z, p0.x, p0.y, p0.z, r, g, b, a);
            return;
        }
        double y = (z.role() == StationRecord.Role.CHOICE || z.role() == StationRecord.Role.AFFIX)
                ? inlayY + 0.06 : inlayY + 0.02;
        Vec3 p0 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u0(), y, z.v0());
        Vec3 p1 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u1(), y, z.v0());
        Vec3 p2 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u1(), y, z.v1());
        Vec3 p3 = StationLayout.localToWorld(BlockPos.ZERO, facing, z.u0(), y, z.v1());
        line(lines, mat, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, r, g, b, a);
        line(lines, mat, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z, r, g, b, a);
        line(lines, mat, p2.x, p2.y, p2.z, p3.x, p3.y, p3.z, r, g, b, a);
        line(lines, mat, p3.x, p3.y, p3.z, p0.x, p0.y, p0.z, r, g, b, a);
        if (notch) {
            drawLocalRing(pose, lines, facing, z.centerU(), z.centerV(), y + 0.05, 0.55, r, g, b, a);
        }
    }

    public static void line(VertexConsumer vc, Matrix4f mat, double x0, double y0, double z0,
                            double x1, double y1, double z1, float r, float g, float b, float a) {
        float dx = (float) (x1 - x0);
        float dy = (float) (y1 - y0);
        float dz = (float) (z1 - z0);
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5F) return;
        dx /= len; dy /= len; dz /= len;
        vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(r, g, b, a).setNormal(dx, dy, dz);
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a).setNormal(dx, dy, dz);
    }

    private static float[] colorForZone(StationKind kind, StationZone z, StationRecord.Phase phase,
                                        boolean active, boolean highContrast, float[] rarityRgb) {
        if (phase == StationRecord.Phase.QUARANTINED) return new float[]{0.95F, 0.20F, 0.20F};
        if (highContrast && active) return new float[]{1.0F, 1.0F, 0.25F};
        if (z.role() == StationRecord.Role.SEAL) {
            return phase == StationRecord.Phase.READY || phase == StationRecord.Phase.ARMING
                    ? new float[]{0.35F, 1.0F, 0.58F} : new float[]{0.55F, 0.55F, 0.55F};
        }
        if (z.role() == StationRecord.Role.CHOICE) return active ? rarityRgb : new float[]{rarityRgb[0] * 0.7F, rarityRgb[1] * 0.7F, rarityRgb[2] * 0.7F};
        if (z.role() == StationRecord.Role.RETURN) return new float[]{0.92F, 0.66F, 0.35F};
        if (z.role() == StationRecord.Role.TRAY || z.role() == StationRecord.Role.OVERFLOW) {
            return new float[]{0.42F, 0.90F, 1.0F};
        }
        if (kind == StationKind.SIMPLE_REFORGING) return active ? new float[]{0.98F, 0.74F, 0.38F} : new float[]{0.76F, 0.54F, 0.28F};
        if (kind == StationKind.REFORGING) return active ? new float[]{0.86F, 0.72F, 1.0F} : new float[]{0.68F, 0.66F, 0.80F};
        if (kind == StationKind.AUGMENTING) return active ? new float[]{1.0F, 0.84F, 0.32F} : new float[]{0.74F, 0.56F, 0.96F};
        return active ? new float[]{0.96F, 0.90F, 0.45F} : new float[]{0.74F, 0.80F, 0.86F};
    }

    private static boolean isZoneSelected(StationZone z, @Nullable OwnerViewS2C ov) {
        if (ov == null) return false;
        if (z.role() == StationRecord.Role.CHOICE) return ov.selectedIndex() == z.index();
        if (z.role() == StationRecord.Role.AFFIX) return ov.selectedIndex() == ov.page() * 3 + z.index();
        if (z.role() == StationRecord.Role.MODE) {
            return (z.index() == 0 && ov.mode() == StationRecord.Mode.UPGRADE)
                    || (z.index() == 1 && ov.mode() == StationRecord.Mode.REROLL);
        }
        return false;
    }

    private static boolean hasItemInRole(@Nullable StationViewS2C view, StationRecord.Role role, int index) {
        if (view == null) return false;
        for (StationWire.VisibleRole vr : view.views()) {
            if (vr.role() == role && (role == StationRecord.Role.BATCH || role == StationRecord.Role.TRAY || vr.index() == index)) {
                return true;
            }
        }
        return false;
    }

    public static float facingDegrees(byte facing) {
        return switch (facing & 3) {
            case 0 -> 180.0F; // North
            case 1 -> 270.0F; // East
            case 2 -> 0.0F;   // South
            case 3 -> 90.0F;  // West
            default -> 0.0F;
        };
    }

    public static int lightAt(Level level, BlockPos pos) {
        return LevelRenderer.getLightColor(level, pos.above());
    }

    private StationScene() {}
}
