package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.*;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** Protocol 3.3 round-trip, bounds, trailing-byte, unknown-enum, and size-limit verification (§2.5 & §7.2). */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StationWireGameTests {

    private static StationWire.HostRef sampleHost() {
        return new StationWire.HostRef(ResourceLocation.withDefaultNamespace("overworld"), new BlockPos(12, 65, -8), UUID.randomUUID());
    }

    private static StationWire.Header sampleHeader() {
        return new StationWire.Header(sampleHost(), UUID.randomUUID(), 4L, 2L);
    }

    @GameTest(template = "empty")
    public static void allNineProtocol33PacketsRoundTripCleanly(GameTestHelper h) {
        h.assertTrue("3.3".equals(ModNetwork.VERSION), "Protocol version is 3.3, got " + ModNetwork.VERSION);
        StationWire.Header hdr = sampleHeader();
        UUID tx = UUID.randomUUID();

        // 0 RulesS2C
        RulesS2C rules = new RulesS2C(2L, 0x3F, false, true, true, 1250, 40, 600, 1200, 100, 450, 0x0F);
        roundTrip(h, rules, RulesS2C::encode, RulesS2C::decode);

        // 1 StationViewS2C
        StationViewS2C view = new StationViewS2C(hdr.host(), 4L, 2L, StationKind.REFORGING, (byte) 3,
                StationRecord.Phase.STAGED, true,
                List.of(new StationWire.VisibleRole(StationRecord.Role.TARGET, 0,
                        ResourceLocation.withDefaultNamespace("diamond_sword"), 1, 1, 150, true, null,
                        ResourceLocation.fromNamespaceAndPath("apotheosis", "rare"))),
                2, 500, 4, 99L, 2048, 1024, 1);
        roundTrip(h, view, StationViewS2C::encode, StationViewS2C::decode);

        // 2 OwnerViewS2C
        Quote.Entry entry = new Quote.Entry(0, ResourceLocation.fromNamespaceAndPath("apotheosis", "rare"),
                ResourceLocation.fromNamespaceAndPath("apotheosis", "rare"), 4, 4, 0, 30, 208, true, 2, 3, 1, 4,
                List.of(new Quote.Detail(ResourceLocation.fromNamespaceAndPath("apotheosis", "melee/attribute/intricate"), 750, 0)));
        OwnerViewS2C owner = new OwnerViewS2C(hdr, 7, StationRecord.Phase.READY, StationRecord.Op.REFORGE,
                UUID.randomUUID(), 0, 3, 1, StationRecord.Mode.NONE, StationReason.OK, 500L, 255, 0, List.of(entry));
        roundTrip(h, owner, OwnerViewS2C::encode, OwnerViewS2C::decode);

        // 3 StationIntentC2S
        StationIntentC2S intent = new StationIntentC2S(hdr, 7, StationIntentC2S.ACTION_CONFIRM_BIND, 1, owner.quoteId());
        roundTrip(h, intent, StationIntentC2S::encode, StationIntentC2S::decode);

        // 4 StartS2C
        StartS2C start = new StartS2C(hdr, tx, StationKind.SALVAGING, StationRecord.Op.SALVAGE, 3,
                987654321L, 1.25, 420L, WorkDefinition.MAX_STEPS, 20, StartS2C.VARIANT_SHORT_SEVER);
        roundTrip(h, start, StartS2C::encode, StartS2C::decode);

        // 5 InputsC2S
        InputsC2S inputs = new InputsC2S(hdr, tx, 0, List.of(new WorkInput(100, 200, WorkInput.PRIMARY), WorkInput.IDLE));
        roundTrip(h, inputs, InputsC2S::encode, InputsC2S::decode);

        // 6 WorkAckS2C
        WorkAckS2C ack = new WorkAckS2C(hdr, tx, 10, 8, 2, 420, 50, 425L);
        roundTrip(h, ack, WorkAckS2C::encode, WorkAckS2C::decode);

        // 7 ResolvedS2C
        ResolvedS2C resolved = new ResolvedS2C(hdr.host(), hdr.session(), tx, 5L,
                ResolvedS2C.DISP_COMPLETED, OutcomeBand.PERFECT, 9750, StationReason.OK, new int[]{4, 4, 0, 208});
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            resolved.encode(buf);
            ResolvedS2C decoded = ResolvedS2C.decode(buf);
            h.assertTrue(decoded.band() == OutcomeBand.PERFECT && decoded.scoreHundredths() == 9750
                    && decoded.spentCounts()[3] == 208, "ResolvedS2C round-trip matches");
        } finally {
            buf.release();
        }

        // 8 ForgetS2C
        ForgetS2C forget = new ForgetS2C(hdr.host(), 6L, StationReason.OK);
        roundTrip(h, forget, ForgetS2C::encode, ForgetS2C::decode);

        h.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedTrailingAndUnknownEnumsAreRejected(GameTestHelper h) {
        // Trailing bytes rejected
        FriendlyByteBuf trailing = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new ForgetS2C(sampleHost(), 1L, StationReason.OK).encode(trailing);
            trailing.writeByte(0x7F);
            boolean threw = false;
            try { ForgetS2C.decode(trailing); } catch (DecoderException e) { threw = true; }
            h.assertTrue(threw, "Trailing bytes must be rejected");
        } finally { trailing.release(); }

        // Unknown action in StationIntentC2S rejected
        FriendlyByteBuf badIntent = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StationWire.writeHeader(badIntent, sampleHeader());
            badIntent.writeVarInt(0);
            badIntent.writeByte(99);
            badIntent.writeVarInt(0);
            badIntent.writeUUID(UUID.randomUUID());
            boolean threw = false;
            try { StationIntentC2S.decode(badIntent); } catch (DecoderException e) { threw = true; }
            h.assertTrue(threw, "Unknown intent action must be rejected");
        } finally { badIntent.release(); }

        // Non-finite assist in StartS2C rejected
        FriendlyByteBuf badAssist = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StationWire.writeHeader(badAssist, sampleHeader());
            badAssist.writeUUID(UUID.randomUUID());
            badAssist.writeByte(0);
            badAssist.writeByte(0);
            badAssist.writeByte(0);
            badAssist.writeLong(1L);
            badAssist.writeDouble(Double.NaN);
            badAssist.writeLong(10L);
            badAssist.writeVarInt(3000);
            badAssist.writeByte(20);
            badAssist.writeByte(0);
            boolean threw = false;
            try { StartS2C.decode(badAssist); } catch (DecoderException e) { threw = true; }
            h.assertTrue(threw, "NaN assist must be rejected");
        } finally { badAssist.release(); }

        // Oversized > 10 frame batch in InputsC2S rejected
        FriendlyByteBuf bigBatch = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StationWire.writeHeader(bigBatch, sampleHeader());
            bigBatch.writeUUID(UUID.randomUUID());
            bigBatch.writeVarInt(0);
            bigBatch.writeByte(11);
            for (int i = 0; i < 11; i++) { bigBatch.writeShort(0); bigBatch.writeShort(0); bigBatch.writeByte(0); }
            boolean threw = false;
            try { InputsC2S.decode(bigBatch); } catch (DecoderException e) { threw = true; }
            h.assertTrue(threw, "Batch > 10 steps must be rejected");
        } finally { bigBatch.release(); }

        h.succeed();
    }

    private static <T> void roundTrip(GameTestHelper h, T value,
                                      java.util.function.BiConsumer<T, FriendlyByteBuf> encoder,
                                      java.util.function.Function<FriendlyByteBuf, T> decoder) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            encoder.accept(value, buf);
            T decoded = decoder.apply(buf);
            h.assertTrue(value.equals(decoded), "Packet round-trip mismatch: " + value + " vs " + decoded);
        } finally {
            buf.release();
        }
    }
}
