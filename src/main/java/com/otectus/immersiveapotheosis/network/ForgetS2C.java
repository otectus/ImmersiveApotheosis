package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.station.StationReason;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * ID 8 S->C: Explicit cache invalidation on removal, final drain, or host reset (§2.5).
 */
public record ForgetS2C(
        StationWire.HostRef host,
        long revision,
        StationReason reason
) implements CustomPacketPayload {
    public static final Type<ForgetS2C> TYPE = new Type<>(ImmersiveApotheosis.id("forget"));
    public static final StreamCodec<FriendlyByteBuf, ForgetS2C> STREAM_CODEC =
            StreamCodec.ofMember(ForgetS2C::encode, ForgetS2C::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHost(buf, host);
        StationWire.writeNonNegativeLong(buf, revision);
        buf.writeByte(reason.wireId());
    }

    public static ForgetS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.HostRef host = StationWire.readHost(buf);
        long rev = StationWire.readNonNegativeLong(buf);
        StationReason reason = StationReason.byWireId(buf.readUnsignedByte());
        if (reason == null) throw new DecoderException("Unknown StationReason");
        StationWire.ensureFullyRead(buf);
        return new ForgetS2C(host, rev, reason);
    }
}
