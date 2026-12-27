package com.otectus.immersiveapotheosis.session;

import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Objects;
import java.util.UUID;

/**
 * Tightly scoped server-thread transaction token authorizing ONLY our own synchronous
 * native menu adapter calls through native menu guards (§4.2). No blanket ThreadLocal bypass.
 */
public final class AdapterScope implements AutoCloseable {
    private static final ThreadLocal<Token> ACTIVE = new ThreadLocal<>();

    public record Token(Object adapterInstance, UUID playerId, ResourceKey<Level> dimension,
                        BlockPos pos, StationRecord.Op op) {
        public Token {
            Objects.requireNonNull(adapterInstance, "adapterInstance");
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(dimension, "dimension");
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(op, "op");
        }
    }

    private final Token previous;
    private boolean closed;

    private AdapterScope(Token token) {
        this.previous = ACTIVE.get();
        ACTIVE.set(token);
    }

    public static AdapterScope open(Object adapterInstance, UUID playerId, ResourceKey<Level> dimension,
                                    BlockPos pos, StationRecord.Op op) {
        return new AdapterScope(new Token(adapterInstance, playerId, dimension, pos, op));
    }

    public static boolean isAuthorized(UUID playerId, ResourceKey<Level> dimension, BlockPos pos, StationRecord.Op op) {
        Token t = ACTIVE.get();
        if (t == null) return false;
        return t.playerId().equals(playerId) && t.dimension().equals(dimension)
                && t.pos().equals(pos) && t.op() == op;
    }

    public static boolean isAuthorizedForHost(UUID playerId, ResourceKey<Level> dimension, BlockPos pos) {
        Token t = ACTIVE.get();
        if (t == null) return false;
        return t.playerId().equals(playerId) && t.dimension().equals(dimension) && t.pos().equals(pos);
    }

    /** True while executing Augmenting's server-side clickMenuButton at bind time so premature climax audio is deferred to finish(). */
    public static boolean isSuppressingBindSound() {
        Token t = ACTIVE.get();
        return t != null && (t.op() == StationRecord.Op.UPGRADE || t.op() == StationRecord.Op.REROLL);
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }
}
