package com.otectus.immersiveapotheosis.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Extended per-player crafting assistance source keyed by exact station kind ID
 * (e.g. {@code immersive_apotheosis:augmenting}, {@code immersive_apotheosis:simple_reforging}).
 * Invoked in addition to legacy {@link IPerformanceAssistSource} for the four legacy families,
 * and exclusively for {@code immersive_apotheosis:augmenting} (§4.1).
 */
@FunctionalInterface
public interface IStationAssistSource {
    double windowMultiplier(ServerPlayer player, ResourceLocation stationKindId);
}
