package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.session.InputSequence;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * ID 5 C->S: 1..10 contiguous 20 ms gesture samples (§2.5).
 * No client score, elapsed time, hit judgment, XP, or item data ever crosses this boundary.
 */
public record InputsC2S(
        StationWire.Header header,
        UUID txId,
        int firstStep,
        List<WorkInput> frames
) implements CustomPacketPayload {
    public static final Type<InputsC2S> TYPE = new Type<>(ImmersiveApotheosis.id("inputs"));
    public static final StreamCodec<FriendlyByteBuf, InputsC2S> STREAM_CODEC =
            StreamCodec.ofMember(InputsC2S::encode, InputsC2S::decode);

    public static final int MAX_FRAMES = InputSequence.MAX_BATCH_STEPS;

    public InputsC2S {
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(txId, "txId");
        frames = List.copyOf(frames);
        if (frames.isEmpty() || frames.size() > MAX_FRAMES || firstStep < 0
                || firstStep > WorkDefinition.MAX_STEPS - frames.size()) {
            throw new IllegalArgumentException("Invalid work input batch bounds");
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHeader(buf, header);
        buf.writeUUID(txId);
        StationWire.writeBoundedVarInt(buf, firstStep, WorkDefinition.MAX_STEPS - frames.size());
        buf.writeByte(frames.size());
        for (WorkInput f : frames) {
            buf.writeShort(f.x());
            buf.writeShort(f.y());
            buf.writeByte(f.actions());
        }
    }

    public static InputsC2S decode(FriendlyByteBuf buf) {
        StationWire.checkC2SSize(buf);
        StationWire.Header h = StationWire.readHeader(buf);
        UUID txId = buf.readUUID();
        int first = StationWire.readBoundedVarInt(buf, WorkDefinition.MAX_STEPS);
        int count = buf.readUnsignedByte();
        if (count < 1 || count > MAX_FRAMES || first > WorkDefinition.MAX_STEPS - count) {
            throw new DecoderException("Invalid work input batch count/first: " + first + "+" + count);
        }
        List<WorkInput> frames = new ArrayList<>(count);
        try {
            for (int i = 0; i < count; i++) {
                int x = buf.readUnsignedShort();
                int y = buf.readUnsignedShort();
                int actions = buf.readUnsignedByte();
                frames.add(new WorkInput(x, y, actions));
            }
        } catch (IllegalArgumentException e) {
            throw new DecoderException("Invalid work pointer/actions", e);
        }
        StationWire.ensureFullyRead(buf);
        return new InputsC2S(h, txId, first, frames);
    }
}
