package com.otectus.immersiveapotheosis.category;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import dev.shadowsoffire.apotheosis.adventure.event.GetItemSocketsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Item-level rules for jewelry in Apotheosis: enforces the effective socket cap.
 * Proxy {@code EquipmentSlot.LEGS} modifiers from Apotheosis are scoped out cleanly via {@code JewelryModifierMixin}
 * rather than clearing all mods' LEGS modifiers (§4.1 / D13).
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class JewelryRules {

    /** After every other listener (the craft floors included): jewelry never exceeds its socket cap. Idempotent. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void capSockets(GetItemSocketsEvent event) {
        if (!ImmersiveApotheosis.adventureEnabled()) return;
        JewelryCategories.Form form = JewelryCategories.formOf(event.getStack());
        if (form == null || !form.enabled()) return;
        int cap = ServerConfig.get(ServerConfig.JEWELRY_MAX_SOCKETS);
        if (event.getSockets() > cap) event.setSockets(cap);
    }

    private JewelryRules() {}
}
