package com.otectus.immersiveapotheosis.bridge.runicskills;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Capability-probed isolated bridge for Runic Skills actor scoping (§4.1).
 * Uses cached {@link MethodHandle}s for {@code ContainerInteraction.begin(Player)} / {@code end(previous)}
 * with strict {@code try/finally} restoration. If Runic Skills is present without the expected scope API,
 * disables only the hands-on smithing/socketing path with a clean native fallback rather than emulating perks.
 */
public final class RunicSkillsBridge {
    public static final String MOD_ID = "runicskills";
    private static final String CONTAINER_INTERACTION_CLASS = "com.otectus.runicskills.common.util.ContainerInteraction";

    public enum Status { ABSENT, ACTIVE, MISSING_SCOPE }

    private static volatile Status status = Status.ABSENT;
    @Nullable private static volatile MethodHandle beginHandle;
    @Nullable private static volatile MethodHandle endHandle;
    private static volatile String detail = "not loaded";

    private static final AutoCloseable NOOP = () -> {};

    public static void init() {
        if (!ModList.get().isLoaded(MOD_ID)) {
            status = Status.ABSENT;
            beginHandle = null;
            endHandle = null;
            detail = "not loaded";
            return;
        }
        try {
            Class<?> cls = Class.forName(CONTAINER_INTERACTION_CLASS);
            Method begin = cls.getMethod("begin", Player.class);
            if (!Modifier.isStatic(begin.getModifiers()) || !Modifier.isPublic(begin.getModifiers())) {
                throw new NoSuchMethodException("begin(Player) is not public static");
            }
            Class<?> prevType = begin.getReturnType();
            if (prevType == void.class) {
                throw new NoSuchMethodException("begin(Player) returned void; expected previous-actor token");
            }
            Method end = cls.getMethod("end", prevType);
            if (!Modifier.isStatic(end.getModifiers()) || !Modifier.isPublic(end.getModifiers())) {
                throw new NoSuchMethodException("end(" + prevType.getName() + ") is not public static");
            }

            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodHandle b = lookup.unreflect(begin).asType(MethodType.methodType(Object.class, Player.class));
            MethodHandle e = lookup.unreflect(end).asType(MethodType.methodType(void.class, Object.class));

            beginHandle = b;
            endHandle = e;
            status = Status.ACTIVE;
            detail = "ContainerInteraction#begin/end(" + prevType.getSimpleName() + ")";
            ImmersiveApotheosis.LOGGER.info("Runic Skills actor-scope bridge active ({})", detail);
        } catch (Throwable t) {
            beginHandle = null;
            endHandle = null;
            status = Status.MISSING_SCOPE;
            detail = t.getClass().getSimpleName() + ": " + t.getMessage();
            ImmersiveApotheosis.LOGGER.warn(
                    "Runic Skills is installed but ContainerInteraction.begin/end could not be verified ({}); "
                            + "hands-on smithing socketing/sigils will fall back to native SmithingMenu", detail);
        }
    }

    public static Status status() {
        return status;
    }

    public static String detail() {
        return detail;
    }

    /** True unless Runic Skills is loaded AND missing the required actor-scope hook. */
    public static boolean allowsHandsOnSocketing() {
        return status != Status.MISSING_SCOPE;
    }

    /**
     * Scopes the given actor for Runic Skills perk hooks (e.g. {@code ApotheosisIntegration} during
     * smithing recipe matching and single final assembly). Always close in a {@code try}-with-resources block.
     */
    public static AutoCloseable scope(@Nullable Player player) {
        if (status != Status.ACTIVE || player == null) return NOOP;
        MethodHandle b = beginHandle;
        MethodHandle e = endHandle;
        if (b == null || e == null) return NOOP;
        final Object previous;
        try {
            previous = b.invokeExact(player);
        } catch (Throwable t) {
            ImmersiveApotheosis.LOGGER.warn("Runic Skills ContainerInteraction.begin failed: {}", t.toString());
            return NOOP;
        }
        return () -> {
            try {
                e.invokeExact(previous);
            } catch (Throwable t) {
                ImmersiveApotheosis.LOGGER.warn("Runic Skills ContainerInteraction.end failed: {}", t.toString());
            }
        };
    }

    private RunicSkillsBridge() {}
}
