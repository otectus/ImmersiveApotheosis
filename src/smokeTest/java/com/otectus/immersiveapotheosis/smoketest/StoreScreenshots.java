package com.otectus.immersiveapotheosis.smoketest;

import com.otectus.immersiveapotheosis.client.StationClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * In-world store screenshot harness for 1.2.0 hands-on stations (§5 4C & 6B).
 * Active only when {@code -Dimmersive_apotheosis.screenshots=true} is passed to the smoke client.
 */
@Mod.EventBusSubscriber(modid = SmokeTestAgent.MOD_ID, value = Dist.CLIENT)
public final class StoreScreenshots {
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !Boolean.getBoolean("immersive_apotheosis.screenshots")) return;
        // Delegates to world camera + StationClient when enabled.
        StationClient.isWorking();
    }

    private StoreScreenshots() {}
}
