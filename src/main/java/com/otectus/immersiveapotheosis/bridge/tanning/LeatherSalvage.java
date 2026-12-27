package com.otectus.immersiveapotheosis.bridge.tanning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.mixin.SalvageOutputsAccessor;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingRecipe;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Converts vanilla leather salvage outputs into {@code immersive_tanning:binding_leather} in place via
 * {@link SalvageOutputsAccessor} without replacing recipes in {@link RecipeManager} (§4.1 / D12).
 *
 * <p>Preserves recipe subclasses, priority, IDs, inputs, unrelated outputs, {@code stack.nbt}, {@code cap_nbt},
 * and min/max ranges. Only rewrites {@code stack.item} when its exact registry ID is {@code minecraft:leather}.
 * Retains original output lists per generation for clean restoration if toggled off, and skips custom subclasses
 * overriding {@code getOutputs()} with a single diagnostic warning.
 */
public final class LeatherSalvage {
    static final ResourceLocation LEATHER = ResourceLocation.tryParse("minecraft:leather");
    static final ResourceLocation BINDING_LEATHER = ResourceLocation.tryParse("immersive_tanning:binding_leather");

    private static final Object LOCK = new Object();
    private static final Map<SalvagingRecipe, List<SalvagingRecipe.OutputData>> ORIGINALS = new IdentityHashMap<>();
    private static final AtomicLong GENERATION = new AtomicLong(0L);

    private static volatile List<ResourceLocation> rewritten = List.of();
    private static volatile List<ResourceLocation> skippedSubclasses = List.of();

    public static void rewrite(RecipeManager manager) {
        synchronized (LOCK) {
            if (!ImmersiveApotheosis.adventureEnabled()) {
                rewritten = List.of();
                skippedSubclasses = List.of();
                return;
            }
            // Drop stale references to recipes no longer present in this RecipeManager generation.
            java.util.Set<SalvagingRecipe> currentSet = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Recipe<?> r : manager.getRecipes()) {
                if (r instanceof SalvagingRecipe sr) currentSet.add(sr);
            }
            ORIGINALS.keySet().removeIf(r -> !currentSet.contains(r));

            boolean enabled = ServerConfig.get(ServerConfig.BINDING_LEATHER_SALVAGE)
                    && BINDING_LEATHER != null && ForgeRegistries.ITEMS.containsKey(BINDING_LEATHER);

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
            for (SalvagingRecipe salvaging : currentSet) {
                if (overridesGetOutputs(salvaging.getClass())) {
                    if (yieldsLeather(salvaging.getOutputs())) {
                        skipped.add(salvaging.getId());
                    }
                    continue;
                }
                if (!(salvaging instanceof SalvageOutputsAccessor accessor)) {
                    ImmersiveApotheosis.LOGGER.warn("SalvageOutputsAccessor mixin not applied; skipping leather salvage conversion");
                    break;
                }

                // Already converted in this generation: remain idempotent without overwriting original backup.
                if (ORIGINALS.containsKey(salvaging)) {
                    changed.add(salvaging.getId());
                    continue;
                }

                List<SalvagingRecipe.OutputData> raw = accessor.immersiveapotheosis$getRawOutputs();
                if (raw == null || !yieldsLeather(raw)) continue;

                try {
                    List<SalvagingRecipe.OutputData> converted = convertOutputs(raw);
                    ORIGINALS.put(salvaging, raw);
                    accessor.immersiveapotheosis$setOutputs(List.copyOf(converted));
                    changed.add(salvaging.getId());
                    anyMutated = true;
                } catch (RuntimeException e) {
                    ImmersiveApotheosis.LOGGER.warn("Failed to convert leather output in salvaging recipe {}: {}",
                            salvaging.getId(), e.toString());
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
            if (LEATHER != null && LEATHER.equals(ForgeRegistries.ITEMS.getKey(output.getStack().getItem()))) {
                return true;
            }
        }
        return false;
    }

    static List<SalvagingRecipe.OutputData> convertOutputs(List<SalvagingRecipe.OutputData> outputs) {
        List<SalvagingRecipe.OutputData> out = new ArrayList<>(outputs.size());
        for (SalvagingRecipe.OutputData output : outputs) {
            if (LEATHER == null || !LEATHER.equals(ForgeRegistries.ITEMS.getKey(output.getStack().getItem()))) {
                out.add(output);
                continue;
            }
            JsonElement json = SalvagingRecipe.OutputData.CODEC.encodeStart(JsonOps.INSTANCE, output)
                    .getOrThrow(false, msg -> { throw new IllegalStateException("encode failed: " + msg); });
            if (!replaceOutputStackItemOnly(json)) {
                throw new IllegalStateException("OutputData JSON did not contain stack.item == minecraft:leather");
            }
            // Validate full round-trip through Apotheosis's own OutputData.CODEC before installation.
            SalvagingRecipe.OutputData parsed = SalvagingRecipe.OutputData.CODEC.parse(JsonOps.INSTANCE, json)
                    .getOrThrow(false, msg -> { throw new IllegalStateException("decode failed: " + msg); });
            if (!BINDING_LEATHER.equals(ForgeRegistries.ITEMS.getKey(parsed.getStack().getItem()))) {
                throw new IllegalStateException("Round-tripped stack item mismatch: " + parsed.getStack());
            }
            out.add(parsed);
        }
        return out;
    }

    /**
     * Replaces ONLY {@code stack.item} (never recursing into {@code stack.nbt} or {@code cap_nbt})
     * when it matches {@code minecraft:leather} exactly (§4.1 / D12).
     */
    private static boolean replaceOutputStackItemOnly(JsonElement root) {
        if (!(root instanceof JsonObject obj)) return false;
        JsonElement stackEl = obj.get("stack");
        if (!(stackEl instanceof JsonObject stackObj)) return false;
        JsonElement itemEl = stackObj.get("item");
        if (itemEl != null && itemEl.isJsonPrimitive() && LEATHER.toString().equals(itemEl.getAsString())) {
            stackObj.add("item", new JsonPrimitive(BINDING_LEATHER.toString()));
            return true;
        }
        return false;
    }

    private LeatherSalvage() {}
}
