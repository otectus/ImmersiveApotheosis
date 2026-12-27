package com.otectus.immersiveapotheosis.bridge.tanning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.mixin.SalvageOutputsAccessor;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Converts vanilla leather salvage outputs into {@code immersive_tanning:binding_leather} in place via
 * {@link SalvageOutputsAccessor} without replacing recipes in {@link RecipeManager} (§4.1 / D12).
 *
 * <p>Preserves recipe subclasses, priority, IDs, inputs, unrelated outputs, {@code stack.components},
 * and min/max ranges. Only rewrites {@code stack.id} when its exact registry ID is {@code minecraft:leather}.
 * Retains original output lists per generation for clean restoration if toggled off, and skips custom subclasses
 * overriding {@code getOutputs()} with a single diagnostic warning.
 */
public final class LeatherSalvage {
    static final ResourceLocation LEATHER = ResourceLocation.withDefaultNamespace("leather");
    static final ResourceLocation BINDING_LEATHER = ResourceLocation.fromNamespaceAndPath("immersive_tanning", "binding_leather");

    private static final Object LOCK = new Object();
    private static final Map<SalvagingRecipe, List<SalvagingRecipe.OutputData>> ORIGINALS = new IdentityHashMap<>();
    private static final AtomicLong GENERATION = new AtomicLong(0L);

    private static volatile List<ResourceLocation> rewritten = List.of();
    private static volatile List<ResourceLocation> skippedSubclasses = List.of();

    public static void rewrite(RecipeManager manager) {
        rewrite(manager, null);
    }

    public static void rewrite(RecipeManager manager, @Nullable HolderLookup.Provider registries) {
        synchronized (LOCK) {
            if (!ImmersiveApotheosis.adventureEnabled()) {
                rewritten = List.of();
                skippedSubclasses = List.of();
                return;
            }
            // Drop stale references to recipes no longer present in this RecipeManager generation.
            Map<SalvagingRecipe, ResourceLocation> currentMap = new IdentityHashMap<>();
            for (RecipeHolder<?> holder : manager.getRecipes()) {
                if (holder.value() instanceof SalvagingRecipe sr) {
                    currentMap.put(sr, holder.id());
                }
            }
            ORIGINALS.keySet().removeIf(r -> !currentMap.containsKey(r));

            boolean enabled = ServerConfig.get(ServerConfig.BINDING_LEATHER_SALVAGE)
                    && BuiltInRegistries.ITEM.containsKey(BINDING_LEATHER);

            if (!enabled) {
                boolean hadOriginals = !ORIGINALS.isEmpty();
                restoreAllLocked();
                if (hadOriginals) GENERATION.incrementAndGet();
                rewritten = List.of();
                skippedSubclasses = List.of();
                return;
            }

            List<ResourceLocation> changed = new ArrayList<>();
            List<ResourceLocation> skipped = new ArrayList<>();
            boolean anyMutated = false;
            for (Map.Entry<SalvagingRecipe, ResourceLocation> entry : currentMap.entrySet()) {
                SalvagingRecipe salvaging = entry.getKey();
                ResourceLocation recipeId = entry.getValue();
                if (overridesGetOutputs(salvaging.getClass())) {
                    if (yieldsLeather(salvaging.getOutputs())) {
                        skipped.add(recipeId);
                    }
                    continue;
                }
                if (!(salvaging instanceof SalvageOutputsAccessor accessor)) {
                    ImmersiveApotheosis.LOGGER.warn("SalvageOutputsAccessor mixin not applied; skipping leather salvage conversion");
                    break;
                }

                // Already converted in this generation: remain idempotent without overwriting original backup.
                if (ORIGINALS.containsKey(salvaging)) {
                    changed.add(recipeId);
                    continue;
                }

                List<SalvagingRecipe.OutputData> raw = accessor.immersiveapotheosis$getRawOutputs();
                if (raw == null || !yieldsLeather(raw)) continue;

                try {
                    List<SalvagingRecipe.OutputData> converted = convertOutputs(raw, registries);
                    ORIGINALS.put(salvaging, raw);
                    accessor.immersiveapotheosis$setOutputs(List.copyOf(converted));
                    changed.add(recipeId);
                    anyMutated = true;
                } catch (RuntimeException e) {
                    ImmersiveApotheosis.LOGGER.warn("Failed to convert leather output in salvaging recipe {}: {}",
                            recipeId, e.toString());
                }
            }

            rewritten = List.copyOf(changed);
            skippedSubclasses = List.copyOf(skipped);
            if (anyMutated) {
                GENERATION.incrementAndGet();
                ImmersiveApotheosis.LOGGER.info("Salvaging yields Binding Leather instead of leather in {} (gen {})",
                        changed, GENERATION.get());
            }
            if (!skipped.isEmpty() && anyMutated) {
                ImmersiveApotheosis.LOGGER.warn("Skipped custom SalvagingRecipe subclasses overriding getOutputs(): {}", skipped);
            }
        }
    }

