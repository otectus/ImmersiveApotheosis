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
import dev.shadowsoffire.apotheosis.Apotheosis;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(ImmersiveApotheosis.MOD_ID)
public class ImmersiveApotheosis {
    public static final String MOD_ID = "immersive_apotheosis";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ImmersiveApotheosis() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        StationBlockEntities.register(modBus);
        modBus.addListener(this::commonSetup);
        modBus.addListener(ImmersiveApotheosisAPI::processIMC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            ModNetwork.register();
            StationWorkHandler.bootstrap();
            if (!adventureEnabled()) {
                LOGGER.info("Apotheosis Adventure module is disabled; skipping Adventure categories, gem bonuses and bridges");
                BridgeBootstrap.markAdventureDisabled();
                return;
            }
            // Before any affix or gem data loads; independent of the sister mods (see JewelryCategories).
            JewelryCategories.register();
            JewelryGemBonuses.register();
            BridgeBootstrap.commonSetup();
            com.otectus.immersiveapotheosis.station.StationBootstrap.registerAdapters();
        });
    }

    public static boolean adventureEnabled() {
        try {
            return Apotheosis.enableAdventure;
        } catch (Throwable t) {
            return false;
        }
    }

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }
}
