package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationRecord;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ID 2 S->C: Private owner inspection quote and session state (§2.5).
 * Sent strictly to the claiming owner; never populates public caches.
 */
public record OwnerViewS2C(
        StationWire.Header header,
        int nextIntent,
        StationRecord.Phase phase,
        StationRecord.Op op,
        UUID quoteId,
        int page,
        int totalEntries,
        int selectedIndex,
        StationRecord.Mode mode,
        StationReason reason,
        long untilTick,
        int markRole,
        int markIndex,
        List<Quote.Entry> entries
) implements CustomPacketPayload {
    public static final Type<OwnerViewS2C> TYPE = new Type<>(ImmersiveApotheosis.id("owner_view"));
    public static final StreamCodec<FriendlyByteBuf, OwnerViewS2C> STREAM_CODEC =
            StreamCodec.ofMember(OwnerViewS2C::encode, OwnerViewS2C::decode);

    public OwnerViewS2C {
        entries = entries == null ? List.of() : List.copyOf(entries);
        if (entries.size() > StationWire.MAX_QUOTE_ENTRIES) {
            throw new IllegalArgumentException("Too many owner quote entries: " + entries.size());
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeHeader(buf, header);
        StationWire.writeBoundedVarInt(buf, nextIntent, StationWire.MAX_ORDINARY_VARINT);
        buf.writeByte(phase.wireId());
        buf.writeByte(op.wireId());
        buf.writeUUID(quoteId);
        StationWire.writeBoundedVarInt(buf, page, StationWire.MAX_ORDINARY_VARINT);
        StationWire.writeBoundedVarInt(buf, totalEntries, StationWire.MAX_ORDINARY_VARINT);
        StationWire.writeBoundedVarInt(buf, selectedIndex, StationRecord.NO_SELECTED_ENTRY);
        buf.writeByte(mode.wireId());
        buf.writeByte(reason.wireId());
        StationWire.writeNonNegativeLong(buf, untilTick);
        buf.writeByte(markRole & 0xFF);
        buf.writeByte(markIndex & 0xFF);
        StationWire.writeBoundedVarInt(buf, entries.size(), StationWire.MAX_QUOTE_ENTRIES);
        for (Quote.Entry e : entries) {
            StationWire.writeBoundedVarInt(buf, e.index(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedRL(buf, e.key());
            StationWire.writeOptionalRL(buf, e.rarity());
            StationWire.writeBoundedVarInt(buf, e.matCost(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.sigilCost(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.dustCost(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.requiredLevel(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.pointsCost(), StationWire.MAX_ORDINARY_VARINT);
            buf.writeBoolean(e.available());
            StationWire.writeBoundedVarInt(buf, e.sockets(), 16);
            StationWire.writeBoundedVarInt(buf, e.alternatives(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.minYield(), StationWire.MAX_ORDINARY_VARINT);
            StationWire.writeBoundedVarInt(buf, e.maxYield(), StationWire.MAX_ORDINARY_VARINT);
            int nd = Math.min(StationWire.MAX_ENTRY_DETAILS, e.details().size());
            buf.writeByte(nd);
            for (int i = 0; i < nd; i++) {
                Quote.Detail d = e.details().get(i);
                StationWire.writeBoundedRL(buf, d.id());
                StationWire.writeBoundedVarInt(buf, d.valuePermille(), 1000);
                buf.writeByte(d.flags() & 0xFF);
            }
        }
    }

    public static OwnerViewS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        StationWire.Header h = StationWire.readHeader(buf);
        int nextIntent = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        StationRecord.Phase phase = StationRecord.Phase.byWireId(buf.readUnsignedByte());
        if (phase == null) throw new DecoderException("Unknown phase");
        StationRecord.Op op = StationRecord.Op.byWireId(buf.readUnsignedByte());
        if (op == null) throw new DecoderException("Unknown op");
        UUID quoteId = buf.readUUID();
        int page = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        int total = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
        int selected = StationWire.readBoundedVarInt(buf, StationRecord.NO_SELECTED_ENTRY);
        StationRecord.Mode mode = StationRecord.Mode.byWireId(buf.readUnsignedByte());
        if (mode == null) throw new DecoderException("Unknown mode");
        StationReason reason = StationReason.byWireId(buf.readUnsignedByte());
        if (reason == null) throw new DecoderException("Unknown reason");
        long untilTick = StationWire.readNonNegativeLong(buf);
        int markRole = buf.readUnsignedByte();
        int markIndex = buf.readUnsignedByte();
        int n = StationWire.readBoundedVarInt(buf, StationWire.MAX_QUOTE_ENTRIES);
        List<Quote.Entry> entries = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int idx = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            ResourceLocation key = StationWire.readBoundedRL(buf);
            ResourceLocation rarity = StationWire.readOptionalRL(buf);
            int mat = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int sigils = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int dust = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int reqLvl = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int points = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            boolean avail = buf.readBoolean();
            int sockets = StationWire.readBoundedVarInt(buf, 16);
            int alts = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int min = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int max = StationWire.readBoundedVarInt(buf, StationWire.MAX_ORDINARY_VARINT);
            int nd = buf.readUnsignedByte();
            if (nd > StationWire.MAX_ENTRY_DETAILS) throw new DecoderException("Too many details: " + nd);
            List<Quote.Detail> details = new ArrayList<>(nd);
            for (int j = 0; j < nd; j++) {
                ResourceLocation did = StationWire.readBoundedRL(buf);
                int val = StationWire.readBoundedVarInt(buf, 1000);
                int flags = buf.readUnsignedByte();
                details.add(new Quote.Detail(did, val, flags));
            }
            entries.add(new Quote.Entry(idx, key, rarity, mat, sigils, dust, reqLvl, points,
                    avail, sockets, alts, min, max, details));
        }
        StationWire.ensureFullyRead(buf);
        return new OwnerViewS2C(h, nextIntent, phase, op, quoteId, page, total, selected, mode,
                reason, untilTick, markRole, markIndex, entries);
    }
}
