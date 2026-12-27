package com.otectus.immersiveapotheosis.smoketest;

import com.otectus.immersiveapotheosis.client.StationCache;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationFocus;
import net.minecraft.client.Minecraft;

/**
 * Lightweight 1.2.0 visual validation hook verifying in-world station state & zero-GUI invariants (§5 6B).
 */
final class VisualValidationHarness {
    static boolean isInWorldStationHealthy(Minecraft mc) {
        return mc.screen == null && (StationClient.isWorking() || StationCache.ownerView() != null || !StationFocus.isFocused());
    }

    private VisualValidationHarness() {}
}
