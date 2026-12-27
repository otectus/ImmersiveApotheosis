package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.station.StationReason;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * ID 8 S->C: Explicit cache invalidation on removal, final drain, or host reset (§2.5).
 */
public record ForgetS2C(
        StationWire.HostRef host,
        long revision,
        StationReason reason
) {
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

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.otectus.immersiveapotheosis.client.StationClient.onForget(this));
        ctx.get().setPacketHandled(true);
    }
}
