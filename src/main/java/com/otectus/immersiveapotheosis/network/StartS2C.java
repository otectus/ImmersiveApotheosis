package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * ID 4 S->C: Authoritative work descriptor sent strictly AFTER binding (§2.5).
 * Gesture seed is independent of Apotheosis loot seeds.
 */
public record StartS2C(
        StationWire.Header header,
        UUID txId,
        StationKind kind,
        StationRecord.Op op,
        int tier,
        long gestureSeed,
        double assist,
        long startTick,
        int limit,
        int stepMs,
        int variant
) implements CustomPacketPayload {
    public static final Type<StartS2C> TYPE = new Type<>(ImmersiveApotheosis.id("start"));
    public static final StreamCodec<FriendlyByteBuf, StartS2C> STREAM_CODEC =
            StreamCodec.ofMember(StartS2C::encode, StartS2C::decode);

    public static final int VARIANT_FULL = 0;
    public static final int VARIANT_SHORT_SEVER = 1;

    public StartS2C {
        if (tier < 0 || tier > 5) throw new IllegalArgumentException("tier must be 0..5");
        if (!Double.isFinite(assist) || assist < 0.5 || assist > 2.0) {
            throw new IllegalArgumentException("assist must be 0.5..2.0");
        }
        if (limit < 1 || limit > WorkDefinition.MAX_STEPS) throw new IllegalArgumentException("limit out of bounds");
        if (stepMs != WorkDefinition.STEP_MS) throw new IllegalArgumentException("stepMs must be 20");
        if (variant != VARIANT_FULL && variant != VARIANT_SHORT_SEVER) {
            throw new IllegalArgumentException("unknown variant: " + variant);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHeader(buf, header);
        buf.writeUUID(txId);
        buf.writeByte(kind.wireId);
        buf.writeByte(op.wireId());
        buf.writeByte(tier);
        buf.writeLong(gestureSeed);
        buf.writeDouble(assist);
        StationWire.writeNonNegativeLong(buf, startTick);
        StationWire.writeBoundedVarInt(buf, limit, WorkDefinition.MAX_STEPS);
        buf.writeByte(stepMs);
        buf.writeByte(variant);
    }

    public static StartS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.Header h = StationWire.readHeader(buf);
        UUID txId = buf.readUUID();
        StationKind kind = StationKind.byWireId(buf.readUnsignedByte());
        if (kind == null) throw new DecoderException("Unknown StationKind");
        StationRecord.Op op = StationRecord.Op.byWireId(buf.readUnsignedByte());
        if (op == null) throw new DecoderException("Unknown Op");
        int tier = buf.readUnsignedByte();
        if (tier > 5) throw new DecoderException("tier > 5: " + tier);
        long seed = buf.readLong();
        double assist = buf.readDouble();
        if (!Double.isFinite(assist) || assist < 0.5 || assist > 2.0) {
            throw new DecoderException("Invalid assist: " + assist);
        }
        long startTick = StationWire.readNonNegativeLong(buf);
        int limit = StationWire.readBoundedVarInt(buf, WorkDefinition.MAX_STEPS);
        if (limit < 1) throw new DecoderException("limit < 1");
        int stepMs = buf.readUnsignedByte();
        if (stepMs != WorkDefinition.STEP_MS) throw new DecoderException("Invalid stepMs: " + stepMs);
        int variant = buf.readUnsignedByte();
        if (variant != VARIANT_FULL && variant != VARIANT_SHORT_SEVER) {
            throw new DecoderException("Invalid variant: " + variant);
        }
        StationWire.ensureFullyRead(buf);
        return new StartS2C(h, txId, kind, op, tier, seed, assist, startTick, limit, stepMs, variant);
    }
}
