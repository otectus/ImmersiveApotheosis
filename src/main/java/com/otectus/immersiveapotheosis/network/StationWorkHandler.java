package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.api.ImmersiveApotheosisAPI;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.AugmentDefinition;
import com.otectus.immersiveapotheosis.minigame.GestureEngine;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.minigame.WorkResult;
import com.otectus.immersiveapotheosis.minigame.WorkSimulation;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.InputSequence;
import com.otectus.immersiveapotheosis.session.Permissions;
import com.otectus.immersiveapotheosis.session.StationLifecycle;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.session.WorkClock;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.station.StationAdapter;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationIndex;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationProtection;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRouter;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import com.otectus.immersiveapotheosis.world.StationZone;
import dev.shadowsoffire.apotheosis.adventure.Adventure;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.GemItem;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Server-side protocol 3.3 handler: processes {@link StationIntentC2S}, {@link InputsC2S},
 * ticks active {@link WorkClock} simulations, and broadcasts redacted {@link StationViewS2C} / {@link OwnerViewS2C}.
 */
public final class StationWorkHandler implements StationController.SyncBridge {
    private static final StationWorkHandler INSTANCE = new StationWorkHandler();
    private static final AtomicLong VIEW_SEQUENCE = new AtomicLong(1L);

    /** Factory hook for custom simulations (e.g. Phase 3B AugmentSimulation via GestureEngine). */
    public interface WorkRunner {
        WorkClock clock();
        int stageWire();
        double progress();
        double damage();
        boolean finished();
        void step(WorkInput input);
        WorkResult result();
        int lastSentStage();
        void setLastSentStage(int stage);
        long lastAckTick();
        void setLastAckTick(long tick);
    }

    @FunctionalInterface
    public interface RunnerFactory {
        @Nullable WorkRunner create(StationKind kind, StationRecord.Op op, int tier, long seed,
                                    double assist, long startTick, int limit, int variant, int graceTicks);
    }

    @Nullable private static volatile RunnerFactory customRunnerFactory;

    public static void setCustomRunnerFactory(@Nullable RunnerFactory factory) {
        customRunnerFactory = factory;
    }

    public static void bootstrap() {
        StationController.setSyncBridge(INSTANCE);
        StationLifecycle.setWorkTicker(StationWorkHandler::tickWork);
    }

    // ------------------------------------------------------------------ C2S Intent handling

    public static void onIntent(ServerPlayer player, StationIntentC2S msg) {
        long nowMs = Util.getMillis();
        StationWire.RateLimiter limiter = msg.action() == StationIntentC2S.ACTION_RESYNC
                ? StationWire.RESYNC_LIMITER : StationWire.INTENT_LIMITER;
        if (!limiter.tryAcquire(player.getUUID(), nowMs)) return;

        if (!StationProtection.isAllowedActor(player)) return;
        ServerLevel level = player.serverLevel();
        StationWire.Header h = msg.header();
        if (!level.dimension().location().equals(h.host().dimension())) return;

        Optional<StationSession> sessionOpt = ClaimManager.byPlayer(player.getUUID());
        if (sessionOpt.isEmpty()) {
            // Allow resync for matching loaded host even without active claim.
            if (msg.action() == StationIntentC2S.ACTION_RESYNC && level.isLoaded(h.host().pos())) {
                StationHosts.resolveExisting(level, h.host().pos()).ifPresent(host ->
                        INSTANCE.sendViewToPlayer(player, host.level(), host.pos(), host.readRecord(), null));
            }
            return;
        }
        StationSession session = sessionOpt.get();
        if (!session.sessionId().equals(h.session())
                || !session.pos().equals(h.host().pos())
                || !session.incarnation().equals(h.host().incarnation())) {
            return;
        }

        // Sequence monotonicity: drop duplicates, resync on gap, advance once on expected seq.
        if (msg.seq() < session.nextIntentSeq()) return;
        if (msg.seq() > session.nextIntentSeq()) {
            resyncOwner(player, session);
            return;
        }
        session.consumeIntentSeq();

        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, session.pos());
        if (hostOpt.isEmpty()) {
            StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            return;
        }
        StationHost host = hostOpt.get();
        StationRecord record = host.readRecord();
        if (!record.incarnation().equals(session.incarnation())) {
            StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            return;
        }

        // Resync is allowed even across stale revision/epoch.
        if (msg.action() == StationIntentC2S.ACTION_RESYNC) {
            resyncOwner(player, session);
            return;
        }

        // Cancel is allowed during ARMING (free) or WORKING (post-bind interrupt) even on slight revision lag.
        if (msg.action() == StationIntentC2S.ACTION_CANCEL) {
            if (record.phase() == StationRecord.Phase.ARMING) {
                session.clearArming();
                StationController.interruptSession(player.getServer(), session, StationReason.OK);
            } else if (record.phase() == StationRecord.Phase.WORKING) {
                StationController.interruptSession(player.getServer(), session, StationReason.INTERRUPTED);
            } else {
                resyncOwner(player, session);
            }
            return;
        }

        // All other intents require exact epoch, revision, and physical reach.
        if (h.epoch() != StationController.ruleEpoch() || h.revision() != record.revision()) {
            resyncOwner(player, session);
            return;
        }
        StationReason adm = StationProtection.validateActorAndPos(player, level, host.pos(), Vec3.atCenterOf(host.pos()));
        if (adm != StationReason.OK) {
            INSTANCE.sendActionHint(player, adm);
            resyncOwner(player, session);
            return;
        }
        session.touch(level.getGameTime());

