package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * ID 1 S->C: Redacted public station projection sent to tracking chunk watchers (§2.5).
 * Never contains private offers, player UUIDs, seeds, or raw NBT.
 */
public record StationViewS2C(
        StationWire.HostRef host,
        long revision,
        long epoch,
        StationKind kind,
        byte facing,
        StationRecord.Phase phase,
        boolean busy,
        List<StationWire.VisibleRole> views,
        int stageWire,
        int progressPermille,
        int fx,
        long sequence,
        int toolX,
        int toolY,
        int pressed
) implements CustomPacketPayload {
    public static final Type<StationViewS2C> TYPE = new Type<>(ImmersiveApotheosis.id("station_view"));
    public static final StreamCodec<FriendlyByteBuf, StationViewS2C> STREAM_CODEC =
            StreamCodec.ofMember(StationViewS2C::encode, StationViewS2C::decode);

    public static final int MAX_FX = 18;

    public StationViewS2C {
        views = views == null ? List.of() : List.copyOf(views);
        if (views.size() > StationWire.MAX_VISIBLE_ROLES) {
            throw new IllegalArgumentException("Too many visible roles: " + views.size());
        }
        facing = (byte) (facing & 3);
        progressPermille = Math.max(0, Math.min(1000, progressPermille));
        toolX = Math.max(0, Math.min(4095, toolX));
        toolY = Math.max(0, Math.min(4095, toolY));
        pressed = pressed & 3;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHost(buf, host);
        StationWire.writeNonNegativeLong(buf, revision);
        StationWire.writeNonNegativeLong(buf, epoch);
        buf.writeByte(kind.wireId);
        buf.writeByte(facing & 3);
        buf.writeByte(phase.wireId());
        buf.writeBoolean(busy);
        StationWire.writeBoundedVarInt(buf, views.size(), StationWire.MAX_VISIBLE_ROLES);
        for (StationWire.VisibleRole v : views) StationWire.writeVisibleRole(buf, v);
        buf.writeByte(stageWire);
        StationWire.writeBoundedVarInt(buf, progressPermille, 1000);
        buf.writeByte(fx);
        StationWire.writeNonNegativeLong(buf, sequence);
        buf.writeShort(toolX);
        buf.writeShort(toolY);
        buf.writeByte(pressed);
    }

    public static StationViewS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.HostRef host = StationWire.readHost(buf);
        long rev = StationWire.readNonNegativeLong(buf);
        long epoch = StationWire.readNonNegativeLong(buf);
        int kindId = buf.readUnsignedByte();
        StationKind kind = StationKind.byWireId(kindId);
        if (kind == null) throw new DecoderException("Unknown StationKind: " + kindId);
        int facingByte = buf.readUnsignedByte();
        if (facingByte > 3) throw new DecoderException("Invalid facing: " + facingByte);
        int phaseId = buf.readUnsignedByte();
        StationRecord.Phase phase = StationRecord.Phase.byWireId(phaseId);
        if (phase == null) throw new DecoderException("Unknown phase: " + phaseId);
        boolean busy = buf.readBoolean();
        int n = StationWire.readBoundedVarInt(buf, StationWire.MAX_VISIBLE_ROLES);
        List<StationWire.VisibleRole> views = new ArrayList<>(n);
        for (int i = 0; i < n; i++) views.add(StationWire.readVisibleRole(buf));
        int stage = buf.readUnsignedByte();
        if (stage > 14) throw new DecoderException("Unknown stage: " + stage);
        int progress = StationWire.readBoundedVarInt(buf, 1000);
        int fx = buf.readUnsignedByte();
        if (fx > MAX_FX) throw new DecoderException("Unknown fx cue: " + fx);
        long seq = StationWire.readNonNegativeLong(buf);
        int tx = buf.readUnsignedShort();
        int ty = buf.readUnsignedShort();
        int pressed = buf.readUnsignedByte();
        if (tx > 4095 || ty > 4095 || (pressed & ~3) != 0) {
            throw new DecoderException("Invalid observer tool pose");
        }
        StationWire.ensureFullyRead(buf);
        return new StationViewS2C(host, rev, epoch, kind, (byte) facingByte, phase, busy,
                views, stage, progress, fx, seq, tx, ty, pressed);
    }
}
