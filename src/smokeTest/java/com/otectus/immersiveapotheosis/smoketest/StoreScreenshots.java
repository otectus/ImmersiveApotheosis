package com.otectus.immersiveapotheosis.smoketest;

import com.otectus.immersiveapotheosis.client.StationClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * In-world store screenshot harness for 1.2.0 hands-on stations (§5 4C & 6B).
 * Active only when {@code -Dimmersive_apotheosis.screenshots=true} is passed to the smoke client.
 */
@EventBusSubscriber(modid = SmokeTestAgent.MOD_ID, value = Dist.CLIENT)
public final class StoreScreenshots {
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("immersive_apotheosis.screenshots")) return;
        // Delegates to world camera + StationClient when enabled.
        StationClient.isWorking();
    }

    private StoreScreenshots() {}
}
