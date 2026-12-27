package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.minigame.AugmentDefinition;
import com.otectus.immersiveapotheosis.minigame.GestureEngine;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.minigame.WorkSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkState;
import com.otectus.immersiveapotheosis.network.ForgetS2C;
import com.otectus.immersiveapotheosis.network.InputsC2S;
import com.otectus.immersiveapotheosis.network.ModNetwork;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.RulesS2C;
import com.otectus.immersiveapotheosis.network.StartS2C;
import com.otectus.immersiveapotheosis.network.StationIntentC2S;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.network.StationWire;
import com.otectus.immersiveapotheosis.network.WorkAckS2C;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRouter;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Client-side controller for protocol 3.3 stations: receives server projections, manages arming handshake,
 * predicts active work deterministically, flushes bounded 5-frame input batches, and handles verdicts.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class StationClient {
    private static final int FLUSH_BATCH = 5;

    /** Optional factory for non-legacy simulations on the client (e.g. Phase 3B AugmentSimulation). */
    public interface ClientSim {
        boolean finished();
        int elapsedSteps();
        int stageWire();
        double progress();
        double damage();
        void step(WorkInput input);
        @Nullable WorkState legacyState();
        @Nullable Object customState();
    }

    @FunctionalInterface
    public interface ClientSimFactory {
        @Nullable ClientSim create(StartS2C start);
    }

    @FunctionalInterface
    public interface InputSampler {
        WorkInput sample(ActiveWork work, BlockPos pos, StationKind kind, byte facing, double assistance);
    }

    @Nullable private static volatile ClientSimFactory customSimFactory;
    @Nullable private static volatile InputSampler inputSampler;

    public static void setCustomSimFactory(@Nullable ClientSimFactory factory) {
        customSimFactory = factory;
    }

    public static void setInputSampler(@Nullable InputSampler sampler) {
        inputSampler = sampler;
    }

    public static final class ActiveWork {
        public final StartS2C start;
        OwnerViewS2C before;
        public final ClientSim sim;
        final List<WorkInput> sentHistory = new ArrayList<>();
        final List<WorkInput> pending = new ArrayList<>();
        int pendingFirstStep;
        int sampledSteps;
        int flushedSteps;
        long lastFlushTick;
        long lastResendTick;
        int remainderMs;
        int ackedNextStep;
        int ackedExecuted;
        public int lastActions;
        public long lastStrikeMs;
        public float lastStrikeCharge;
        public int lastStrikeWorkX = 2048;
        public int lastStrikeWorkY = 2048;
        public long lastBeatHitMs;
        public int lastWorkX = 2048;
        public int lastWorkY = 2048;
        int lastStage = -1;
        // Delta trackers for zero-latency local sound & particle cues during work
        Component impression;
        int impressionUntil;
        double previousForce, previousHeat, previousPressure, lastProgress;
        int lastProng = -1;
        int previousLocks;
        int prevStruckCount;
        int prevTraceTick;
        int prevExtractedCount;
        int prevPolishBits;
        int prevAttunedCount;
        int prevBoundCount;
        int prevBeatPreTicked = -1;
        int prevBeatRung = -1;
        boolean prevAligned;
        double prevDamage;
        int lastLoopStep = -100;

        ActiveWork(StartS2C start, ClientSim sim) {
            this.start = start;
            this.sim = sim;
        }
    }

    @Nullable private static ActiveWork activeWork;
    private static boolean armingAckSent;
    @Nullable private static UUID confirmSentQuoteId;
    private static int localIntentSeq;
    private static long lastCountdownCueTick = -1L;
    private static int countdownStepIndex;

    static {
        StationRouter.setClientOccupiedFacing((pos, level) -> {
            var view = StationCache.getPublicView(level, pos);
            return view != null && StationCache.isOccupied(level, pos) ? view.facing() : null;
        });
        com.otectus.immersiveapotheosis.station.StationRules.setClientRuleOverlay(
                new com.otectus.immersiveapotheosis.station.StationRules.ClientRuleOverlay() {
                    @Override public boolean isSynced() { return StationCache.hasSyncedRules(); }
                    @Override public boolean isEnabled(StationKind kind) { return StationCache.rules().isEnabled(kind); }
                    @Override public boolean handsOnSigils() { return StationCache.rules().handsOnSigils(); }
                });
    }

    public static boolean isWorking() { return activeWork != null; }
    public static boolean isArming() {
        OwnerViewS2C ov = StationCache.ownerView();
        return activeWork == null && ov != null && ov.phase() == StationRecord.Phase.ARMING;
    }
    public static boolean hasOwnerView() { return StationCache.ownerView() != null; }
    public static boolean isEngaged() { return isWorking() || isArming() || StationFocus.isFocused(); }

    public static boolean isAimingAtStation() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null || !(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr)
                || bhr.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return false;
        }
        StationKind kind = com.otectus.immersiveapotheosis.world.StationHosts.kindOf(mc.level.getBlockState(bhr.getBlockPos()));
        return kind != null && StationCache.rules().isStationActive(kind);
    }

    @Nullable
    public static ActiveWork activeWork() { return activeWork; }

    @Nullable
    public static BlockPos activePos() {
        if (activeWork != null) return activeWork.start.header().host().pos();
        OwnerViewS2C ov = StationCache.ownerView();
        return ov != null ? ov.header().host().pos() : null;
    }

    @Nullable
    public static StationKind activeKind() {
        if (activeWork != null) return activeWork.start.kind();
        OwnerViewS2C ov = StationCache.ownerView();
        if (ov == null) return null;
        StationViewS2C pv = StationCache.getPublicView(ov.header().host().dimension(), ov.header().host().pos());
        return pv != null ? pv.kind() : null;
    }

    public static byte activeFacing() {
        BlockPos pos = activePos();
        Minecraft mc = Minecraft.getInstance();
        if (pos != null && mc.level != null) {
            StationViewS2C pv = StationCache.getPublicView(mc.level, pos);
            if (pv != null) return pv.facing();
        }
        return 2;
    }

    // ------------------------------------------------------------------ S2C handlers

    public static void onRules(RulesS2C msg) {
        boolean prevGemCutting = StationCache.rules().isStationActive(StationKind.GEM_CUTTING);
        StationCache.putRules(msg);
        boolean nextGemCutting = StationCache.rules().isStationActive(StationKind.GEM_CUTTING);
        if (prevGemCutting != nextGemCutting) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer != null) mc.levelRenderer.allChanged();
        }
    }

    public static void onStationView(StationViewS2C msg) {
        StationCache.putPublicView(msg);
        if (StationCache.getPublicView(msg.host().dimension(), msg.host().pos()) == msg && msg.fx() > 0
                && (activeWork == null || !activeWork.start.header().host().equals(msg.host())) && msg.phase() == StationRecord.Phase.WORKING) {
            StationEffects.playCueSound(msg.host().pos(), msg.fx());
        }
    }

    public static void onOwnerView(OwnerViewS2C msg) {
        var previousOwner = StationCache.ownerView();
        StationCache.putOwnerView(msg);
        if (StationCache.ownerView() != msg) return;
        if (previousOwner == null || previousOwner.header().revision() != msg.header().revision())
            StationHud.clearNotice();
        localIntentSeq = msg.nextIntent();
        if (msg.phase() == StationRecord.Phase.ARMING && !armingAckSent) {
            var narration = Component.empty();
            for (var line : StationPresentation.quote(msg, true, false, -1)) narration.append(line).append(". ");
            StationEffects.narrateIfEnabled(narration);
        }
        if (msg.phase() == StationRecord.Phase.ARMING) {
            if (confirmSentQuoteId != null && !confirmSentQuoteId.equals(msg.quoteId())) {
                confirmSentQuoteId = null;
            }
            if (!armingAckSent && StationInput.areControlsReleased()) {
                armingAckSent = true;
                countdownStepIndex = 0;
                sendIntent(StationIntentC2S.ACTION_READY_ACK, 0);
            }
            BlockPos pos = msg.header().host().pos();
            StationKind kind = activeKind();
            if (kind != null && !StationFocus.isFocused()) {
                StationFocus.enterForWork(pos, kind, activeFacing());
            }
        } else {
            armingAckSent = false;
            confirmSentQuoteId = null;
        }
    }

    public static void onStart(StartS2C msg) {
        armingAckSent = false;
        confirmSentQuoteId = null;
        var quote = StationCache.ownerView();
        StationCache.clearOwnerView();
        StationCache.dismissVerdict();
        StationHud.clearNotice();
        StationInput.resetCursor();
        ClientSim sim = createClientSim(msg);
        activeWork = new ActiveWork(msg, sim);
        if (quote != null && quote.header().host().equals(msg.header().host())
                && quote.header().session().equals(msg.header().session())) activeWork.before = quote;
        StationFocus.enterForWork(msg.header().host().pos(), msg.kind(), activeFacing());
        StationEffects.narrateIfEnabled(Component.translatable(msg.kind().translationKey()));
    }

    public static void onWorkAck(WorkAckS2C msg) {
        ActiveWork w = activeWork;
        if (w == null || !w.start.txId().equals(msg.txId())) return;
        w.ackedNextStep = msg.nextStep();
        w.ackedExecuted = msg.executedSteps();
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level != null ? mc.level.getGameTime() : 0L;
        // Resend ONLY already-flushed frames if server is genuinely behind (never resend buffered w.pending frames!).
        if (msg.nextStep() < w.flushedSteps
                && now - w.lastFlushTick >= 4L
                && now - w.lastResendTick >= 4L
                && msg.nextStep() < w.sentHistory.size()) {
            int from = msg.nextStep();
            int end = Math.min(Math.min(w.flushedSteps, w.sentHistory.size()), from + InputsC2S.MAX_FRAMES);
            if (end > from) {
                w.lastResendTick = now;
                ModNetwork.sendToServer(new InputsC2S(w.start.header(), w.start.txId(), from,
                        List.copyOf(w.sentHistory.subList(from, end))));
            }
        }
    }

    public static void onResolved(ResolvedS2C msg) {
        boolean wasWorking = activeWork != null && activeWork.start.txId().equals(msg.txId());
        if (activeWork != null && (!wasWorking || !activeWork.start.header().host().equals(msg.host())
                || !activeWork.start.header().session().equals(msg.session()))) return;
        var quote = StationCache.ownerView();
        var before = wasWorking ? activeWork.before : quote != null && quote.phase()==StationRecord.Phase.ARMING
                && quote.header().host().equals(msg.host()) && quote.header().session().equals(msg.session()) ? quote : null;
        var op = wasWorking ? activeWork.start.op() : before == null ? null : before.op();
        if (wasWorking) {
            activeWork = null;
            StationInput.closeControls();
        }
        armingAckSent = false;
        confirmSentQuoteId = null;
        if (StationFocus.isFocused()) {
            StationFocus.beginExit();
        }
        OwnerViewS2C ov = StationCache.ownerView();
        if (ov != null && ov.header().host().equals(msg.host()) && ov.header().session().equals(msg.session())
                && ov.phase() == StationRecord.Phase.ARMING) {
            StationCache.clearOwnerView();
        }

        Minecraft mc = Minecraft.getInstance();
        // Free cancel during ARMING: brief non-sticky action-bar confirmation, never a sticky "Ready." banner.
        if (msg.disposition() == ResolvedS2C.DISP_CANCELLED) {
            if (mc.player != null) {
                Component cancelText = msg.reason() == com.otectus.immersiveapotheosis.station.StationReason.OK
                        ? Component.translatable("message.immersive_apotheosis.performance.cancelled")
                        : Component.translatable(msg.reason().translationKey());
                if (!StationHud.notice(cancelText)) mc.player.displayClientMessage(cancelText, true);
            }
            return;
        }

        boolean isNew = StationCache.recordVerdictIfNew(msg, op, before, Util.getMillis());
        if (!isNew) return;

        Component text = StationPresentation.receipt(msg, op);
        StationEffects.narrateIfEnabled(text);
        if (StationPresentation.augment(op) && (msg.disposition()==ResolvedS2C.DISP_INTERRUPTED
                || msg.disposition()==ResolvedS2C.DISP_COMPLETED)) {
            StationEffects.playMilestoneSound(msg.host().pos(), net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME,
                    .48f, op==StationRecord.Op.REROLL ? .78f : 1.38f);
        } else if (msg.disposition() == ResolvedS2C.DISP_COMPLETED && msg.reason() == com.otectus.immersiveapotheosis.station.StationReason.OK
                && (msg.band() == null || !msg.band().isFailure() && (op != StationRecord.Op.CUT || msg.band().grantsFull()))) {
            boolean perfect = msg.band() == com.otectus.immersiveapotheosis.minigame.OutcomeBand.PERFECT;
            StationEffects.playCompletionFanfare(msg.host().pos(), perfect);
            if (perfect) {
                StationEffects.emitMilestoneParticles(msg.host().pos(),
                        net.minecraft.world.phys.Vec3.atCenterOf(msg.host().pos()).add(0.0, 0.55, 0.0), 15, 4);
            }
        } else if (msg.disposition() == ResolvedS2C.DISP_FAULT || msg.disposition() == ResolvedS2C.DISP_INTERRUPTED) {
            StationEffects.playCueSound(msg.host().pos(), 16);
        }
        if (ClientConfig.get(ClientConfig.CHAT_VERDICT) && mc.player != null && !wasWorking) {
            mc.player.displayClientMessage(text, false);
        }
    }

    public static void onForget(ForgetS2C msg) {
        ActiveWork w = activeWork;
        if (w != null && w.start.header().host().equals(msg.host()) && msg.revision() >= w.start.header().revision()) {
            activeWork = null;
            StationInput.clearHeldStates();
            StationFocus.abortImmediate();
        }
        StationCache.forget(msg);
    }

    // ------------------------------------------------------------------ Outbound intents

    public static void sendIntent(int action, int index) {
        OwnerViewS2C ov = StationCache.ownerView();
        if (ov == null) return;
        int seq = localIntentSeq++;
        ModNetwork.sendToServer(new StationIntentC2S(ov.header(), seq, action, index, ov.quoteId()));
    }

    public static void tryConfirmBind() {
        OwnerViewS2C ov = StationCache.ownerView();
        Minecraft mc = Minecraft.getInstance();
        if (ov == null || ov.phase() != StationRecord.Phase.ARMING || mc.level == null) return;
        if (!armingAckSent) return;
        if (mc.level.getGameTime() < ov.untilTick()) return;
        if (confirmSentQuoteId != null && confirmSentQuoteId.equals(ov.quoteId())) return;
        confirmSentQuoteId = ov.quoteId();
        sendIntent(StationIntentC2S.ACTION_CONFIRM_BIND, 0);
    }

    public static void sendCancel() {
        ActiveWork w = activeWork;
        if (w != null) {
            int seq = localIntentSeq++;
            ModNetwork.sendToServer(new StationIntentC2S(w.start.header(), seq, StationIntentC2S.ACTION_CANCEL, 0, new UUID(0L, 0L)));
            return;
        }
        OwnerViewS2C ov = StationCache.ownerView();
        if (ov != null) {
            sendIntent(StationIntentC2S.ACTION_CANCEL, 0);
        }
    }

    // ------------------------------------------------------------------ Client tick & cleanup

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            resetSessionState();
            return;
        }

        // Opening another screen exits focus & cancels arming/work cleanly (§2.4).
        if (mc.screen != null) {
            if (StationFocus.isFocused()) StationFocus.abortImmediate();
            if (isArming() || isWorking()) {
                StationInput.clearHeldStates();
                sendCancel();
            }
            return;
        }

        StationFocus.tick();
        StationInput.tickHotkeys();

        // Arming acknowledgement & countdown cues.
        OwnerViewS2C ov = StationCache.ownerView();
        if (ov != null && ov.phase() == StationRecord.Phase.ARMING && activeWork == null) {
            if (!armingAckSent && StationInput.areControlsReleased()) {
                armingAckSent = true;
                sendIntent(StationIntentC2S.ACTION_READY_ACK, 0);
            }
            long now = mc.level.getGameTime();
            long rem = ov.untilTick() - now;
            int total = Math.max(1, StationCache.rules().countInTicks());
            if (rem == total || rem == (total * 2L) / 3L || rem == total / 3L || rem == 0L) {
                if (now != lastCountdownCueTick) {
                    lastCountdownCueTick = now;
                    StationEffects.playCountdownCue(ov.header().host().pos(), countdownStepIndex++, rem == 0L);
                }
            }
        }

        // Advance active work prediction paced at 50 ms per client tick (matching server WorkClock).
        ActiveWork w = activeWork;
        if (w != null) {
            long now = mc.level.getGameTime();
            if (now < w.start.startTick()) return;
            // Pace prediction against ACKs so low TPS never overflows lead limit.
            int lead = w.sampledSteps - w.ackedExecuted;
            if (lead >= 15) return;

            w.remainderMs += 50;
            int stepsThisTick = w.remainderMs / WorkDefinition.STEP_MS;
            w.remainderMs %= WorkDefinition.STEP_MS;

            BlockPos pos = w.start.header().host().pos();
            byte facing = activeFacing();

            InputSampler sampler = inputSampler;
            for (int i = 0; i < stepsThisTick && !w.sim.finished() && w.sampledSteps < w.start.limit(); i++) {
                WorkInput sample = sampler != null
                        ? sampler.sample(w, pos, w.start.kind(), facing, w.start.assist())
                        : StationInput.sampleStep(pos, w.start.kind(), facing, w.start.assist());
                if (w.pending.isEmpty()) w.pendingFirstStep = w.sampledSteps;
                w.pending.add(sample);
                w.sentHistory.add(sample);
                w.sim.step(sample);
                w.sampledSteps++;
                w.lastWorkX = sample.x();
                w.lastWorkY = sample.y();

                boolean released = w.lastActions != 0 && sample.actions() == 0;
                int prevActions = w.lastActions;
                w.lastActions = sample.actions();

                emitLiveWorkFeedback(w, pos, facing, sample, prevActions);

                int stage = w.sim.stageWire();
                if (stage != w.lastStage) {
                    w.lastStage = stage;
                    StationEffects.narrateIfEnabled(StationPresentation.guide(w));
                    if (w.sampledSteps > 2 && !w.sim.finished()) {
                        StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, 0.55F, 1.18F);
                    }
                }

                if (w.pending.size() >= FLUSH_BATCH || released || w.sim.finished()) {
                    ModNetwork.sendToServer(new InputsC2S(w.start.header(), w.start.txId(),
                            w.pendingFirstStep, List.copyOf(w.pending)));
                    w.flushedSteps = w.pendingFirstStep + w.pending.size();
                    w.lastFlushTick = now;
                    w.pending.clear();
                }
            }
            if (!w.pending.isEmpty() && now - w.lastFlushTick >= 2L) {
                ModNetwork.sendToServer(new InputsC2S(w.start.header(), w.start.txId(),
                        w.pendingFirstStep, List.copyOf(w.pending)));
                w.flushedSteps = w.pendingFirstStep + w.pending.size();
                w.lastFlushTick = now;
                w.pending.clear();
            }
        }

        // Dismiss anchored verdict if player walks > 6 blocks away from the station.
        StationCache.AnchoredVerdict av = StationCache.anchoredVerdict();
        if (av != null) {
            BlockPos vp = av.resolved().host().pos();
            if (mc.player.distanceToSqr(vp.getX() + 0.5, vp.getY() + 0.5, vp.getZ() + 0.5) > 36.0
                    || Util.getMillis() - av.receivedMs() > 15_000L) {
                StationCache.dismissVerdict();
            }
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetSessionState();
        StationCache.clearAll();
        StationEffects.clearAll();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            resetSessionState();
            StationCache.clearAll();
            StationEffects.clearAll();
        }
    }

    public static void resetSessionState() {
        StationHud.clearNotice();
        activeWork = null;
        armingAckSent = false;
        confirmSentQuoteId = null;
        StationInput.clearHeldStates();
        StationFocus.abortImmediate();
    }

    private static void emitLiveWorkFeedback(ActiveWork w, BlockPos pos, byte facing, WorkInput sample, int prevActions) {
        net.minecraft.world.phys.Vec3 loc = com.otectus.immersiveapotheosis.world.StationLayout.workToLocal(w.start.kind(), sample.x(), sample.y());
        net.minecraft.world.phys.Vec3 toolWorld = com.otectus.immersiveapotheosis.world.StationLayout.localToWorld(
                pos, facing, loc.x, w.start.kind().inlayHeight + 0.35, loc.z);
        int step = w.sampledSteps;

        // 1. Short Sever (Salvaging small-yield quick path)
        if (w.sim.customState() instanceof ShortSeverSimulation quick) {
            if (quick.holdSteps() == ShortSeverSimulation.REQUIRED_HOLD_STEPS) {
                StationEffects.narrateIfEnabled(StationPresentation.guide(w));
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.LEVER_CLICK, .42F, 1.45F);
            } else if (quick.holdSteps()==1) {
                w.lastLoopStep = step;
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.GRINDSTONE_USE, 0.38F, 1.35F, 6L);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SPARK, 2);
            }
            return;
        }

        // 2. Augmenting (Attune + rhythmic Bind Rune)
        if (w.sim.customState() instanceof com.otectus.immersiveapotheosis.minigame.AugmentState aug) {
            boolean reroll = aug.reroll();
            int attuned = 0;
            int bound = 0;
            for (var n : aug.nodes()) {
                if (n.attuned()) attuned++;
                if (n.bound()) bound++;
            }
            if (attuned > w.prevAttunedCount) {
                w.prevAttunedCount = attuned;
                float pitch = 0.95F + attuned * 0.12F;
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, pitch);
                StationEffects.emitTypedParticles(pos, toolWorld, reroll ? StationEffects.PARTICLE_WITCH : StationEffects.PARTICLE_ENCHANT, 3);
            } else if (aug.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.ATTUNE && sample.secondary() && step - w.lastLoopStep >= 18) {
                w.lastLoopStep = step;
                float pitch = 0.75F + (float) Math.min(1.0, aug.activeCharge()) * 0.55F;
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME.value(), 0.42F, pitch, 8L);
                StationEffects.emitTypedParticles(pos, toolWorld, reroll ? StationEffects.PARTICLE_WITCH : StationEffects.PARTICLE_ENCHANT, 2);
            }
            if (aug.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.BIND_RUNE) {
                int toBeat = aug.nextBeatStep() - aug.elapsedSteps();
                if (toBeat <= 20 && toBeat >= 17 && w.prevBeatPreTicked != aug.nextBeatStep()) {
                    w.prevBeatPreTicked = aug.nextBeatStep();
                    StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HAT.value(), 0.48F, 1.25F);
                }
                if (toBeat <= 1 && toBeat >= -1 && w.prevBeatRung != aug.nextBeatStep()) {
                    w.prevBeatRung = aug.nextBeatStep();
                    float[] scale = {1.00F, 1.12F, 1.26F, 1.50F, 1.68F};
                    float p = scale[Math.min(scale.length - 1, bound)];
                    StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(), 0.60F, p);
                }
            }
            if (bound > w.prevBoundCount) {
                w.prevBoundCount = bound;
                w.lastBeatHitMs = Util.getMillis();
                float[] scale = {1.00F, 1.12F, 1.26F, 1.50F, 1.68F};
                int tone = Math.min(scale.length - 1, Math.max(0, bound - 1));
                float p = scale[reroll ? scale.length-1-tone : tone];
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP, 0.65F, p);
                StationEffects.emitTypedParticles(pos, toolWorld, reroll ? StationEffects.PARTICLE_WITCH : StationEffects.PARTICLE_END_ROD, 4);
            } else if (aug.damage() > w.prevDamage + 0.04) {
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(), 0.55F, 0.65F);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SMOKE, 2);
            }
            w.prevDamage = aug.damage();
            return;
        }

        // 3. Reforging (Bellows heat -> Hammer strike -> Seal trace)
        WorkState legacy = w.sim.legacyState();
        if (legacy instanceof com.otectus.immersiveapotheosis.minigame.ReforgeState rs) {
            int struck = 0;
            for (var a : rs.anchors()) if (a.struck()) struck++;
            int locks = 0;
            for (var a : rs.anchors()) if (a.heatLocked()) locks++;
            if (locks > w.previousLocks) {
                w.previousLocks = locks;
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.LEVER_CLICK, .36F, 1.2F);
            }
            if (struck > w.prevStruckCount) {
                var a = rs.anchors().get(struck-1);
                double error = w.previousForce-a.targetForce();
                boolean centered = Math.abs(error)<=rs.forceTolerance();
                w.impression = StationPresentation.text("imprint",StationPresentation.text(centered?"true":error<0?"short":"long"),
                        StationPresentation.pct(a.heat()), StationPresentation.pct(a.alignment()));
                w.impressionUntil = step+42;
                w.prevStruckCount = struck;
                w.lastStrikeMs = Util.getMillis();
                w.lastStrikeCharge = (float) Math.max(0.35, w.previousForce);
                w.lastStrikeWorkX = a.point().x();
                w.lastStrikeWorkY = a.point().y();
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.ANVIL_LAND, 0.40F, centered ? 1.24F : .78F);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_LAVA, 4);
            } else if (rs.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.STRIKE_ANCHORS
                    && w.previousForce >= 0.08 && rs.hammerCharge() == 0.0
                    && !sample.primary() && !sample.secondary()) {
                w.lastStrikeMs = Util.getMillis();
                w.lastStrikeCharge = (float) Math.max(0.25, w.previousForce);
                w.lastStrikeWorkX = sample.x();
                w.lastStrikeWorkY = sample.y();
            } else if (sample.secondary() && step - w.lastLoopStep >= 20) {
                w.lastLoopStep = step;
                if (rs.heat() > rs.heatHigh()) {
                    StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, 0.30F, 1.55F);
                    StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SMOKE, 3);
                } else {
                    float pitch = 1.05F + (float) Math.min(1.0, rs.heat()) * 0.45F;
                    StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.FIRE_AMBIENT, 0.55F, pitch, 8L);
                    StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_FLAME, 2);
                }
            } else if (rs.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.STRIKE_ANCHORS
                    && sample.primary() && (prevActions & WorkInput.PRIMARY) == 0) {
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.CHAIN_PLACE, 0.25F, 1.15F, 6L);
            } else if (rs.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.TRACE_SEAL && sample.primary()) {
                int traceBucket = (int) Math.floor(rs.traceProgress() * 16.0);
                if (traceBucket > w.prevTraceTick) {
                    w.prevTraceTick = traceBucket;
                    StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.AMETHYST_CLUSTER_HIT, 0.40F,
                            0.95F + (float) rs.traceProgress() * 0.50F, 6L);
                    StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_ELECTRIC, 2);
                }
            }
            w.previousForce = rs.hammerCharge();
            return;
        }

        // 4. Salvaging (Cut seams -> Extract components)
        if (legacy instanceof com.otectus.immersiveapotheosis.minigame.SalvageState ss) {
            boolean advanced = ss.progress() > w.lastProgress;
            w.lastProgress = ss.progress();
            int removed = 0;
            for (var c : ss.components()) if (c.removed()) removed++;
            if (removed > w.prevExtractedCount) {
                w.prevExtractedCount = removed;
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_OPEN, 0.48F, 1.32F);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_POOF, 3);
            } else if (ss.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.CUT_SEAMS
                    && advanced && sample.primary() && step - w.lastLoopStep >= 26) {
                w.lastLoopStep = step;
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.GRINDSTONE_USE, 0.34F, 1.35F, 8L);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SPARK, 2);
            } else if (ss.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.EXTRACT_COMPONENTS
                    && advanced && sample.primary() && step - w.lastLoopStep >= 26) {
                w.lastLoopStep = step;
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.CHAIN_STEP, 0.38F, 1.15F + removed * 0.08F, 8L);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SPARK, 1);
            }
            return;
        }

        // 5. Gem Cutting (Align -> Grind with overheat hiss -> Polish)
        if (legacy instanceof com.otectus.immersiveapotheosis.minigame.CuttingState cs) {
            boolean inGrind = cs.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.GRIND_FACETS;
            if (inGrind && !w.prevAligned) {
                StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.LEVER_CLICK, 0.55F, 1.40F);
            }
            w.prevAligned = inGrind;

            int polishBits = 0;
            for (var f : cs.facets()) polishBits += Integer.bitCount(f.polishMask());
            boolean grinding = cs.progress() > w.lastProgress;
            w.lastProgress = cs.progress();
            boolean hotEdge = cs.heat()>.76 && w.previousHeat<=.76;
            w.previousHeat = cs.heat();
            if (polishBits > w.prevPolishBits) {
                w.prevPolishBits = polishBits;
                StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_STEP, 0.38F,
                        1.30F + Math.min(0.45F, polishBits * 0.015F), 6L);
                StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_END_ROD, 2);
            } else if (inGrind && grinding && sample.primary() && (hotEdge || step - w.lastLoopStep >= 28)) {
                w.lastLoopStep = step;
                if (hotEdge) {
                    StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH, 0.32F, 1.65F);
                    StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_SMOKE, 3);
                } else {
                    float pitch = 1.00F + (float) Math.min(0.8, cs.heat()) * 0.55F;
                    StationEffects.playLoopSound(pos, net.minecraft.sounds.SoundEvents.GRINDSTONE_USE, 0.42F, pitch, 8L);
                    StationEffects.emitTypedParticles(pos, toolWorld, StationEffects.PARTICLE_CRYSTAL, 2);
                }
            }
            return;
        }

        // 6. Socketing & Sigils (Position/Align -> Bend/Pull/Stamp Prongs)
        if (legacy instanceof com.otectus.immersiveapotheosis.minigame.SocketState sock) {
            var jaw = sock.prongs().get(sock.activeProng());
            boolean engaged = sock.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.BEND_PRONGS;
            if (w.lastProng >= 0 && (w.lastProng != jaw.index() || w.sim.finished())) {
                var sound = switch (w.start.op()) {
                    case WITHDRAW -> net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_HIT;
                    case UNNAME -> net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN;
                    case ADD -> net.minecraft.sounds.SoundEvents.ANVIL_HIT;
                    default -> net.minecraft.sounds.SoundEvents.LEVER_CLICK;
                };
                StationEffects.playMilestoneSound(pos, sound, .38F, 1.1F + jaw.index()*.04F);
                StationEffects.emitTypedParticles(pos,toolWorld,StationEffects.PARTICLE_SPARK,1);
            } else if (engaged && jaw.pressure() > w.previousPressure) {
                if (w.previousPressure == 0)
                    StationEffects.playLoopSound(pos,net.minecraft.sounds.SoundEvents.CHAIN_STEP,.25F,sock.withdraw()?.83F:1.15F,6L);
                if (w.previousPressure <= sock.pressureHigh() && jaw.pressure() > sock.pressureHigh())
                    StationEffects.playMilestoneSound(pos, net.minecraft.sounds.SoundEvents.GLASS_HIT,.34F,1.35F);
            }
            w.previousPressure = jaw.pressure();
            w.lastProng = engaged ? jaw.index() : -1;
        }
    }

    private static ClientSim createClientSim(StartS2C msg) {
        if (msg.variant() == StartS2C.VARIANT_SHORT_SEVER) {
            ShortSeverSimulation s = new ShortSeverSimulation(msg.assist(), msg.limit());
            return new ClientSim() {
                @Override public boolean finished() { return s.finished(); }
                @Override public int elapsedSteps() { return s.elapsedSteps(); }
                @Override public int stageWire() { return s.stage().ordinal(); }
                @Override public double progress() { return s.progress(); }
                @Override public double damage() { return 0.0; }
                @Override public void step(WorkInput input) { s.step(input); }
                @Override public WorkState legacyState() { return null; }
                @Override public Object customState() { return s; }
            };
        }
        ClientSimFactory custom = customSimFactory;
        if (custom != null) {
            ClientSim created = custom.create(msg);
            if (created != null) return created;
        }
        if (msg.kind() == StationKind.AUGMENTING) {
            GestureEngine eng = GestureEngine.forAugment(
                    new AugmentDefinition(msg.tier(), msg.gestureSeed(), msg.assist(), msg.op() == StationRecord.Op.REROLL));
            return new ClientSim() {
                @Override public boolean finished() { return eng.finished(); }
                @Override public int elapsedSteps() { return eng.elapsedSteps(); }
                @Override public int stageWire() { return eng.stage().ordinal(); }
                @Override public double progress() { return eng.progress(); }
                @Override public double damage() { return eng.damage(); }
                @Override public void step(WorkInput input) { eng.step(input); }
                @Override public WorkState legacyState() { return null; }
                private com.otectus.immersiveapotheosis.minigame.AugmentState snapshot;
                @Override public Object customState() {
                    if (snapshot == null || snapshot.elapsedSteps()!=eng.elapsedSteps()) snapshot=eng.augmentState();
                    return snapshot;
                }
            };
        }
        WorkDefinition def = new WorkDefinition(msg.kind().legacyStation, msg.tier(), msg.gestureSeed(), msg.assist());
        WorkSimulation sim = (msg.kind() == StationKind.SOCKETING && msg.op() == StationRecord.Op.WITHDRAW)
                ? WorkSimulation.createWithdrawal(def) : WorkSimulation.create(def);
        return new ClientSim() {
            @Override public boolean finished() { return sim.finished(); }
            @Override public int elapsedSteps() { return sim.elapsedSteps(); }
            @Override public int stageWire() { return legacyState().stage().ordinal(); }
            @Override public double progress() { return legacyState().progress(); }
            @Override public double damage() { return legacyState().damage(); }
            @Override public void step(WorkInput input) { sim.step(input); }
            private WorkState snapshot;
            @Override public WorkState legacyState() {
                if (snapshot == null || snapshot.elapsedSteps()!=sim.elapsedSteps()) snapshot=sim.state();
                return snapshot;
            }
            @Override public Object customState() { return null; }
        };
    }

    private StationClient() {}
}
