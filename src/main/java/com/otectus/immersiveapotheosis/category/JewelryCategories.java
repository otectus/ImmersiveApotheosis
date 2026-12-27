package com.otectus.immersiveapotheosis.category;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apothic_attributes.api.ALObjects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Apotheosis loot categories for Immersive Jewelry's four forms ({@code immersive_apotheosis:ring} and so on), so
 * jewelry reforges, sockets and salvages like gear and affix and gem data can target it.
 *
 * <p>Registered into {@link Apoth.BuiltInRegs#LOOT_CATEGORY} via {@link DeferredRegister} before affix/gem data loads
 * even when Immersive Jewelry is absent, while predicates match only enabled, resolved, active forms (§4.1).
 * Proxy slot group is {@link ALObjects.EquipmentSlotGroups#LEGS}, scoped exclusively via {@code JewelryModifierMixin}
 * so unrelated mods' LEGS modifiers remain untouched.
 */
public final class JewelryCategories {
    public enum Form {
        RING("ring", ServerConfig.JEWELRY_RINGS),
        AMULET("amulet", ServerConfig.JEWELRY_AMULETS),
        BRACELET("bracelet", ServerConfig.JEWELRY_BRACELETS),
        CIRCLET("circlet", ServerConfig.JEWELRY_CIRCLETS);

        public final String id;
        private final ModConfigSpec.BooleanValue enabled;
        private volatile Item item;
        private volatile boolean resolved;

        Form(String id, ModConfigSpec.BooleanValue enabled) {
            this.id = id;
            this.enabled = enabled;
        }

        /** Immersive Jewelry's item for this form, or null when Immersive Jewelry is not installed. */
        @Nullable
        public Item item() {
            if (!resolved) {
                ResourceLocation key = ResourceLocation.fromNamespaceAndPath("immersive_jewelry", id);
                item = BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.get(key) : null;
                resolved = true;
            }
            return item;
        }

        public boolean enabled() {
            return ImmersiveApotheosis.adventureEnabled()
                    && BridgeBootstrap.status().get("immersive_jewelry") != BridgeBootstrap.Status.FAILED
                    && ServerConfig.get(ServerConfig.JEWELRY_ENABLED)
                    && ServerConfig.get(enabled);
        }
    }

    public static final DeferredRegister<LootCategory> LOOT_CATEGORIES =
            DeferredRegister.create(Apoth.BuiltInRegs.LOOT_CATEGORY, ImmersiveApotheosis.MOD_ID);

    private static final Map<Form, DeferredHolder<LootCategory, LootCategory>> HOLDERS = new EnumMap<>(Form.class);

    static {
        for (Form form : Form.values()) {
            DeferredHolder<LootCategory, LootCategory> holder = LOOT_CATEGORIES.register(
                    form.id,
                    () -> new LootCategory(stack -> form.enabled() && is(stack, form), ALObjects.EquipmentSlotGroups.LEGS)
            );
            HOLDERS.put(form, holder);
        }
    }

    public static void register(IEventBus modBus) {
        LOOT_CATEGORIES.register(modBus);
    }

    /** The piece's form whatever the config says, or null for anything that is not Immersive Jewelry. */
    @Nullable
    public static Form formOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        for (Form form : Form.values()) {
            if (is(stack, form)) return form;
        }
        return null;
    }

    private static boolean is(ItemStack stack, Form form) {
        Item item = form.item();
        return item != null && stack.is(item);
    }

    public static boolean isJewelry(LootCategory category) {
        if (category == null) return false;
        for (DeferredHolder<LootCategory, LootCategory> holder : HOLDERS.values()) {
            if (holder.isBound() && holder.get() == category) return true;
        }
        return false;
    }

    @Nullable
    public static LootCategory categoryOf(Form form) {
        DeferredHolder<LootCategory, LootCategory> holder = HOLDERS.get(form);
        return (holder != null && holder.isBound()) ? holder.get() : null;
    }

    public static Map<Form, LootCategory> categories() {
        Map<Form, LootCategory> resolved = new EnumMap<>(Form.class);
        for (Map.Entry<Form, DeferredHolder<LootCategory, LootCategory>> e : HOLDERS.entrySet()) {
            if (e.getValue().isBound()) {
                resolved.put(e.getKey(), e.getValue().get());
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    private JewelryCategories() {}
}
