package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.station.StationReason;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * ID 7 S->C: Terminal station outcome / verdict (§2.5).
 * Dispositions: 0 cancelled, 1 completed, 2 interrupted, 3 rejected, 4 fault.
 * Band 255 = none. counts[4] = material, sigil, dust, XP actually spent.
 */
public record ResolvedS2C(
        StationWire.HostRef host,
        UUID session,
        UUID txId,
        long revision,
        int disposition,
        @Nullable OutcomeBand band,
        int scoreHundredths,
        StationReason reason,
        int[] spentCounts
) implements CustomPacketPayload {
    public static final Type<ResolvedS2C> TYPE = new Type<>(ImmersiveApotheosis.id("resolved"));
    public static final StreamCodec<FriendlyByteBuf, ResolvedS2C> STREAM_CODEC =
            StreamCodec.ofMember(ResolvedS2C::encode, ResolvedS2C::decode);

    public static final int DISP_CANCELLED = 0;
    public static final int DISP_COMPLETED = 1;
    public static final int DISP_INTERRUPTED = 2;
    public static final int DISP_REJECTED = 3;
    public static final int DISP_FAULT = 4;

    public ResolvedS2C {
        if (disposition < 0 || disposition > 4) throw new IllegalArgumentException("Invalid disposition: " + disposition);
        if (scoreHundredths < 0 || scoreHundredths > 10_000) throw new IllegalArgumentException("Invalid scoreHundredths");
        spentCounts = spentCounts == null || spentCounts.length != 4 ? new int[4] : spentCounts.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public double score() { return scoreHundredths / 100.0; }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHost(buf, host);
        buf.writeUUID(session);
        buf.writeUUID(txId);
        StationWire.writeNonNegativeLong(buf, revision);
        buf.writeByte(disposition);
        buf.writeByte(band == null ? 255 : band.ordinal());
        StationWire.writeBoundedVarInt(buf, scoreHundredths, 10_000);
        buf.writeByte(reason.wireId());
        for (int i = 0; i < 4; i++) {
            StationWire.writeBoundedVarInt(buf, Math.max(0, spentCounts[i]), StationWire.MAX_ORDINARY_VARINT);
        }
    }

    public static ResolvedS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.HostRef host = StationWire.readHost(buf);
        UUID session = buf.readUUID();
        UUID txId = buf.readUUID();
        long rev = StationWire.readNonNegativeLong(buf);
        int disp = buf.readUnsignedByte();
        if (disp > 4) throw new DecoderException("Invalid disposition: " + disp);
        int bandByte = buf.readUnsignedByte();
        OutcomeBand band;
        if (bandByte == 255) {
            band = null;
        } else if (bandByte < OutcomeBand.values().length) {
            band = OutcomeBand.values()[bandByte];
        } else {
            throw new DecoderException("Unknown OutcomeBand: " + bandByte);
        }
        int scoreH = StationWire.readBoundedVarInt(buf, 10_000);
        StationReason reason = StationReason.byWireId(buf.readUnsignedByte());
        if (reason == null) throw new DecoderException("Unknown StationReason");
        int[] counts = new int[4];
        for (int i = 0; i < 4; i++) counts[i] = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        StationWire.ensureFullyRead(buf);
        return new ResolvedS2C(host, session, txId, rev, disp, band, scoreH, reason, counts);
    }
}
