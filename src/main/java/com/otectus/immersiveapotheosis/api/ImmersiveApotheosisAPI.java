package com.otectus.immersiveapotheosis.api;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.Station;
import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.InterModComms;
import net.minecraftforge.fml.event.lifecycle.InterModProcessEvent;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Public entry points for other mods. Register during mod construction or {@code FMLCommonSetupEvent}, or send an
 * IMC message to {@code immersive_apotheosis} with method {@link #IMC_ASSIST_SOURCE} or {@link #IMC_STATION_ASSIST_SOURCE}.
 */
public final class ImmersiveApotheosisAPI {
    public static final String IMC_ASSIST_SOURCE = "assist_source";
    public static final String IMC_STATION_ASSIST_SOURCE = "station_assist_source";

    /** The narrowest and widest assistance a performance accepts; the same bounds as {@code WorkDefinition}. */
    public static final double MIN_ASSISTANCE = 0.5;
    public static final double MAX_ASSISTANCE = 2.0;

    private static final List<IPerformanceAssistSource> ASSIST_SOURCES = new CopyOnWriteArrayList<>();
    private static final List<IStationAssistSource> STATION_ASSIST_SOURCES = new CopyOnWriteArrayList<>();

    public static void registerAssistSource(IPerformanceAssistSource source) {
        if (source != null) ASSIST_SOURCES.add(source);
    }

    /** Removes a source registered earlier. Meant for tests and for integrations that switch themselves off. */
    public static void unregisterAssistSource(IPerformanceAssistSource source) {
        ASSIST_SOURCES.remove(source);
    }

    public static List<IPerformanceAssistSource> assistSources() {
        return Collections.unmodifiableList(ASSIST_SOURCES);
    }

    public static void registerStationAssistSource(IStationAssistSource source) {
        if (source != null) STATION_ASSIST_SOURCES.add(source);
    }

    public static void unregisterStationAssistSource(IStationAssistSource source) {
        STATION_ASSIST_SOURCES.remove(source);
    }

    public static List<IStationAssistSource> stationAssistSources() {
        return Collections.unmodifiableList(STATION_ASSIST_SOURCES);
    }

    /**
     * Combined multiplier from legacy {@link IPerformanceAssistSource} registrations for one of the four legacy families.
     */
    public static double assistance(ServerPlayer player, Station station) {
        double product = 1.0;
        for (IPerformanceAssistSource source : ASSIST_SOURCES) {
            double value;
            try {
                value = source.windowMultiplier(player, station);
            } catch (RuntimeException e) {
                ImmersiveApotheosis.LOGGER.error("Assist source {} failed for {}", source.getClass().getName(),
                        player.getGameProfile().getName(), e);
                continue;
            }
            if (!Double.isFinite(value)) continue;
            product *= clamp(value);
        }
        return clamp(product);
    }

    /**
     * Combined multiplier for an exact station kind ID, invoking {@link IStationAssistSource} registrations plus
     * applicable legacy sources (for non-augmenting hosts), then multiplying by configured server window & difficulty (§4.1).
     */
    public static double effectiveAssistance(ServerPlayer player, StationKind kind) {
        double product = 1.0;
        if (kind.legacyStation != null) {
            for (IPerformanceAssistSource source : ASSIST_SOURCES) {
                double value;
                try {
                    value = source.windowMultiplier(player, kind.legacyStation);
                } catch (RuntimeException e) {
                    ImmersiveApotheosis.LOGGER.error("Assist source {} failed for {}", source.getClass().getName(),
                            player.getGameProfile().getName(), e);
                    continue;
                }
                if (!Double.isFinite(value)) continue;
                product *= clamp(value);
            }
        }
        ResourceLocation kindId = kind.resourceId;
        for (IStationAssistSource source : STATION_ASSIST_SOURCES) {
            double value;
            try {
                value = source.windowMultiplier(player, kindId);
            } catch (RuntimeException e) {
                ImmersiveApotheosis.LOGGER.error("Station assist source {} failed for {}", source.getClass().getName(),
                        player.getGameProfile().getName(), e);
                continue;
            }
            if (!Double.isFinite(value)) continue;
            product *= clamp(value);
        }
        double sourcesClamped = clamp(product);
        double serverWindow = ServerConfig.get(ServerConfig.TIMING_WINDOW_MULTIPLIER);
        double difficulty = ServerConfig.difficultyFor(kind);
        double combined = sourcesClamped * serverWindow * difficulty;
        return Double.isFinite(combined) ? clamp(combined) : 1.0;
    }

    private static double clamp(double value) {
        return Math.max(MIN_ASSISTANCE, Math.min(MAX_ASSISTANCE, value));
    }

    /** Drains IMC messages. Called from the mod-bus {@link InterModProcessEvent}. Rejects unknown methods before invoking supplier. */
    public static void processIMC(InterModProcessEvent event) {
        InterModComms.getMessages(ImmersiveApotheosis.MOD_ID).forEach(msg -> {
            String method = msg.method();
            if (!IMC_ASSIST_SOURCE.equals(method) && !IMC_STATION_ASSIST_SOURCE.equals(method)) {
                ImmersiveApotheosis.LOGGER.warn("Unknown IMC method '{}' from {}", method, msg.senderModId());
                return;
            }
            Supplier<?> supplier = msg.messageSupplier();
            if (supplier == null) {
                ImmersiveApotheosis.LOGGER.error("IMC message '{}' from {} supplied null", method, msg.senderModId());
                return;
            }
            try {
                Object payload = supplier.get();
                if (IMC_ASSIST_SOURCE.equals(method)) {
                    if (!(payload instanceof IPerformanceAssistSource source)) {
                        ImmersiveApotheosis.LOGGER.error("IMC message '{}' from {} has the wrong payload type: {}",
                                method, msg.senderModId(), payload == null ? "null" : payload.getClass().getName());
                        return;
                    }
                    registerAssistSource(source);
                } else {
                    if (!(payload instanceof IStationAssistSource source)) {
                        ImmersiveApotheosis.LOGGER.error("IMC message '{}' from {} has the wrong payload type: {}",
                                method, msg.senderModId(), payload == null ? "null" : payload.getClass().getName());
                        return;
                    }
                    registerStationAssistSource(source);
                }
            } catch (Throwable t) {
                ImmersiveApotheosis.LOGGER.error("IMC message '{}' from {} failed during supplier invocation",
                        method, msg.senderModId(), t);
            }
        });
    }

    private ImmersiveApotheosisAPI() {}
}
