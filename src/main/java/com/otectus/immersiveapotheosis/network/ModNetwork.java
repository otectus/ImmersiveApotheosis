package com.otectus.immersiveapotheosis.network;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.function.BiConsumer;

/**
 * Protocol 3.3 payloads ({@code immersive_apotheosis:*}) with strict two-way protocol version equality (§2.5).
 * Never accepts v2.2 packets or client-authored items/scores.
 */
public final class ModNetwork {
    public static final String VERSION = "3." + WorkDefinition.VERSION;

    /** Test hook: receives every server-to-client message sent to a fake player (automated tests only). */
    public static volatile BiConsumer<ServerPlayer, Object> fakePlayerSink;

    public static void register(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(VERSION);

        registrar.playToClient(RulesS2C.TYPE, RulesS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onRules(msg);
            }
        });
        registrar.playToClient(StationViewS2C.TYPE, StationViewS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onStationView(msg);
            }
        });
        registrar.playToClient(OwnerViewS2C.TYPE, OwnerViewS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onOwnerView(msg);
            }
        });
        registrar.playToServer(StationIntentC2S.TYPE, StationIntentC2S.STREAM_CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) {
                StationWorkHandler.onIntent(player, msg);
            }
        });
        registrar.playToClient(StartS2C.TYPE, StartS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onStart(msg);
            }
        });
        registrar.playToServer(InputsC2S.TYPE, InputsC2S.STREAM_CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) {
                StationWorkHandler.onInputs(player, msg);
            }
        });
        registrar.playToClient(WorkAckS2C.TYPE, WorkAckS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onWorkAck(msg);
            }
        });
        registrar.playToClient(ResolvedS2C.TYPE, ResolvedS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onResolved(msg);
            }
        });
        registrar.playToClient(ForgetS2C.TYPE, ForgetS2C.STREAM_CODEC, (msg, ctx) -> {
            if (FMLEnvironment.dist.isClient()) {
                com.otectus.immersiveapotheosis.client.StationClient.onForget(msg);
            }
        });
    }

    public static void sendTo(ServerPlayer player, CustomPacketPayload message) {
        if (player instanceof FakePlayer) {
            BiConsumer<ServerPlayer, Object> sink = fakePlayerSink;
            if (sink != null) sink.accept(player, message);
            return;
        }
        if (player.connection == null) return;
        PacketDistributor.sendToPlayer(player, message);
    }

    public static void sendToTrackingChunk(ServerLevel level, BlockPos pos, CustomPacketPayload message) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        PacketDistributor.sendToPlayersTrackingChunk(level, chunk.getPos(), message);
        // Also deliver to any fake player sink in GameTests.
        BiConsumer<ServerPlayer, Object> sink = fakePlayerSink;
        if (sink != null) {
            for (ServerPlayer p : level.players()) {
                if (p instanceof FakePlayer) sink.accept(p, message);
            }
        }
    }

    public static void sendToServer(CustomPacketPayload message) {
        PacketDistributor.sendToServer(message);
    }

    private ModNetwork() {}
}
