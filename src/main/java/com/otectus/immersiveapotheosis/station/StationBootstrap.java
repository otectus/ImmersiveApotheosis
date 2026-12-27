package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.world.StationRouter;

/**
 * Registers all six hands-on 1.2.0 station adapters and the shared smithing-table opt-in predicate.
 * Called once during {@code FMLCommonSetupEvent} when Apotheosis Adventure is enabled.
 */
public final class StationBootstrap {

    public static void registerAdapters() {
        StationController.registerAdapter(ReforgingStation.SIMPLE);
        StationController.registerAdapter(ReforgingStation.FULL);
        StationController.registerAdapter(SalvagingStation.INSTANCE);
        StationController.registerAdapter(GemCuttingStation.INSTANCE);
        StationController.registerAdapter(AugmentingStation.INSTANCE);
        StationController.registerAdapter(SocketingStation.INSTANCE);
        StationRouter.setSmithingOptIn(SmithingRoute.INSTANCE);
    }

    private StationBootstrap() {}
}
