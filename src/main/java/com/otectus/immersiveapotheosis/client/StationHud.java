package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** One decision card. Its top edge never moves with the tool, hotbar or vanilla action bar. */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class StationHud {
    private static final ResourceLocation SKILL_TITLE = new ResourceLocation("runicskills", "title_overlay");

    record SkillTitleTransform(float tx, float ty, float scale) {}

    /**
     * Computes a compact upper-left placement for Runic Skills' centered title overlay
     * (drawn natively around {@code x = width / 2, y = height / 4 + 3.5}) that clears the
     * top station card, central workpiece, right minimap, and full 10-line bottom-left chat.
     */
    static SkillTitleTransform skillTitleTransform(int width, int height) {
        float scale = Math.max(0.35F, Math.min(0.58F, width / 800.0F));
        float tx = width * (0.16F - 0.5F * scale);
        float ty = height * 0.30F - (height * 0.25F + 3.5F) * scale;
        return new SkillTitleTransform(tx, ty, scale);
    }

    // Run at LOW (strictly before Diegesis' LOWEST HudSlide.begin listener) so canceling Pre never
    // leaves an unmatched HudSlide depth/pose push while still rendering the overlay once in the margin.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void positionSkillTitle(RenderGuiOverlayEvent.Pre event) {
        if (!SKILL_TITLE.equals(event.getOverlay().id())) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.options.hideGui || !(mc.gui instanceof ForgeGui gui)) return;
        if (!StationClient.isEngaged() && !StationClient.isAimingAtStation()) return;
        int width = event.getWindow().getGuiScaledWidth();
        int height = event.getWindow().getGuiScaledHeight();
        SkillTitleTransform tf = skillTitleTransform(width, height);
        var graphics = event.getGuiGraphics();
        event.setCanceled(true);
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(tf.tx(), tf.ty(), 0);
            graphics.pose().scale(tf.scale(), tf.scale(), 1);
            event.getOverlay().overlay().render(gui, graphics, event.getPartialTick(), width, height);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static long jadeTick = -1;
    private static long noticeUntil;
    private static BlockPos noticeHost;
    private static Component message;

    public static void markJadeContributed(long tick) { jadeTick = tick; }

    public static boolean notice(Component text) {
        Minecraft mc = Minecraft.getInstance();
        if (!StationClient.isAimingAtStation() || !(mc.hitResult instanceof BlockHitResult hit)) return false;
        noticeHost = hit.getBlockPos().immutable();
        message = text;
        noticeUntil = mc.level.getGameTime() + 32;
        StationEffects.narrateIfEnabled(text);
        return true;
    }

    static void clearNotice() {
        message = null;
        noticeHost = null;
        jadeTick = -1;
    }

    public static boolean hasNotice(BlockPos pos) {
        var level = Minecraft.getInstance().level;
        return level != null && pos.equals(noticeHost) && message != null && level.getGameTime() < noticeUntil;
    }

    @SubscribeEvent
    public static void hideFocusCrosshair(RenderGuiOverlayEvent.Pre event) {
        if (event.getOverlay() == VanillaGuiOverlay.CROSSHAIR.type() && StationFocus.isCapturingMouse()
                && StationClient.isWorking()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void draw(net.minecraftforge.client.event.RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;
        var g = event.getGuiGraphics();
        long tick = mc.level.getGameTime();
        var w = StationClient.activeWork();
        List<Component> rows = new ArrayList<>();
        if (w != null) {
            int seconds = Math.max(0, (w.start.limit()-w.sampledSteps+49)/50);
            if (StationInput.isEscapeConfirmPending(tick)) {
                rows.add(StationPresentation.abandon(w));
            } else {
                Component stage = StationHints.activeStageTitle(w);
                if (w.start.kind() == StationKind.SOCKETING || w.start.kind() == StationKind.AUGMENTING)
                    stage = StationPresentation.operation(w.start.op()).copy().append(" · ").append(stage);
                rows.add(StationPresentation.text("status", seconds, stage, StationPresentation.pct(w.sim.progress()),
                        StationPresentation.pct(w.sim.damage())));
                rows.add(StationHints.activeStageGuide(w));
                if (StationCache.rules().allowToggleHold() && ClientConfig.get(ClientConfig.TOGGLE_HOLD))
                    rows.add(StationPresentation.text("toggle"));
                if (w.start.kind()==StationKind.AUGMENTING && w.before!=null) {
                    Component name = StationPresentation.selectedAffix(w.before);
                    if (name!=null) rows.add(name);
                }
                if (w.impression != null && w.sampledSteps < w.impressionUntil) rows.add(w.impression);
                if (!mc.options.getCameraType().isFirstPerson() && !StationFocus.isFocused())
                    rows.add(StationPresentation.text("view", mc.options.keyTogglePerspective.getTranslatedKeyMessage()));
                if (StationInput.isDetailsHeld()) rows.add(StationPresentation.text("controls",
                        StationInput.FINE.getTranslatedKeyMessage(), StationInput.CENTER.getTranslatedKeyMessage(),
                        StationInput.EXIT.getTranslatedKeyMessage()));
            }
            card(g, mc.font, rows, (float) w.sim.progress(), StationInput.isEscapeConfirmPending(tick));
            return;
        }

        var owner = StationCache.ownerView();
        if (owner != null && owner.phase() == StationRecord.Phase.ARMING) {
            var host = owner.header().host();
            var live = StationCache.getPublicView(mc.level, host.pos());
            if (live != null && live.host().equals(host) && live.phase() == owner.phase()
                    && mc.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(host.pos())) <= 36) {
                long ticks = Math.max(0, owner.untilTick()-tick);
                Component action = !StationInput.areControlsReleased() ? Component.translatable("station.immersive_apotheosis.action.release")
                        : ticks > 0 ? Component.translatable("performance.immersive_apotheosis.count_in",
                        String.format(java.util.Locale.ROOT, "%.1fs", ticks / 20.0))
                        : Component.translatable("station.immersive_apotheosis.action.bind", StationInput.CONFIRM.getTranslatedKeyMessage());
                rows.addAll(StationPresentation.quote(owner, true, false, -1));
                rows.add(action.copy().append(" · ").append(StationPresentation.text("free", StationInput.EXIT.getTranslatedKeyMessage())));
                card(g, mc.font, rows, 1f-(float)ticks/Math.max(1,StationCache.rules().countInTicks()), StationPresentation.risk(owner)!=null);
                return;
            }
        }
        var av = StationCache.anchoredVerdict();
        BlockPos pos = mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK ? hit.getBlockPos() : null;
        if (av != null && net.minecraft.Util.getMillis()-av.receivedMs()<3000
                && (pos == null || !StationClient.isAimingAtStation())) pos = av.resolved().host().pos();
        if (pos == null) return;
        StationKind kind = StationHosts.kindOf(mc.level.getBlockState(pos));
        if (kind == null) return;
        var view = StationCache.getPublicView(mc.level, pos);
        if (!StationCache.rules().isStationActive(kind) && view == null) return;
        var v = StationCache.ownerViewFor(mc.level.dimension().location(), pos);
        boolean receipt = av != null && view != null && av.resolved().host().equals(view.host())
                && av.resolved().revision() == view.revision();
        boolean details = StationInput.isDetailsHeld();
        boolean jade = ClientConfig.get(ClientConfig.DISCOVERY) != ClientConfig.DiscoveryMode.HUD && tick-jadeTick <= 1 && jadeTick >= 0;
        boolean error = hasNotice(pos);
        if (receipt) {
            rows.add(StationPresentation.receipt(av.resolved(), av.op()));
            var comparison = StationPresentation.comparison(av,v);
            if (comparison != null) rows.add(comparison);
        }
        if (view != null && (view.phase() == StationRecord.Phase.OUTPUT || view.phase() == StationRecord.Phase.RECOVERY)) {
            if (error) rows.add(message);
            rows.add(StationPresentation.retrieval(view));
            if (receipt && view.phase()==StationRecord.Phase.OUTPUT && av.before()!=null) {
                var e=StationPresentation.selected(av.before());
                if (e!=null && av.op()==StationRecord.Op.SOCKET)
                    rows.add(StationPresentation.text("filled",e.alternatives()+1,e.sockets()));
                if (e!=null && av.op()==StationRecord.Op.WITHDRAW)
                    rows.add(StationPresentation.text("released",e.alternatives()));
            }
            card(g, mc.font, rows, -1, error);
            return;
        }
        if (jade && !details && !error && v == null) return;
        if (receipt && view.phase()==StationRecord.Phase.STAGED) rows.add(StationPresentation.text("rim"));
        var pick = StationRenderer.computeAimed(mc.level, pos, kind, StationRenderer.resolveClientFacing(mc.level, pos, kind, view), view, v);
        boolean risk = v != null && StationPresentation.risk(v) != null;
        if (v != null && view != null && v.header().host().equals(view.host()) && v.header().revision() == view.revision()) {
            int hover = pick != null && pick.zone().role() == StationRecord.Role.CHOICE ? pick.zone().index() : -1;
            rows.addAll(StationPresentation.quote(v, false, details, hover));
        }
        if (error) rows.add(message);
        else if (ClientConfig.get(ClientConfig.SHOW_HINTS) || details) {
            var prompt = StationHints.approachPrompt(kind, view, v, pick);
            if (view == null && !ClientConfig.get(ClientConfig.COMPACT)) rows.add(Component.translatable(kind.translationKey()));
            if (view != null && view.phase() == StationRecord.Phase.READY && !details && !ClientConfig.get(ClientConfig.COMPACT))
                prompt = prompt.copy().append(" · ").append(StationPresentation.text("details", StationInput.DETAILS.getTranslatedKeyMessage()));
            rows.add(prompt);
        }
        card(g, mc.font, rows, -1, risk || error);
    }

    private static void card(GuiGraphics g, Font font, List<Component> rows, float progress, boolean warning) {
        if (rows.isEmpty()) return;
        int width = g.guiWidth(), height = g.guiHeight();
        float scale = (float) ClientConfig.get(ClientConfig.HUD_SCALE);
        var toasts = Minecraft.getInstance().getToasts();
        boolean toast = toasts.getToast(net.minecraft.client.gui.components.toasts.AdvancementToast.class,
                net.minecraft.client.gui.components.toasts.Toast.NO_TOKEN) != null;
        int lane = toast ? width-164 : width;
        int limit = Math.max(80, (int)((lane-26)/scale));
        List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
        for (var row : rows) lines.addAll(font.split(row, limit));
        int widest = 0;
        for (var line : lines) widest = Math.max(widest, font.width(line));
        int h = lines.size()*11 + (progress >= 0 ? 10 : 6);
        scale = Math.min(scale, height * .41f/h);
        int half = (widest+1)/2 + 7;
        boolean contrast = ClientConfig.get(ClientConfig.HIGH_CONTRAST);
        int accent = contrast ? 0xffffff55 : warning ? 0xffff9e63 : 0xfff3ce86;
        g.pose().pushPose();
        g.pose().translate(lane/2, 5, 0);
        g.pose().scale(scale, scale, 1);
        g.fill(-half, 0, half, h, contrast ? 0xfa000000 : 0xd311141c);
        g.fill(-half, 0, -half+2, h, accent);
        g.fill(half-2, 0, half, h, accent);
        int y = 4;
        for (var line : lines) {
            g.drawString(font, line, -font.width(line)/2, y, y == 4 ? accent : 0xfff6f6f4, true);
            y += 11;
        }
        if (progress >= 0) {
            int end = half-5;
            g.fill(-end,h-5,end,h-3,0xff4b505c);
            g.fill(-end,h-5,Math.round(end*(2*Math.min(1,progress)-1)),h-3,contrast ? accent : 0xff73dac5);
        }
        g.pose().popPose();
    }

    private StationHud() {}
}
