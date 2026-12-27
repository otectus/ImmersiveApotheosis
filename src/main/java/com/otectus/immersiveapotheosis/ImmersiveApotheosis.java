package com.otectus.immersiveapotheosis;

import com.mojang.logging.LogUtils;
import com.otectus.immersiveapotheosis.api.ImmersiveApotheosisAPI;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.category.JewelryCategories;
import com.otectus.immersiveapotheosis.category.JewelryGemBonuses;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.network.ModNetwork;
import com.otectus.immersiveapotheosis.network.StationWorkHandler;
import com.otectus.immersiveapotheosis.world.StationBlockEntities;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(ImmersiveApotheosis.MOD_ID)
public class ImmersiveApotheosis {
    public static final String MOD_ID = "immersive_apotheosis";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ImmersiveApotheosis(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        StationBlockEntities.register(modBus);
        // Register jewelry loot categories on Apoth.BuiltInRegs.LOOT_CATEGORY before affix/gem data loads.
        JewelryCategories.register(modBus);
        modBus.addListener(ModNetwork::register);
        modBus.addListener(this::commonSetup);
        modBus.addListener(ImmersiveApotheosisAPI::processIMC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            StationWorkHandler.bootstrap();
            if (!adventureEnabled()) {
                LOGGER.info("Apotheosis is not loaded; skipping Adventure gem bonuses and bridges");
                BridgeBootstrap.markAdventureDisabled();
                return;
            }
            JewelryGemBonuses.register();
            BridgeBootstrap.commonSetup();
            com.otectus.immersiveapotheosis.station.StationBootstrap.registerAdapters();
        });
    }

    /**
     * In Apotheosis 8.x (1.21.1), Apotheosis itself IS the Adventure/Loot/Affix/Gem mod (Spawners and
     * Enchanting are standalone companion mods), so Adventure mechanics are active whenever Apotheosis is loaded.
     */
    public static boolean adventureEnabled() {
        try {
            ModList list = ModList.get();
            return list == null || list.isLoaded("apotheosis");
        } catch (Throwable t) {
            return true;
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
