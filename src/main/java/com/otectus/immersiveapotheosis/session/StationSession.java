package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Active server-side station claim/work session bound to one player UUID and one physical host incarnation.
 */
public final class StationSession {
    private final UUID sessionId;
    private final UUID playerId;
    private final ResourceKey<Level> dimension;
    private final BlockPos pos;
    private final UUID incarnation;
    private final StationKind kind;

    private long lastActivityTick;
    private int nextIntentSeq;
    private int highlightRole = 255;
    private int highlightIndex = 0;
    private int detailPage = 0;

    @Nullable private Quote currentQuote;
    // Arming state
    private boolean armingAcked;
    private long armingStartTick;
    private long bindOpenTick;
    private long armingExpireTick;
    @Nullable private UUID armingQuoteId;

    // Active work state
    @Nullable private UUID activeTxId;
    @Nullable private Object transientWorkContext;
    @Nullable private Object workRunner; // Populated by Phase 1D WorkClock / GestureEngine
    @Nullable private Object workPreviewRole; // Redacted StationWire.VisibleRole for Salvaging/Augmenting during WORKING
    private int lastToolX = 2048;
    private int lastToolY = 2048;
    private int lastPressed = 0;
    private long lastBroadcastTick = 0;
    private int lastFx = 0;

    public StationSession(UUID playerId, ResourceKey<Level> dimension, BlockPos pos, UUID incarnation,
                          StationKind kind, long gameTime) {
        this.sessionId = UUID.randomUUID();
        this.playerId = playerId;
        this.dimension = dimension;
        this.pos = pos.immutable();
        this.incarnation = incarnation;
        this.kind = kind;
        this.lastActivityTick = gameTime;
    }

    public UUID sessionId() { return sessionId; }
    public UUID playerId() { return playerId; }
    public ResourceKey<Level> dimension() { return dimension; }
    public BlockPos pos() { return pos; }
    public UUID incarnation() { return incarnation; }
    public StationKind kind() { return kind; }

    public long lastActivityTick() { return lastActivityTick; }
    public void touch(long gameTime) { this.lastActivityTick = gameTime; }

    public int nextIntentSeq() { return nextIntentSeq; }
    public int consumeIntentSeq() { return nextIntentSeq++; }

    public int highlightRole() { return highlightRole; }
    public int highlightIndex() { return highlightIndex; }
    public void setHighlight(int role, int index) {
        this.highlightRole = role;
        this.highlightIndex = index;
    }

    public int detailPage() { return detailPage; }
    public void setDetailPage(int page) { this.detailPage = Math.max(0, page); }

    @Nullable public Quote currentQuote() { return currentQuote; }
    public void setCurrentQuote(@Nullable Quote quote) { this.currentQuote = quote; }

    public boolean armingAcked() { return armingAcked; }
    public long armingStartTick() { return armingStartTick; }
    public long bindOpenTick() { return bindOpenTick; }
    public long armingExpireTick() { return armingExpireTick; }
    @Nullable public UUID armingQuoteId() { return armingQuoteId; }

    public void beginArming(UUID quoteId, long nowTick, int countInTicks) {
        this.armingQuoteId = quoteId;
        this.armingAcked = false;
        this.armingStartTick = nowTick;
        this.bindOpenTick = nowTick + Math.max(0, countInTicks);
        this.armingExpireTick = nowTick + 100L; // Must receive ack within 100 ticks
    }

    public void ackArming(long nowTick, int countInTicks) {
        this.armingAcked = true;
        this.bindOpenTick = nowTick + Math.max(0, countInTicks);
        this.armingExpireTick = this.bindOpenTick + 100L; // Confirm within 100 ticks after bindOpenTick
    }

    public void clearArming() {
        this.armingQuoteId = null;
        this.armingAcked = false;
        this.armingStartTick = 0L;
        this.bindOpenTick = 0L;
        this.armingExpireTick = 0L;
    }

    @Nullable public UUID activeTxId() { return activeTxId; }
    public void setActiveTx(@Nullable UUID txId, @Nullable Object transientCtx, @Nullable Object runner) {
        this.activeTxId = txId;
        this.transientWorkContext = transientCtx;
        this.workRunner = runner;
    }

    @Nullable public Object transientWorkContext() { return transientWorkContext; }
    @Nullable public Object workRunner() { return workRunner; }
    @Nullable public Object workPreviewRole() { return workPreviewRole; }
    public void setWorkPreviewRole(@Nullable Object role) { this.workPreviewRole = role; }

    public void clearWork() {
        this.activeTxId = null;
        this.transientWorkContext = null;
        this.workRunner = null;
        this.workPreviewRole = null;
        this.lastPressed = 0;
        this.lastFx = 0;
    }

    public int lastToolX() { return lastToolX; }
    public int lastToolY() { return lastToolY; }
    public int lastPressed() { return lastPressed; }
    public void updateToolPose(int x, int y, int pressed) {
        this.lastToolX = x;
        this.lastToolY = y;
        this.lastPressed = pressed;
    }

    public long lastBroadcastTick() { return lastBroadcastTick; }
    public void setLastBroadcastTick(long tick) { this.lastBroadcastTick = tick; }

    public int lastFx() { return lastFx; }
    public void setLastFx(int fx) { this.lastFx = fx; }
}