        switch (msg.action()) {
            case StationIntentC2S.ACTION_PREV -> adjustSelection(host, player, session, -1);
            case StationIntentC2S.ACTION_NEXT -> adjustSelection(host, player, session, 1);
            case StationIntentC2S.ACTION_SELECT_MARK -> selectVisibleEntry(host, player, session, msg.index());
            case StationIntentC2S.ACTION_CHANGE_MODE -> toggleMode(host, player, session, msg.index());
            case StationIntentC2S.ACTION_READY_ACK -> handleReadyAck(host, player, session, msg.quoteId());
            case StationIntentC2S.ACTION_CONFIRM_BIND -> handleConfirmBind(host, player, session, msg.quoteId());
            case StationIntentC2S.ACTION_NEXT_DETAIL_PAGE -> {
                session.setDetailPage((session.detailPage() + 1) % 16);
                resyncOwner(player, session);
            }
            case StationIntentC2S.ACTION_NEXT_STAGING_MARK -> cycleStagingMark(host, player, session, 1);
            case StationIntentC2S.ACTION_PREV_STAGING_MARK -> cycleStagingMark(host, player, session, -1);
            case StationIntentC2S.ACTION_USE_HIGHLIGHTED -> useHighlightedMark(host, player, session, msg.index() != 0);
            default -> resyncOwner(player, session);
        }
    }

    private static void adjustSelection(StationHost host, ServerPlayer player, StationSession session, int delta) {
        StationRecord rec = host.readRecord();
        if (rec.isLockedForWork() || rec.phase() == StationRecord.Phase.OUTPUT) {
            resyncOwner(player, session);
            return;
        }
        Quote q = session.currentQuote();
        int total = q != null ? Math.max(1, q.totalEntries()) : 3;
        StationRecord.Selection prev = rec.selection() != null ? rec.selection() : StationRecord.Selection.empty();
        int cur = prev.choice() == StationRecord.NO_SELECTED_ENTRY ? 0 : prev.choice();
        int nextIdx = Math.floorMod(cur + delta, total);
        int nextPage = host.kind() == StationKind.AUGMENTING ? nextIdx / 3 : Math.floorMod(prev.page() + delta, total);
        ResourceLocation affixId = host.kind() == StationKind.AUGMENTING ? resolveAugmentAffixId(rec, nextIdx) : prev.affix();
        StationRecord.Selection nextSel = new StationRecord.Selection(nextIdx, affixId, prev.mode(), prev.recipe(), nextPage);
        StationTransaction.execute(host, ctx -> {
            StationRecord updated = ctx.before().toBuilder()
                    .bumpRevision()
                    .selection(nextSel)
                    .phase(ctx.before().phase() == StationRecord.Phase.ARMING ? StationRecord.Phase.STAGED : ctx.before().phase())
                    .build();
            host.writeRecord(updated);
            return updated;
        });
        session.clearArming();
        StationRouter.refreshQuoteAndSync(host, player, host.readRecord());
    }

    private static void selectVisibleEntry(StationHost host, ServerPlayer player, StationSession session, int index) {
        StationRecord rec = host.readRecord();
        Quote q = session.currentQuote();
        if (q == null || index < 0 || index >= Math.max(1, q.totalEntries())) {
            resyncOwner(player, session);
            return;
        }
        StationRecord.Selection prev = rec.selection() != null ? rec.selection() : StationRecord.Selection.empty();
        int page = host.kind() == StationKind.AUGMENTING ? index / 3 : prev.page();
        ResourceLocation affixId = host.kind() == StationKind.AUGMENTING ? resolveAugmentAffixId(rec, index) : prev.affix();
        StationRecord.Selection nextSel = new StationRecord.Selection(index, affixId, prev.mode(), prev.recipe(), page);
        StationTransaction.execute(host, ctx -> {
            StationRecord updated = ctx.before().toBuilder()
                    .bumpRevision()
                    .selection(nextSel)
                    .phase(ctx.before().phase() == StationRecord.Phase.ARMING ? StationRecord.Phase.STAGED : ctx.before().phase())
                    .build();
            host.writeRecord(updated);
            return updated;
        });
        session.clearArming();
        StationRouter.refreshQuoteAndSync(host, player, host.readRecord());
    }

    @Nullable
    public static ResourceLocation resolveAugmentAffixId(StationRecord record, int index) {
        if (!ImmersiveApotheosis.adventureEnabled() || index < 0) return null;
        ItemStack target = record.findRole(StationRecord.Role.TARGET, 0)
                .map(StationRecord.RoleEntry::copyStack).orElse(ItemStack.EMPTY);
        if (target.isEmpty()) return null;
        var affixes = AugmentingMenu.computeItemAffixes(target);
        if (index >= affixes.size()) return null;
        return affixes.get(index).affix().getId();
    }

    private static void toggleMode(StationHost host, ServerPlayer player, StationSession session, int modeWire) {
        if (host.kind() != StationKind.AUGMENTING) {
            resyncOwner(player, session);
            return;
        }
        StationRecord.Mode mode = StationRecord.Mode.byWireId(modeWire);
        if (mode == null || mode == StationRecord.Mode.NONE) {
            resyncOwner(player, session);
            return;
        }
        StationRecord rec = host.readRecord();
        StationRecord.Selection prev = rec.selection() != null ? rec.selection() : StationRecord.Selection.empty();
        StationRecord.Selection nextSel = new StationRecord.Selection(prev.choice(), prev.affix(), mode, prev.recipe(), prev.page());
        StationTransaction.execute(host, ctx -> {
            StationRecord updated = ctx.before().toBuilder()
                    .bumpRevision()
                    .selection(nextSel)
                    .phase(ctx.before().phase() == StationRecord.Phase.ARMING ? StationRecord.Phase.STAGED : ctx.before().phase())
                    .build();
            host.writeRecord(updated);
            return updated;
        });
        session.clearArming();
        StationRouter.refreshQuoteAndSync(host, player, host.readRecord());
    }

    private static void handleReadyAck(StationHost host, ServerPlayer player, StationSession session, UUID quoteId) {
        StationRecord rec = host.readRecord();
        if (rec.phase() != StationRecord.Phase.ARMING || session.armingQuoteId() == null
                || !session.armingQuoteId().equals(quoteId) || session.armingAcked()) {
            resyncOwner(player, session);
            return;
        }
        long now = host.level().getGameTime();
        int countInTicks = ServerConfig.get(ServerConfig.COUNT_IN_TICKS);
        session.ackArming(now, countInTicks);
        if (session.currentQuote() != null) {
            INSTANCE.sendOwnerView(player, session, rec, session.currentQuote());
        }
    }

    /** Action 5: Final post-countdown confirmation press -> atomic BINDING -> WORKING (or instant bypass settlement). */
    private static void handleConfirmBind(StationHost host, ServerPlayer player, StationSession session, UUID quoteId) {
        StationRecord rec = host.readRecord();
        long now = host.level().getGameTime();
        if (rec.phase() != StationRecord.Phase.ARMING) {
            INSTANCE.sendActionHint(player, StationReason.STALE);
            resyncOwner(player, session);
            return;
        }
        if (!session.armingAcked()) {
            INSTANCE.sendActionHint(player, StationReason.RELEASE_FIRST);
            resyncOwner(player, session);
            return;
        }
        if (session.armingQuoteId() == null || !session.armingQuoteId().equals(quoteId)) {
            INSTANCE.sendActionHint(player, StationReason.CHANGED);
            StationController.interruptSession(player.getServer(), session, StationReason.CHANGED);
            return;
        }
        if (now + 1L < session.bindOpenTick()) {
            INSTANCE.sendActionHint(player, StationReason.EARLY);
            resyncOwner(player, session);
            return;
        }
        if (now > session.armingExpireTick()) {
            INSTANCE.sendActionHint(player, StationReason.LATE);
            StationController.interruptSession(player.getServer(), session, StationReason.LATE);
            return;
        }
        // Main hand must be empty at bind (§2.4).
        if (!player.getMainHandItem().isEmpty()) {
            INSTANCE.sendActionHint(player, StationReason.WRONG_HAND);
            resyncOwner(player, session);
            return;
        }

        StationAdapter adapter = StationController.adapter(host.kind());
        Quote expectedQuote = session.currentQuote();
        if (adapter == null || expectedQuote == null || !expectedQuote.quoteId().equals(quoteId)) {
            StationController.interruptSession(player.getServer(), session, StationReason.CHANGED);
            return;
        }

        // Snapshot a redacted cosmetic workpiece silhouette BEFORE bind removes BATCH/TARGET (zero secret outcome NBT).
        StationWire.VisibleRole workPreview = captureWorkPreview(host.kind(), rec);

        boolean bypass = Permissions.bypasses(player);
        UUID txId = UUID.randomUUID();
        long epoch = StationController.ruleEpoch();

        StationTransaction.Outcome<StationAdapter.BindResult> bindOutcome = StationTransaction.execute(host, ctx ->
                adapter.bind(ctx, player, expectedQuote, txId, bypass, epoch));

        if (!bindOutcome.committed() || bindOutcome.value() == null || !bindOutcome.value().ok()) {
            StationReason failReason = bindOutcome.value() != null ? bindOutcome.value().reason() : bindOutcome.reason();
            session.clearArming();
            StationRecord after = host.readRecord();
            if (!after.isQuarantined()) {
                StationTransaction.execute(host, ctx -> {
                    StationRecord disarmed = com.otectus.immersiveapotheosis.world.StationRecovery.disarmToStagedOrEmpty(host, ctx.before());
                    host.writeRecord(disarmed);
                    return disarmed;
                });
            }
            INSTANCE.sendActionHint(player, failReason);
            resyncOwner(player, session);
            return;
        }

        StationAdapter.BindResult bound = bindOutcome.value();
        session.clearArming();

        // Bypass: deliberate confirmation already happened; skip work gesture and settle immediately with native outcome (§4.1).
        if (bypass) {
            StationTransaction.Outcome<StationAdapter.SettleResult> settleOutcome = StationTransaction.execute(host, ctx ->
                    adapter.finish(ctx, player, WorkResult.of(85.0, true), bound.transientContext()));
            StationRecord after = host.readRecord();
            INSTANCE.broadcastView(host.level(), host.pos(), after, session);
            int[] spent = settleOutcome.value() != null ? settleOutcome.value().spentCounts() : bound.spentCounts();
            int disp = settleOutcome.committed() && !after.isQuarantined() ? ResolvedS2C.DISP_COMPLETED : ResolvedS2C.DISP_FAULT;
            INSTANCE.sendResolved(player, session, txId, after.revision(), disp, OutcomeBand.STABLE, 85.0,
                    settleOutcome.committed() ? StationReason.OK : StationReason.FAULT, spent);
            StationRouter.refreshQuoteAndSync(host, player, after);
            return;
        }

        // Start hands-on work on the next server tick.
        long startTick = now + 1L;
        long gestureSeed = player.getRandom().nextLong();
        double assist = ImmersiveApotheosisAPI.effectiveAssistance(player, host.kind());
        int limit = WorkDefinition.MAX_STEPS;
        int variant = bound.shortVariant() ? StartS2C.VARIANT_SHORT_SEVER : StartS2C.VARIANT_FULL;
        int graceTicks = ServerConfig.get(ServerConfig.SESSION_GRACE_SECONDS) * 20;

        WorkRunner runner = createRunner(host.kind(), expectedQuote.op(), bound.tier(), gestureSeed,
                assist, startTick, limit, variant, graceTicks);
        session.setActiveTx(txId, bound.transientContext(), runner);
        session.setWorkPreviewRole(workPreview);

        StationRecord working = host.readRecord();
        StationWire.Header header = headerFor(host, session, working);
        INSTANCE.broadcastView(host.level(), host.pos(), working, session);
        ModNetwork.sendTo(player, new StartS2C(header, txId, host.kind(), expectedQuote.op(),
                bound.tier(), gestureSeed, assist, startTick, limit, WorkDefinition.STEP_MS, variant));
    }

    private static void cycleStagingMark(StationHost host, ServerPlayer player, StationSession session, int delta) {
        StationRecord rec = host.readRecord();
        int page = rec.selection() != null ? rec.selection().page() : 0;
        int total = session.currentQuote() != null ? session.currentQuote().totalEntries() : 0;
        List<StationZone> interactive = StationLayout.zones(host.kind(), rec.phase(), page, total).stream()
                .filter(StationZone::interactive)
                .sorted(Comparator.comparingInt((StationZone z) -> z.role().wireId()).thenComparingInt(StationZone::index))
                .toList();
        if (interactive.isEmpty()) {
            session.setHighlight(255, 0);
            resyncOwner(player, session);
            return;
        }
        int curIdx = -1;
        for (int i = 0; i < interactive.size(); i++) {
            StationZone z = interactive.get(i);
            if (z.role().wireId() == session.highlightRole() && z.index() == session.highlightIndex()) {
                curIdx = i;
                break;
            }
        }
        int nextIdx = curIdx < 0 ? (delta >= 0 ? 0 : interactive.size() - 1) : Math.floorMod(curIdx + delta, interactive.size());
        StationZone chosen = interactive.get(nextIdx);
        session.setHighlight(chosen.role().wireId(), chosen.index());
        resyncOwner(player, session);
    }

    private static void useHighlightedMark(StationHost host, ServerPlayer player, StationSession session, boolean crouching) {
        StationRecord rec = host.readRecord();
        StationRecord.Role role = StationRecord.Role.byWireId(session.highlightRole());
        if (role == null) {
            resyncOwner(player, session);
            return;
        }
        int page = rec.selection() != null ? rec.selection().page() : 0;
        int total = session.currentQuote() != null ? session.currentQuote().totalEntries() : 0;
        Optional<StationZone> match = StationLayout.zones(host.kind(), rec.phase(), page, total).stream()
                .filter(z -> z.interactive() && z.role() == role && z.index() == session.highlightIndex())
                .findFirst();
        if (match.isEmpty()) {
            resyncOwner(player, session);
            return;
        }
        StationZone z = match.get();
        Vec3 center = StationRay.zoneWorldCenter(host.pos(), rec.facing(), z);
        if (!StationRay.verifyLineOfSight(player, host.pos(), center, StationProtection.effectiveReach(player))) {
            INSTANCE.sendActionHint(player, StationReason.BLOCKED);
            resyncOwner(player, session);
            return;
        }
        Direction face = z.verticalFrontRim() ? StationLayout.frontFace(rec.facing()) : Direction.UP;
        StationRouter.handleServerUse(host.level(), player, host.pos(), host.state(), host.kind(), face, center, crouching, true);
    }

    // ------------------------------------------------------------------ C2S Inputs handling

    public static void onInputs(ServerPlayer player, InputsC2S msg) {
        if (!StationWire.INPUT_LIMITER.tryAcquire(player.getUUID(), Util.getMillis())) return;
        if (!StationProtection.isAllowedActor(player)) return;

        Optional<StationSession> opt = ClaimManager.byPlayer(player.getUUID());
        if (opt.isEmpty()) return;
        StationSession session = opt.get();
        StationWire.Header h = msg.header();
        if (!session.sessionId().equals(h.session())
                || !session.pos().equals(h.host().pos())
                || !session.incarnation().equals(h.host().incarnation())
                || session.activeTxId() == null || !session.activeTxId().equals(msg.txId())) {
            return;
        }
        if (!(session.workRunner() instanceof WorkRunner runner)) return;

        ServerLevel level = player.serverLevel();
        if (!level.dimension().location().equals(h.host().dimension())) return;
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, session.pos());
        if (hostOpt.isEmpty()) {
            StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            return;
        }
        StationHost host = hostOpt.get();
        StationRecord record = host.readRecord();
        if (record.phase() != StationRecord.Phase.WORKING
                || record.revision() != h.revision()
                || h.epoch() != StationController.ruleEpoch()) {
            StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            return;
        }

        long now = level.getGameTime();
        InputSequence.Admission adm = runner.clock().receiveBatch(now, msg.firstStep(), msg.frames());
        if (adm == InputSequence.Admission.DUPLICATE) return;
        if (adm == InputSequence.Admission.GAP_OR_OVERLAP) {
            sendAck(player, host, session, record, runner, now);
            if (runner.clock().consecutiveMismatches() >= 3) {
                StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            }
            return;
        }
        if (adm == InputSequence.Admission.INVALID) {
            StationController.interruptSession(player.getServer(), session, StationReason.STALE);
            return;
        }
        session.touch(now);
        WorkInput last = msg.frames().get(msg.frames().size() - 1);
        session.updateToolPose(last.x(), last.y(), last.actions());
    }

    // ------------------------------------------------------------------ Server-tick work execution

    private static void tickWork(MinecraftServer server, ServerLevel level, ServerPlayer player, StationSession session) {
        if (!(session.workRunner() instanceof WorkRunner runner)) {
            StationController.interruptSession(server, session, StationReason.STALE);
            return;
        }
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, session.pos());
        if (hostOpt.isEmpty()) {
            StationController.interruptSession(server, session, StationReason.STALE);
            return;
        }
        StationHost host = hostOpt.get();
        StationRecord record = host.readRecord();
        if (record.phase() != StationRecord.Phase.WORKING || record.tx() == null) {
            StationController.interruptSession(server, session, StationReason.STALE);
            return;
        }

        long now = level.getGameTime();
        WorkClock.TickResult tick = runner.clock().advanceTick(now);
        if (tick.state() == WorkClock.TickState.TIMED_OUT) {
            StationController.interruptSession(server, session, StationReason.WORK_TIMEOUT);
            return;
        }
        if (tick.state() == WorkClock.TickState.STARVED_RESYNC) {
            session.updateToolPose(session.lastToolX(), session.lastToolY(), 0);
            sendAck(player, host, session, record, runner, now);
            return;
        }

        int prevStage = runner.stageWire();
        for (WorkInput frame : tick.framesToStep()) {
            runner.step(frame);
            if (runner.finished()) {
                completeWork(host, player, session, runner.result());
                return;
            }
        }

        int stage = runner.stageWire();
        if (stage != prevStage) {
            session.setLastFx(fxCueForStage(host.kind(), stage));
        }
        if (stage != runner.lastSentStage() || now - runner.lastAckTick() >= 5L) {
            sendAck(player, host, session, record, runner, now);
        }
        // Coalesce observer StationViewS2C updates to <= 5 Hz (every 4 ticks).
        if (now - session.lastBroadcastTick() >= 4L) {
            session.setLastBroadcastTick(now);
            INSTANCE.broadcastView(level, host.pos(), record, session);
            session.setLastFx(0);
        }
    }

    private static void completeWork(StationHost host, ServerPlayer player, StationSession session, WorkResult workResult) {
        UUID txId = session.activeTxId() != null ? session.activeTxId() : new UUID(0L, 0L);
        Object transientCtx = session.transientWorkContext();
        session.clearWork();

        StationAdapter adapter = StationController.adapter(host.kind());
        if (adapter == null) {
            StationController.interruptSession(player.getServer(), session, StationReason.DISABLED);
            return;
        }

        StationTransaction.Outcome<StationAdapter.SettleResult> outcome = StationTransaction.execute(host, ctx ->
                adapter.finish(ctx, player, workResult, transientCtx));
        StationRecord after = host.readRecord();
        INSTANCE.broadcastView(host.level(), host.pos(), after, session);

        int[] spent = outcome.value() != null ? outcome.value().spentCounts() : new int[4];
        OutcomeBand band = outcome.value() != null && outcome.value().band() != null ? outcome.value().band() : workResult.band();
        int disp = (!outcome.committed() || after.isQuarantined())
                ? ResolvedS2C.DISP_FAULT
                : (workResult.complete() ? ResolvedS2C.DISP_COMPLETED : ResolvedS2C.DISP_INTERRUPTED);
        StationReason reason = outcome.value() != null ? outcome.value().reason() : outcome.reason();
        INSTANCE.sendResolved(player, session, txId, after.revision(), disp, band, workResult.score(), reason, spent);

        if (after.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
            StationIndex.markEmpty(host.level().dimension(), host.pos());
            ClaimManager.detachAt(host.level().dimension(), host.pos(), StationReason.OK);
            INSTANCE.sendForget(host.level(), host.pos(), after, StationReason.OK);
        } else {
            StationRouter.refreshQuoteAndSync(host, player, after);
        }
    }

    private static void sendAck(ServerPlayer player, StationHost host, StationSession session,
                                StationRecord record, WorkRunner runner, long now) {
        int stage = runner.stageWire();
        runner.setLastSentStage(stage);
        runner.setLastAckTick(now);
        ModNetwork.sendTo(player, new WorkAckS2C(
                headerFor(host, session, record),
                session.activeTxId() != null ? session.activeTxId() : new UUID(0L, 0L),
                runner.clock().nextExpectedStep(),
                runner.clock().executedSteps(),
                stage,
                (int) Math.round(Math.max(0.0, Math.min(1.0, runner.progress())) * 1000.0),
                (int) Math.round(Math.max(0.0, Math.min(1.0, runner.damage())) * 1000.0),
                now
        ));
    }

    private static void resyncOwner(ServerPlayer player, StationSession session) {
        ServerLevel level = player.serverLevel();
        StationHosts.resolveExisting(level, session.pos()).ifPresent(host -> {
            StationRecord rec = host.readRecord();
            StationAdapter adapter = StationController.adapter(host.kind());
            Quote fresh = adapter != null
                    ? adapter.inspect(host, rec, player, StationController.ruleEpoch())
                    : Quote.unavailable(host.kind(), StationRecord.Op.REFORGE, StationReason.DISABLED, StationController.ruleEpoch());
            // During ARMING, preserve the armed quoteId as long as the setup fingerprint is unchanged!
            Quote q = fresh;
            if (rec.phase() == StationRecord.Phase.ARMING
                    && session.currentQuote() != null
                    && session.armingQuoteId() != null
                    && fresh.ready()
                    && fresh.fingerprint().equals(session.currentQuote().fingerprint())) {
                q = session.currentQuote();
            } else {
                session.setCurrentQuote(fresh);
            }
            INSTANCE.sendViewToPlayer(player, level, host.pos(), rec, session);
            INSTANCE.sendOwnerView(player, session, rec, q);
        });
    }

    @Nullable
    private static StationWire.VisibleRole captureWorkPreview(StationKind kind, StationRecord rec) {
        if (kind == StationKind.AUGMENTING || kind == StationKind.SIMPLE_REFORGING || kind == StationKind.REFORGING) {
            return rec.findRole(StationRecord.Role.TARGET, 0)
                    .map(e -> projectStack(StationRecord.Role.TARGET, 0, e.stack()))
                    .orElse(null);
        }
        if (kind == StationKind.SALVAGING) {
            List<StationRecord.RoleEntry> batch = rec.rolesOf(StationRecord.Role.BATCH);
            if (!batch.isEmpty()) {
                int page = rec.selection() != null ? Math.floorMod(rec.selection().page(), batch.size()) : 0;
                return projectStack(StationRecord.Role.BATCH, 0, batch.get(page).stack());
            }
        }
        return null;
    }

    private static int fxCueForStage(StationKind kind, int stageWire) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> stageWire == 9 ? 4 : (stageWire == 10 ? 5 : 1);
            case SALVAGING -> stageWire == 2 ? 6 : 5;
            case GEM_CUTTING -> stageWire == 6 ? 10 : (stageWire == 7 ? 11 : 9);
            case AUGMENTING -> stageWire == 14 ? 13 : 12;
            case SOCKETING -> stageWire == 4 ? 8 : 7;
        };
    }

    // ------------------------------------------------------------------ SyncBridge implementation

    @Override
    public void broadcastView(ServerLevel level, BlockPos pos, StationRecord record, @Nullable StationSession session) {
        StationViewS2C pkt = buildPublicView(level, pos, record, session);
        ModNetwork.sendToTrackingChunk(level, pos, pkt);
    }

    public void sendViewToPlayer(ServerPlayer player, ServerLevel level, BlockPos pos, StationRecord record, @Nullable StationSession session) {
        ModNetwork.sendTo(player, buildPublicView(level, pos, record, session));
    }

    private static StationViewS2C buildPublicView(ServerLevel level, BlockPos pos, StationRecord record, @Nullable StationSession session) {
        StationWire.HostRef ref = new StationWire.HostRef(level.dimension().location(), pos, record.incarnation());
        List<StationWire.VisibleRole> views = new ArrayList<>();
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);

        // Project custom roles (redacted: never raw NBT or Tx.Outcome!).
        for (StationRecord.RoleEntry e : record.roles()) {
            if (views.size() >= StationWire.MAX_VISIBLE_ROLES) break;
            if (e.stack().isEmpty()) continue;
            views.add(projectStack(e.role(), e.index(), e.stack()));
        }
        // Project native tile slots as public roles too.
        if (hostOpt.isPresent()) {
            StationHost host = hostOpt.get();
            for (int i = 0; i < host.nativeSlotCount() && views.size() < StationWire.MAX_VISIBLE_ROLES; i++) {
                ItemStack s = host.getNativeCopy(i);
                if (s.isEmpty()) continue;
                StationRecord.Role role = switch (host.kind()) {
                    case SIMPLE_REFORGING, REFORGING -> i == 0 ? StationRecord.Role.MATERIAL : StationRecord.Role.REBIRTH;
                    case SALVAGING -> StationRecord.Role.TRAY;
                    case AUGMENTING -> StationRecord.Role.ENHANCEMENT;
                    default -> StationRecord.Role.TRAY;
                };
                int idx = host.kind() == StationKind.SALVAGING ? i : 0;
                views.add(projectStack(role, idx, s));
            }
        }

        int stageWire = 0;
        int progressPermille = 0;
        int fx = 0;
        int toolX = 2048;
        int toolY = 2048;
        int pressed = 0;
        if (session != null && record.phase() == StationRecord.Phase.WORKING && session.workRunner() instanceof WorkRunner r) {
            stageWire = r.stageWire();
            progressPermille = (int) Math.round(Math.max(0.0, Math.min(1.0, r.progress())) * 1000.0);
            fx = session.lastFx();
            toolX = session.lastToolX();
            toolY = session.lastToolY();
            pressed = session.lastPressed();
            if (session.workPreviewRole() instanceof StationWire.VisibleRole preview && views.size() < StationWire.MAX_VISIBLE_ROLES) {
                boolean hasRole = views.stream().anyMatch(v -> v.role() == preview.role());
                if (!hasRole) views.add(preview);
            }
        }
        boolean busy = record.isLockedForWork() || record.phase() == StationRecord.Phase.ARMING
                || record.isQuarantined();

        return new StationViewS2C(ref, record.revision(), StationController.ruleEpoch(), record.kind(),
                record.facing(), record.phase(), busy, views, stageWire, progressPermille, fx,
                VIEW_SEQUENCE.getAndIncrement(), toolX, toolY, pressed);
    }

    /** Builds a redacted cosmetic item projection with zero raw NBT (§2.5). */
    public static StationWire.VisibleRole projectStack(StationRecord.Role role, int index, ItemStack stack) {
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (itemId == null) itemId = new ResourceLocation("minecraft", "air");
        int damagePermille = stack.isDamageableItem() && stack.getMaxDamage() > 0
                ? Math.max(0, Math.min(1000, (int) Math.round(stack.getDamageValue() * 1000.0 / stack.getMaxDamage())))
                : 0;
        boolean glint = stack.hasFoil();
        int model = StationWire.VisibleRole.MODEL_PLAIN;
        ResourceLocation gemId = null;
        ResourceLocation rarityId = null;

        if (ImmersiveApotheosis.adventureEnabled()) {
            if (stack.getItem() instanceof GemItem) {
                model = StationWire.VisibleRole.MODEL_GEM;
                GemInstance gi = GemInstance.unsocketed(stack);
                if (gi.gem().isBound()) gemId = gi.gem().getId();
                if (gi.rarity().isBound()) rarityId = gi.rarity().getId();
            } else {
                var matRarity = RarityRegistry.getMaterialRarity(stack.getItem());
                if (matRarity != null && matRarity.isBound()) {
                    model = StationWire.VisibleRole.MODEL_RARITY_CHIP;
                    rarityId = matRarity.getId();
                } else if (isSigil(stack)) {
                    model = StationWire.VisibleRole.MODEL_SIGIL;
                } else if (glint || AffixHelper.hasAffixes(stack)) {
                    model = StationWire.VisibleRole.MODEL_ENCHANTED;
                    var r = AffixHelper.getRarity(stack);
                    if (r != null && r.isBound()) rarityId = r.getId();
                }
            }
        } else if (glint) {
            model = StationWire.VisibleRole.MODEL_ENCHANTED;
        }
        return new StationWire.VisibleRole(role, index, itemId, stack.getCount(), model, damagePermille, glint, gemId, rarityId);
    }

    private static boolean isSigil(ItemStack stack) {
        return stack.is(Adventure.Items.SIGIL_OF_SOCKETING.get())
                || stack.is(Adventure.Items.SIGIL_OF_WITHDRAWAL.get())
                || stack.is(Adventure.Items.SIGIL_OF_REBIRTH.get())
                || stack.is(Adventure.Items.SIGIL_OF_ENHANCEMENT.get())
                || stack.is(Adventure.Items.SIGIL_OF_UNNAMING.get());
    }

    @Override
    public void sendOwnerView(ServerPlayer player, StationSession session, StationRecord record, Quote quote) {
        StationWire.Header header = new StationWire.Header(
                new StationWire.HostRef(session.dimension().location(), session.pos(), record.incarnation()),
                session.sessionId(), record.revision(), StationController.ruleEpoch());
        long untilTick = record.phase() == StationRecord.Phase.ARMING ? session.bindOpenTick() : record.ownerUntil();
        List<Quote.Entry> pageEntries = paginateDetails(quote.entries(), session.detailPage());
        ModNetwork.sendTo(player, new OwnerViewS2C(
                header, session.nextIntentSeq(), record.phase(), quote.op(), quote.quoteId(),
                quote.page(), quote.totalEntries(), quote.selectedIndex(), quote.mode(), quote.reason(),
                untilTick, session.highlightRole(), session.highlightIndex(), pageEntries));
    }

    private static List<Quote.Entry> paginateDetails(List<Quote.Entry> entries, int detailPage) {
        if (entries.isEmpty()) return List.of();
        List<Quote.Entry> out = new ArrayList<>(Math.min(StationWire.MAX_QUOTE_ENTRIES, entries.size()));
        for (int i = 0; i < entries.size() && out.size() < StationWire.MAX_QUOTE_ENTRIES; i++) {
            Quote.Entry e = entries.get(i);
            List<Quote.Detail> det = e.details();
            if (det.size() > StationWire.MAX_ENTRY_DETAILS) {
                int pages = (det.size() + StationWire.MAX_ENTRY_DETAILS - 1) / StationWire.MAX_ENTRY_DETAILS;
                int p = Math.floorMod(detailPage, pages);
                int from = p * StationWire.MAX_ENTRY_DETAILS;
                int to = Math.min(det.size(), from + StationWire.MAX_ENTRY_DETAILS);
                det = det.subList(from, to);
            }
            out.add(new Quote.Entry(e.index(), e.key(), e.rarity(), e.matCost(), e.sigilCost(), e.dustCost(),
                    e.requiredLevel(), e.pointsCost(), e.available(), e.sockets(), e.alternatives(),
                    e.minYield(), e.maxYield(), det));
        }
        return out;
    }

    @Override
    public void sendResolved(ServerPlayer player, StationSession session, UUID txId, long revision,
                             int disposition, @Nullable OutcomeBand band, double score, StationReason reason, int[] spentCounts) {
        StationWire.HostRef ref = new StationWire.HostRef(session.dimension().location(), session.pos(), session.incarnation());
        int scoreH = (int) Math.round(Math.max(0.0, Math.min(100.0, score)) * 100.0);
        ModNetwork.sendTo(player, new ResolvedS2C(ref, session.sessionId(), txId, revision,
                disposition, band, scoreH, reason, spentCounts));
    }

    @Override
    public void sendForget(ServerLevel level, BlockPos pos, StationRecord record, StationReason reason) {
        StationWire.HostRef ref = new StationWire.HostRef(level.dimension().location(), pos, record.incarnation());
        ModNetwork.sendToTrackingChunk(level, pos, new ForgetS2C(ref, record.revision(), reason));
    }

    @Override
    public void sendActionHint(ServerPlayer player, StationReason reason) {
        player.displayClientMessage(Component.translatable(reason.translationKey()), true);
    }

    @Override
    public void sendRules(ServerPlayer player) {
        ModNetwork.sendTo(player, RulesS2C.forPlayer(player));
    }

    @Override
    public void sendRulesAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendRules(player);
        }
    }

    private static StationWire.Header headerFor(StationHost host, StationSession session, StationRecord record) {
        return new StationWire.Header(
                new StationWire.HostRef(host.level().dimension().location(), host.pos(), record.incarnation()),
                session.sessionId(), record.revision(), StationController.ruleEpoch());
    }

    // ------------------------------------------------------------------ Runner construction

    public static WorkRunner createRunner(StationKind kind, StationRecord.Op op, int tier, long seed,
                                          double assist, long startTick, int limit, int variant, int graceTicks) {
        WorkClock clock = new WorkClock(startTick, limit, graceTicks);
        if (variant == StartS2C.VARIANT_SHORT_SEVER) {
            ShortSeverSimulation sever = new ShortSeverSimulation(assist, limit);
            return new ShortSeverRunner(clock, sever);
        }
        RunnerFactory custom = customRunnerFactory;
        if (custom != null) {
            WorkRunner created = custom.create(kind, op, tier, seed, assist, startTick, limit, variant, graceTicks);
            if (created != null) return created;
        }
        if (kind == StationKind.AUGMENTING) {
            GestureEngine engine = GestureEngine.forAugment(
                    new AugmentDefinition(tier, seed, assist, op == StationRecord.Op.REROLL));
            return new GestureEngineRunner(clock, engine);
        }
        if (kind == StationKind.SOCKETING && op == StationRecord.Op.WITHDRAW) {
            WorkSimulation sim = WorkSimulation.createWithdrawal(new WorkDefinition(kind.legacyStation, tier, seed, assist));
            return new LegacyWorkRunner(clock, sim);
        }
        if (kind.legacyStation != null) {
            WorkSimulation sim = WorkSimulation.create(new WorkDefinition(kind.legacyStation, tier, seed, assist));
            return new LegacyWorkRunner(clock, sim);
        }
        throw new IllegalStateException("No work simulation factory registered for " + kind + "/" + op);
    }

    private static final class GestureEngineRunner implements WorkRunner {
        private final WorkClock clock;
        private final GestureEngine engine;
        private int lastStage = -1;
        private long lastAckTick;

        GestureEngineRunner(WorkClock clock, GestureEngine engine) {
            this.clock = clock;
            this.engine = engine;
        }
        @Override public WorkClock clock() { return clock; }
        @Override public int stageWire() { return engine.stage().ordinal(); }
        @Override public double progress() { return engine.progress(); }
        @Override public double damage() { return engine.damage(); }
        @Override public boolean finished() { return engine.finished(); }
        @Override public void step(WorkInput input) { engine.step(input); }
        @Override public WorkResult result() { return engine.result(); }
        @Override public int lastSentStage() { return lastStage; }
        @Override public void setLastSentStage(int stage) { this.lastStage = stage; }
        @Override public long lastAckTick() { return lastAckTick; }
        @Override public void setLastAckTick(long tick) { this.lastAckTick = tick; }
    }

    private static final class LegacyWorkRunner implements WorkRunner {
        private final WorkClock clock;
        private final WorkSimulation sim;
        private int lastStage = -1;
        private long lastAckTick;

        LegacyWorkRunner(WorkClock clock, WorkSimulation sim) {
            this.clock = clock;
            this.sim = sim;
        }
        @Override public WorkClock clock() { return clock; }
        @Override public int stageWire() { return sim.state().stage().ordinal(); }
        @Override public double progress() { return sim.state().progress(); }
        @Override public double damage() { return sim.state().damage(); }
        @Override public boolean finished() { return sim.finished(); }
        @Override public void step(WorkInput input) { sim.step(input); }
        @Override public WorkResult result() { return sim.result(); }
        @Override public int lastSentStage() { return lastStage; }
        @Override public void setLastSentStage(int stage) { this.lastStage = stage; }
        @Override public long lastAckTick() { return lastAckTick; }
        @Override public void setLastAckTick(long tick) { this.lastAckTick = tick; }
    }

    private static final class ShortSeverRunner implements WorkRunner {
        private final WorkClock clock;
        private final ShortSeverSimulation sim;
        private int lastStage = -1;
        private long lastAckTick;

        ShortSeverRunner(WorkClock clock, ShortSeverSimulation sim) {
            this.clock = clock;
            this.sim = sim;
        }
        @Override public WorkClock clock() { return clock; }
        @Override public int stageWire() { return sim.stage().ordinal(); }
        @Override public double progress() { return sim.progress(); }
        @Override public double damage() { return 0.0; }
        @Override public boolean finished() { return sim.finished(); }
        @Override public void step(WorkInput input) { sim.step(input); }
        @Override public WorkResult result() { return sim.result(); }
        @Override public int lastSentStage() { return lastStage; }
        @Override public void setLastSentStage(int stage) { this.lastStage = stage; }
        @Override public long lastAckTick() { return lastAckTick; }
        @Override public void setLastAckTick(long tick) { this.lastAckTick = tick; }
    }

    private StationWorkHandler() {}
}
