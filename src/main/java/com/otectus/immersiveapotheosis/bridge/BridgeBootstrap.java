package com.otectus.immersiveapotheosis.bridge;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import net.minecraftforge.fml.ModList;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads the bridge for each installed sister mod. Every bridge lives in its own package and is reached only by class
 * name after a {@link ModList} check, so no class here links against a mod that is absent. A bridge that fails to
 * initialise is disabled with one warning; the others carry on.
 */
public final class BridgeBootstrap {
    public enum Status { ABSENT, ACTIVE, FAILED, DISABLED }

    private static final Map<String, Status> STATUS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.List<String> ORDER = java.util.List.of(
            "immersive_smithing", "immersive_tanning", "immersive_jewelry", "runicskills");

    public static void markAdventureDisabled() {
        for (String modId : ORDER) {
            STATUS.put(modId, ModList.get().isLoaded(modId) ? Status.DISABLED : Status.ABSENT);
        }
    }

    public static void commonSetup() {
        if (!ImmersiveApotheosis.adventureEnabled()) {
            markAdventureDisabled();
            return;
        }
        load("immersive_smithing", "com.otectus.immersiveapotheosis.bridge.smithing.SmithingBridge",
                "com.otectus.immersivesmithing.api.ImmersiveSmithingAPI", "registerMeltVeto");
        load("immersive_tanning", "com.otectus.immersiveapotheosis.bridge.tanning.TanningBridge",
                "com.otectus.immersivetanning.api.ImmersiveTanningAPI", "playerMade");
        load("immersive_jewelry", "com.otectus.immersiveapotheosis.bridge.jewelry.JewelryBridge",
                "com.otectus.immersivejewelry.api.ImmersiveJewelryAPI", "registerEffectContributor");
        initRunicSkills();
    }

    private static void initRunicSkills() {
        com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge.init();
        STATUS.put("runicskills", switch (com.otectus.immersiveapotheosis.bridge.runicskills.RunicSkillsBridge.status()) {
            case ABSENT -> Status.ABSENT;
            case ACTIVE -> Status.ACTIVE;
            case MISSING_SCOPE -> Status.FAILED;
        });
    }

    private static void load(String modId, String entryClass, String apiClass, String requiredMethod) {
        if (!ModList.get().isLoaded(modId)) {
            STATUS.put(modId, Status.ABSENT);
            return;
        }
        // Mark FAILED until preflight + init fully succeed so partial registrations never run callbacks.
        STATUS.put(modId, Status.FAILED);
        try {
            Class<?> api = Class.forName(apiClass);
            boolean hasMethod = false;
            for (java.lang.reflect.Method m : api.getMethods()) {
                if (m.getName().equals(requiredMethod)) {
                    hasMethod = true;
                    break;
                }
            }
            if (!hasMethod) {
                throw new NoSuchMethodException(apiClass + "#" + requiredMethod);
            }
            Class.forName(entryClass).getMethod("init").invoke(null);
            STATUS.put(modId, Status.ACTIVE);
            ImmersiveApotheosis.LOGGER.info("Immersive Apotheosis bridge for {} enabled", modId);
        } catch (Throwable t) {
            STATUS.put(modId, Status.FAILED);
            ImmersiveApotheosis.LOGGER.warn("Immersive Apotheosis bridge for {} failed to initialize and is disabled", modId, t);
        }
    }

    public static Map<String, Status> status() {
        Map<String, Status> ordered = new LinkedHashMap<>();
        for (String modId : ORDER) {
            Status s = STATUS.get(modId);
            if (s != null) ordered.put(modId, s);
        }
        STATUS.forEach(ordered::putIfAbsent);
        return Map.copyOf(ordered);
    }

    public static boolean active(String modId) {
        return STATUS.get(modId) == Status.ACTIVE;
    }

    /** Test-only helper to simulate a failed or restored bridge state. */
    public static void setStatusForTest(String modId, Status status) {
        STATUS.put(modId, status);
    }

    private BridgeBootstrap() {}
}
