package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.world.StationRecord;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded wire grammar primitives and per-connection rate limiters for protocol 3.3 (§2.5).
 * C2S <= 512 bytes, S2C <= 16 KiB, strict end-of-buffer validation, no arbitrary NBT or client-authored text.
 */
public final class StationWire {
    public static final int MAX_C2S_BYTES = 512;
    public static final int MAX_S2C_BYTES = 16 * 1024;
    public static final int MAX_RL_CHARS = 128;
    public static final int MAX_ORDINARY_VARINT = 1_000_000;
    public static final int MAX_VISIBLE_ROLES = 24;
    public static final int MAX_QUOTE_ENTRIES = 3;
    public static final int MAX_ENTRY_DETAILS = 8;

    /** K = dimension:rl, pos, incarnation:id */
    public record HostRef(ResourceLocation dimension, BlockPos pos, UUID incarnation) {
        public HostRef {
            Objects.requireNonNull(dimension, "dimension");
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(incarnation, "incarnation");
        }
    }

    /** H = K, session:id, revision:q, epoch:q */
    public record Header(HostRef host, UUID session, long revision, long epoch) {
        public Header {
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(session, "session");
            if (revision < 0 || epoch < 0) throw new IllegalArgumentException("negative revision/epoch");
        }
    }

    /** V = role:b, index:b, item:rl, count:v, model:b, damagePermille:v, glint:bool, gem?:rl, rarity?:rl */
    public record VisibleRole(
            StationRecord.Role role,
            int index,
            ResourceLocation item,
            int count,
            int model,
            int damagePermille,
            boolean glint,
            @Nullable ResourceLocation gem,
            @Nullable ResourceLocation rarity
    ) {
        public static final int MODEL_PLAIN = 0;
        public static final int MODEL_ENCHANTED = 1;
        public static final int MODEL_GEM = 2;
        public static final int MODEL_RARITY_CHIP = 3;
        public static final int MODEL_SIGIL = 4;

        public VisibleRole {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(item, "item");
            if (index < 0 || index > 255) throw new IllegalArgumentException("index out of byte range");
            if (count < 0 || count > MAX_ORDINARY_VARINT) throw new IllegalArgumentException("count out of range");
            if (model < 0 || model > 4) throw new IllegalArgumentException("model out of range");
            if (damagePermille < 0 || damagePermille > 1000) throw new IllegalArgumentException("damagePermille out of range");
        }
    }

    public static void checkC2SSize(FriendlyByteBuf buf) {
        if (buf.readableBytes() > MAX_C2S_BYTES) {
            throw new DecoderException("C2S packet exceeds " + MAX_C2S_BYTES + " bytes: " + buf.readableBytes());
        }
    }

    public static void checkS2CSize(FriendlyByteBuf buf) {
        if (buf.readableBytes() > MAX_S2C_BYTES) {
            throw new DecoderException("S2C packet exceeds " + MAX_S2C_BYTES + " bytes: " + buf.readableBytes());
        }
    }

    public static void ensureFullyRead(FriendlyByteBuf buf) {
        if (buf.readableBytes() != 0) {
            throw new DecoderException("Trailing bytes in packet: " + buf.readableBytes());
        }
    }

    public static void writeBoundedVarInt(FriendlyByteBuf buf, int value, int max) {
        if (value < 0 || value > max) {
            throw new IllegalArgumentException("VarInt out of bounds [0.." + max + "]: " + value);
        }
        buf.writeVarInt(value);
    }

    public static int readBoundedVarInt(FriendlyByteBuf buf, int max) {
        int v = buf.readVarInt();
        if (v < 0 || v > max) {
            throw new DecoderException("VarInt out of bounds [0.." + max + "]: " + v);
        }
        return v;
    }

    public static void writeNonNegativeLong(FriendlyByteBuf buf, long value) {
        if (value < 0L) throw new IllegalArgumentException("Negative counter long: " + value);
        buf.writeLong(value);
    }

    public static long readNonNegativeLong(FriendlyByteBuf buf) {
        long v = buf.readLong();
        if (v < 0L) throw new DecoderException("Negative counter long: " + v);
        return v;
    }

    public static void writeBoundedRL(FriendlyByteBuf buf, ResourceLocation rl) {
        String s = rl.toString();
        if (s.length() > MAX_RL_CHARS) {
            throw new IllegalArgumentException("ResourceLocation exceeds " + MAX_RL_CHARS + " chars: " + s);
        }
        buf.writeUtf(s, MAX_RL_CHARS);
    }

    public static ResourceLocation readBoundedRL(FriendlyByteBuf buf) {
        String s = buf.readUtf(MAX_RL_CHARS);
        ResourceLocation rl = ResourceLocation.tryParse(s);
        if (rl == null) throw new DecoderException("Invalid ResourceLocation: " + s);
        return rl;
    }

