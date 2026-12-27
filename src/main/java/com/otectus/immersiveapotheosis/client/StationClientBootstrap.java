package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.scene.AugmentScene;
import com.otectus.immersiveapotheosis.client.scene.CuttingScene;
import com.otectus.immersiveapotheosis.client.scene.ReforgeScene;
import com.otectus.immersiveapotheosis.client.scene.SalvageScene;
import com.otectus.immersiveapotheosis.client.scene.SocketScene;
import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Client-only scene registration for all six hands-on stations.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class StationClientBootstrap {

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ReforgeScene.register();
            SalvageScene.register();
            CuttingScene.register();
            AugmentScene.register();
            StationScene.registerFamilyRenderer(StationKind.SOCKETING, SocketScene.INSTANCE);
        });
    }

    private StationClientBootstrap() {}
}
