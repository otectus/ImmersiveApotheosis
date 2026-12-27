package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * ID 6 S->C: Authoritative execution acknowledgement sent on stage changes and every 5 ticks (§2.5).
 */
public record WorkAckS2C(
        StationWire.Header header,
        UUID txId,
        int nextStep,
        int executedSteps,
        int stageWire,
        int progressPermille,
        int damagePermille,
        long serverTick
) {
    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHeader(buf, header);
        buf.writeUUID(txId);
        StationWire.writeBoundedVarInt(buf, nextStep, WorkDefinition.MAX_STEPS);
        StationWire.writeBoundedVarInt(buf, executedSteps, WorkDefinition.MAX_STEPS);
        buf.writeByte(stageWire);
        StationWire.writeBoundedVarInt(buf, progressPermille, 1000);
        StationWire.writeBoundedVarInt(buf, damagePermille, 1000);
        StationWire.writeNonNegativeLong(buf, serverTick);
    }

    public static WorkAckS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.Header h = StationWire.readHeader(buf);
        UUID txId = buf.readUUID();
        int next = StationWire.readBoundedVarInt(buf, WorkDefinition.MAX_STEPS);
        int executed = StationWire.readBoundedVarInt(buf, WorkDefinition.MAX_STEPS);
        int stage = buf.readUnsignedByte();
        if (stage > 14) throw new DecoderException("Unknown stage: " + stage);
        int progress = StationWire.readBoundedVarInt(buf, 1000);
        int damage = StationWire.readBoundedVarInt(buf, 1000);
        long serverTick = StationWire.readNonNegativeLong(buf);
        StationWire.ensureFullyRead(buf);
        return new WorkAckS2C(h, txId, next, executed, stage, progress, damage, serverTick);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.otectus.immersiveapotheosis.client.StationClient.onWorkAck(this));
        ctx.get().setPacketHandled(true);
    }
}