    public static void writeOptionalRL(FriendlyByteBuf buf, @Nullable ResourceLocation rl) {
        buf.writeBoolean(rl != null);
        if (rl != null) writeBoundedRL(buf, rl);
    }

    @Nullable
    public static ResourceLocation readOptionalRL(FriendlyByteBuf buf) {
        return buf.readBoolean() ? readBoundedRL(buf) : null;
    }

    public static void writeHost(FriendlyByteBuf buf, HostRef k) {
        writeBoundedRL(buf, k.dimension());
        buf.writeBlockPos(k.pos());
        buf.writeUUID(k.incarnation());
    }

    public static HostRef readHost(FriendlyByteBuf buf) {
        ResourceLocation dim = readBoundedRL(buf);
        BlockPos pos = buf.readBlockPos();
        UUID inc = buf.readUUID();
        return new HostRef(dim, pos, inc);
    }

    public static void writeHeader(FriendlyByteBuf buf, Header h) {
        writeHost(buf, h.host());
        buf.writeUUID(h.session());
        writeNonNegativeLong(buf, h.revision());
        writeNonNegativeLong(buf, h.epoch());
    }

    public static Header readHeader(FriendlyByteBuf buf) {
        HostRef host = readHost(buf);
        UUID session = buf.readUUID();
        long rev = readNonNegativeLong(buf);
        long epoch = readNonNegativeLong(buf);
        return new Header(host, session, rev, epoch);
    }

    public static void writeVisibleRole(FriendlyByteBuf buf, VisibleRole v) {
        buf.writeByte(v.role().wireId());
        buf.writeByte(v.index());
        writeBoundedRL(buf, v.item());
        writeBoundedVarInt(buf, v.count(), MAX_ORDINARY_VARINT);
        buf.writeByte(v.model());
        writeBoundedVarInt(buf, v.damagePermille(), 1000);
        buf.writeBoolean(v.glint());
        writeOptionalRL(buf, v.gem());
        writeOptionalRL(buf, v.rarity());
    }

    public static VisibleRole readVisibleRole(FriendlyByteBuf buf) {
        int roleId = buf.readUnsignedByte();
        StationRecord.Role role = StationRecord.Role.byWireId(roleId);
        if (role == null) throw new DecoderException("Unknown role wireId: " + roleId);
        int index = buf.readUnsignedByte();
        ResourceLocation item = readBoundedRL(buf);
        int count = readBoundedVarInt(buf, MAX_ORDINARY_VARINT);
        int model = buf.readUnsignedByte();
        if (model > 4) throw new DecoderException("Unknown model variant: " + model);
        int dmg = readBoundedVarInt(buf, 1000);
        boolean glint = buf.readBoolean();
        ResourceLocation gem = readOptionalRL(buf);
        ResourceLocation rarity = readOptionalRL(buf);
        return new VisibleRole(role, index, item, count, model, dmg, glint, gem, rarity);
    }

    // ------------------------------------------------------------------ token-bucket rate limiters (§2.5)

    public static final class RateLimiter {
        private final double refillPerMs;
        private final double maxBurst;
        private final Map<UUID, Bucket> buckets = new ConcurrentHashMap<>();

        private static final class Bucket {
            double tokens;
            long lastMs;
            Bucket(double tokens, long lastMs) { this.tokens = tokens; this.lastMs = lastMs; }
        }

        public RateLimiter(double perSecond, int burst) {
            this.refillPerMs = perSecond / 1000.0;
            this.maxBurst = burst;
        }

        public boolean tryAcquire(UUID playerId, long nowMs) {
            Bucket b = buckets.computeIfAbsent(playerId, k -> new Bucket(maxBurst, nowMs));
            synchronized (b) {
                long dt = Math.max(0L, nowMs - b.lastMs);
                b.tokens = Math.min(maxBurst, b.tokens + dt * refillPerMs);
                b.lastMs = nowMs;
                if (b.tokens >= 1.0) {
                    b.tokens -= 1.0;
                    return true;
                }
                return false;
            }
        }

        public void remove(UUID playerId) { buckets.remove(playerId); }
        public void clear() { buckets.clear(); }
    }

    public static final RateLimiter INTENT_LIMITER = new RateLimiter(12.0, 6);
    public static final RateLimiter INPUT_LIMITER = new RateLimiter(24.0, 8);
    public static final RateLimiter RESYNC_LIMITER = new RateLimiter(2.0, 2);

    public static void clearRateLimiters() {
        INTENT_LIMITER.clear();
        INPUT_LIMITER.clear();
        RESYNC_LIMITER.clear();
    }

    private StationWire() {}
}
