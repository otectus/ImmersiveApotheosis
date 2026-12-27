package com.otectus.immersiveapotheosis.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * ID 3 C->S: Sequenced owner intent packet (§2.5).
 * Actions: 0 prev, 1 next, 2 select visible mark, 3 change mode, 4 ready ack, 5 confirm after release,
 * 6 cancel, 7 request resync, 8 next detail page, 9 next staging mark, 10 prev staging mark, 11 use highlighted mark.
 */
public record StationIntentC2S(
        StationWire.Header header,
        int seq,
        int action,
        int index,
        UUID quoteId
) {
    public static final int ACTION_PREV = 0;
    public static final int ACTION_NEXT = 1;
    public static final int ACTION_SELECT_MARK = 2;
    public static final int ACTION_CHANGE_MODE = 3;
    public static final int ACTION_READY_ACK = 4;
    public static final int ACTION_CONFIRM_BIND = 5;
    public static final int ACTION_CANCEL = 6;
    public static final int ACTION_RESYNC = 7;
    public static final int ACTION_NEXT_DETAIL_PAGE = 8;
    public static final int ACTION_NEXT_STAGING_MARK = 9;
    public static final int ACTION_PREV_STAGING_MARK = 10;
    public static final int ACTION_USE_HIGHLIGHTED = 11;
    public static final int MAX_ACTION = 11;

    public StationIntentC2S {
        if (action < 0 || action > MAX_ACTION) throw new IllegalArgumentException("Unknown intent action: " + action);
        if (seq < 0 || seq > StationWire.MAX_ORDINARY_VARINT) throw new IllegalArgumentException("Invalid seq");
        if (index < 0 || index > StationWire.MAX_ORDINARY_VARINT) throw new IllegalArgumentException("Invalid index");
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHeader(buf, header);
        StationWire.writeBoundedVarInt(buf, seq, StationWire.MAX_ORDINARY_VARINT);
        buf.writeByte(action);
        StationWire.writeBoundedVarInt(buf, index, StationWire.MAX_ORDINARY_VARINT);
        buf.writeUUID(quoteId);
    }

    public static StationIntentC2S decode(FriendlyByteBuf buf) {
        StationWire.checkC2SSize(buf);
        StationWire.Header h = StationWire.readHeader(buf);
        int seq = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        int action = buf.readUnsignedByte();
        if (action > MAX_ACTION) throw new DecoderException("Unknown intent action: " + action);
        int index = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        UUID quoteId = buf.readUUID();
        StationWire.ensureFullyRead(buf);
        return new StationIntentC2S(h, seq, action, index, quoteId);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            StationWorkHandler.onIntent(player, this);
        }
        ctx.get().setPacketHandled(true);
    }
}
