package com.otectus.immersiveapotheosis.world;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** Boots vanilla registries once for pure JUnit tests (ignoring Forge's ModLauncher-only NetworkHooks.init). */
public final class TestBootstrap {
    private static boolean done;

    public static synchronized void init() {
        if (done) return;
        done = true;
        SharedConstants.tryDetectVersion();
        try {
            Bootstrap.bootStrap();
        } catch (Throwable t) {
            // In plain JUnit without ModLauncher, Bootstrap completes BuiltInRegistries & GameData.vanillaSnapshot
            // before NetworkHooks.init fails on EventBus ASM transformation. Verify registries actually booted.
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().isEmpty()) {
                throw t;
            }
        }
    }

    private TestBootstrap() {}
}
