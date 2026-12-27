package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.Permissions;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * ID 0 S->C: Effective server rules & policy snapshot synced on login, respawn, dimension change,
 * permission/config change, and reload (§2.5).
 */
public record RulesS2C(
        long epoch,
        int enabledMask,
        boolean bypass,
        boolean adventure,
        boolean allowFocus,
        int assistPermille,
        int countInTicks,
        int leaseTicks,
        int protectionTicks,
        int graceTicks,
        int maxReachHundredths,
        int modeFlags
) implements CustomPacketPayload {
    public static final Type<RulesS2C> TYPE = new Type<>(ImmersiveApotheosis.id("rules"));
    public static final StreamCodec<FriendlyByteBuf, RulesS2C> STREAM_CODEC =
            StreamCodec.ofMember(RulesS2C::encode, RulesS2C::decode);

    public static final int FLAG_OUTPUT_AUTOMATION = 1;
    public static final int FLAG_ALLOW_TOGGLE_HOLD = 1 << 1;
    public static final int FLAG_SHORT_SALVAGE = 1 << 2;
    public static final int FLAG_HANDS_ON_SIGILS = 1 << 3;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static RulesS2C forPlayer(ServerPlayer player) {
        int mask = 0;
        for (StationKind k : StationKind.values()) {
            if (ServerConfig.isEnabled(k)) mask |= k.bitMask();
        }
        int flags = 0;
        if (ServerConfig.get(ServerConfig.ALLOW_OUTPUT_EXTRACTION)) flags |= FLAG_OUTPUT_AUTOMATION;
        if (ServerConfig.get(ServerConfig.ALLOW_TOGGLE_HOLD)) flags |= FLAG_ALLOW_TOGGLE_HOLD;
        if (ServerConfig.get(ServerConfig.SHORT_SALVAGE)) flags |= FLAG_SHORT_SALVAGE;
        if (ServerConfig.sigilsEnabled()) flags |= FLAG_HANDS_ON_SIGILS;

        return new RulesS2C(
                StationController.ruleEpoch(),
                mask & 0x3F,
                Permissions.bypasses(player),
                ImmersiveApotheosis.adventureEnabled(),
                ServerConfig.get(ServerConfig.ALLOW_FOCUS),
                (int) Math.round(ServerConfig.get(ServerConfig.TIMING_WINDOW_MULTIPLIER) * 1000.0),
                ServerConfig.get(ServerConfig.COUNT_IN_TICKS),
                ServerConfig.get(ServerConfig.IDLE_SECONDS) * 20,
                ServerConfig.get(ServerConfig.OWNER_PROTECTION_SECONDS) * 20,
                ServerConfig.get(ServerConfig.SESSION_GRACE_SECONDS) * 20,
                (int) Math.round(ServerConfig.get(ServerConfig.MAX_REACH) * 100.0),
                flags
        );
    }

    public boolean isEnabled(StationKind kind) {
        return adventure && (enabledMask & kind.bitMask()) != 0;
    }

    public boolean outputAutomation() { return (modeFlags & FLAG_OUTPUT_AUTOMATION) != 0; }
    public boolean allowToggleHold() { return (modeFlags & FLAG_ALLOW_TOGGLE_HOLD) != 0; }
    public boolean shortSalvage() { return (modeFlags & FLAG_SHORT_SALVAGE) != 0; }
    public boolean handsOnSigils() { return adventure && (modeFlags & FLAG_HANDS_ON_SIGILS) != 0; }
    public boolean isStationActive(StationKind kind) {
        if (!adventure || kind == null) return false;
        if (kind == StationKind.SOCKETING) {
            return isEnabled(StationKind.SOCKETING) || handsOnSigils();
        }
        return isEnabled(kind);
    }
    public double maxReach() { return maxReachHundredths / 100.0; }

    public void encode(FriendlyByteBuf buf) {
        StationWire.writeNonNegativeLong(buf, epoch);
        buf.writeByte(enabledMask & 0x3F);
        buf.writeBoolean(bypass);
        buf.writeBoolean(adventure);
        buf.writeBoolean(allowFocus);
        StationWire.writeBoundedVarInt(buf, assistPermille, 2000);
        StationWire.writeBoundedVarInt(buf, countInTicks, 100);
        StationWire.writeBoundedVarInt(buf, leaseTicks, 300 * 20);
        StationWire.writeBoundedVarInt(buf, protectionTicks, 3600 * 20);
        StationWire.writeBoundedVarInt(buf, graceTicks, 30 * 20);
        StationWire.writeBoundedVarInt(buf, maxReachHundredths, 800);
        StationWire.writeBoundedVarInt(buf, modeFlags, 0xFF);
    }

    public static RulesS2C decode(FriendlyByteBuf buf) {
        StationWire.checkS2CSize(buf);
        long epoch = StationWire.readNonNegativeLong(buf);
        int mask = buf.readUnsignedByte();
        if ((mask & ~0x3F) != 0) throw new io.netty.handler.codec.DecoderException("Invalid enabledMask: " + mask);
        boolean bypass = buf.readBoolean();
        boolean adventure = buf.readBoolean();
        boolean allowFocus = buf.readBoolean();
        int assistPermille = StationWire.readBoundedVarInt(buf, 2000);
        if (assistPermille < 500) throw new io.netty.handler.codec.DecoderException("assistPermille < 500: " + assistPermille);
        int countInTicks = StationWire.readBoundedVarInt(buf, 100);
        int leaseTicks = StationWire.readBoundedVarInt(buf, 300 * 20);
        int protectionTicks = StationWire.readBoundedVarInt(buf, 3600 * 20);
        int graceTicks = StationWire.readBoundedVarInt(buf, 30 * 20);
        int maxReachHundredths = StationWire.readBoundedVarInt(buf, 800);
        if (maxReachHundredths < 100) throw new io.netty.handler.codec.DecoderException("maxReach < 1.0");
        int modeFlags = StationWire.readBoundedVarInt(buf, 0xFF);
        StationWire.ensureFullyRead(buf);
        return new RulesS2C(epoch, mask, bypass, adventure, allowFocus, assistPermille,
                countInTicks, leaseTicks, protectionTicks, graceTicks, maxReachHundredths, modeFlags);
    }
}
