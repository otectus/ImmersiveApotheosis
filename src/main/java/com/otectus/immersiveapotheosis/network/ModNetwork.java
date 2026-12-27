package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.BiConsumer;

/**
 * Protocol 3.3 channel ({@code immersive_apotheosis:main}) with strict two-way equality (§2.5).
 * Explicit IDs 0..8; never accepts v2.2 packets or client-authored items/scores.
 */
public final class ModNetwork {
    public static final String VERSION = "3." + WorkDefinition.VERSION;
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ImmersiveApotheosis.id("main"),
            () -> VERSION,
            VERSION::equals,
            VERSION::equals
    );

    /** Test hook: receives every server-to-client message sent to a fake player (automated tests only). */
    public static volatile BiConsumer<ServerPlayer, Object> fakePlayerSink;

    public static void register() {
        CHANNEL.messageBuilder(RulesS2C.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RulesS2C::encode).decoder(RulesS2C::decode).consumerMainThread(RulesS2C::handle).add();
        CHANNEL.messageBuilder(StationViewS2C.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StationViewS2C::encode).decoder(StationViewS2C::decode).consumerMainThread(StationViewS2C::handle).add();
        CHANNEL.messageBuilder(OwnerViewS2C.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OwnerViewS2C::encode).decoder(OwnerViewS2C::decode).consumerMainThread(OwnerViewS2C::handle).add();
        CHANNEL.messageBuilder(StationIntentC2S.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder(StationIntentC2S::encode).decoder(StationIntentC2S::decode).consumerMainThread(StationIntentC2S::handle).add();
        CHANNEL.messageBuilder(StartS2C.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StartS2C::encode).decoder(StartS2C::decode).consumerMainThread(StartS2C::handle).add();
        CHANNEL.messageBuilder(InputsC2S.class, 5, NetworkDirection.PLAY_TO_SERVER)
                .encoder(InputsC2S::encode).decoder(InputsC2S::decode).consumerMainThread(InputsC2S::handle).add();
        CHANNEL.messageBuilder(WorkAckS2C.class, 6, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WorkAckS2C::encode).decoder(WorkAckS2C::decode).consumerMainThread(WorkAckS2C::handle).add();
        CHANNEL.messageBuilder(ResolvedS2C.class, 7, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ResolvedS2C::encode).decoder(ResolvedS2C::decode).consumerMainThread(ResolvedS2C::handle).add();
        CHANNEL.messageBuilder(ForgetS2C.class, 8, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ForgetS2C::encode).decoder(ForgetS2C::decode).consumerMainThread(ForgetS2C::handle).add();
    }

    public static void sendTo(ServerPlayer player, Object message) {
        if (player instanceof FakePlayer) {
            BiConsumer<ServerPlayer, Object> sink = fakePlayerSink;
            if (sink != null) sink.accept(player, message);
            return;
        }
        if (player.connection == null) return;
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public static void sendToTrackingChunk(ServerLevel level, BlockPos pos, Object message) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> chunk), message);
        // Also deliver to any fake player sink in GameTests.
        BiConsumer<ServerPlayer, Object> sink = fakePlayerSink;
        if (sink != null) {
            for (ServerPlayer p : level.players()) {
                if (p instanceof FakePlayer) sink.accept(p, message);
            }
        }
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    private ModNetwork() {}
}