    public static void clearOnStop() {
        synchronized (LOCK) {
            restoreAllLocked();
            ORIGINALS.clear();
            rewritten = List.of();
            skippedSubclasses = List.of();
        }
    }

    private static void restoreAllLocked() {
        for (Map.Entry<SalvagingRecipe, List<SalvagingRecipe.OutputData>> e : ORIGINALS.entrySet()) {
            if (e.getKey() instanceof SalvageOutputsAccessor accessor) {
                accessor.immersiveapotheosis$setOutputs(e.getValue());
            }
        }
        ORIGINALS.clear();
    }

    /** Recipes rewritten in the current generation, for reporting and tests. */
    public static List<ResourceLocation> rewritten() {
        return rewritten;
    }

    public static List<ResourceLocation> skippedSubclasses() {
        return skippedSubclasses;
    }

    public static long generation() {
        return GENERATION.get();
    }

    private static boolean overridesGetOutputs(Class<?> cls) {
        if (cls == SalvagingRecipe.class) return false;
        try {
            Method m = cls.getMethod("getOutputs");
            return m.getDeclaringClass() != SalvagingRecipe.class;
        } catch (NoSuchMethodException e) {
            return true;
        }
    }

    private static boolean yieldsLeather(List<SalvagingRecipe.OutputData> outputs) {
        for (SalvagingRecipe.OutputData output : outputs) {
            if (LEATHER.equals(BuiltInRegistries.ITEM.getKey(output.stack().getItem()))) {
                return true;
            }
        }
        return false;
    }

    static List<SalvagingRecipe.OutputData> convertOutputs(List<SalvagingRecipe.OutputData> outputs,
                                                           @Nullable HolderLookup.Provider registries) {
        DynamicOps<JsonElement> ops = registries != null ? RegistryOps.create(JsonOps.INSTANCE, registries) : JsonOps.INSTANCE;
        List<SalvagingRecipe.OutputData> out = new ArrayList<>(outputs.size());
        for (SalvagingRecipe.OutputData output : outputs) {
            if (!LEATHER.equals(BuiltInRegistries.ITEM.getKey(output.stack().getItem()))) {
                out.add(output);
                continue;
            }
            JsonElement json = SalvagingRecipe.OutputData.CODEC.encodeStart(ops, output)
                    .getOrThrow(msg -> new IllegalStateException("encode failed: " + msg));
            if (!replaceOutputStackItemOnly(json)) {
                throw new IllegalStateException("OutputData JSON did not contain stack.id == minecraft:leather");
            }
            // Validate full round-trip through Apotheosis's own OutputData.CODEC before installation.
            SalvagingRecipe.OutputData parsed = SalvagingRecipe.OutputData.CODEC.parse(ops, json)
                    .getOrThrow(msg -> new IllegalStateException("decode failed: " + msg));
            if (!BINDING_LEATHER.equals(BuiltInRegistries.ITEM.getKey(parsed.stack().getItem()))) {
                throw new IllegalStateException("Round-tripped stack item mismatch: " + parsed.stack());
            }
            out.add(parsed);
        }
        return out;
    }

    /**
     * Replaces ONLY {@code stack.id} (never recursing into {@code stack.components})
     * when it matches {@code minecraft:leather} exactly (§4.1 / D12).
     */
    private static boolean replaceOutputStackItemOnly(JsonElement root) {
        if (!(root instanceof JsonObject obj)) return false;
        JsonElement stackEl = obj.get("stack");
        if (!(stackEl instanceof JsonObject stackObj)) return false;
        JsonElement idEl = stackObj.get("id");
        if (idEl != null && idEl.isJsonPrimitive() && LEATHER.toString().equals(idEl.getAsString())) {
            stackObj.add("id", new JsonPrimitive(BINDING_LEATHER.toString()));
            return true;
        }
        return false;
    }

    private LeatherSalvage() {}
}
