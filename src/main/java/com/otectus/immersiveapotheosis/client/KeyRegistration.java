package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/** Registers all remappable station key bindings (mod bus, client only). */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class KeyRegistration {
    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        for (KeyMapping key : StationInput.ALL_KEYS) {
            event.register(key);
        }
    }

    private KeyRegistration() {}
}
