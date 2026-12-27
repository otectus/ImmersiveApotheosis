package com.otectus.immersiveapotheosis.client.compat.jade;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.StationCache;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationHud;
import com.otectus.immersiveapotheosis.client.StationInput;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableBlock;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableBlock;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableBlock;
import dev.shadowsoffire.apotheosis.adventure.socket.gem.cutting.GemCuttingBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.SmithingTableBlock;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IWailaClientRegistration;

/**
 * Client-only Jade registration helper isolated from {@link StationJadePlugin} so Jade's server-side
 * {@code @WailaPlugin} discovery can load {@link StationJadePlugin} without touching client classes.
 */
final class StationJadeClient {
    private StationJadeClient() {}

    static void register(IWailaClientRegistration registration) {
        if (!ImmersiveApotheosis.adventureEnabled()) return;
        // Skipping our component alone still leaves Jade's default block label over the release cue.
        // Returning true cancels this frame only. Keep Jade discovery on idle tables in AUTO/JADE.
        registration.addBeforeRenderCallback((tooltip, bounds, graphics, target, colors) -> {
            var level = Minecraft.getInstance().level;
            if (level == null) return false;
            if (StationClient.isWorking() || StationClient.isArming()) return true;
            if (!(target instanceof BlockAccessor block)) return false;
            var kind = StationHosts.kindOf(block.getBlockState());
            if (kind == null) return false;
            var pos = block.getPosition();
            var view = StationCache.getPublicView(level, pos);
            if (!StationCache.rules().isStationActive(kind) && view == null) return false;
            return StationCache.ownerViewFor(level.dimension().location(), pos) != null
                    || StationHud.hasNotice(pos) || StationInput.isDetailsHeld()
                    || view != null && (view.phase() == StationRecord.Phase.OUTPUT
                    || view.phase() == StationRecord.Phase.RECOVERY)
                    || ClientConfig.get(ClientConfig.SHOW_HINTS)
                    && ClientConfig.get(ClientConfig.DISCOVERY) == ClientConfig.DiscoveryMode.HUD;
        });
        registration.registerBlockComponent(StationJadeProvider.INSTANCE, ReforgingTableBlock.class);
        registration.registerBlockComponent(StationJadeProvider.INSTANCE, SalvagingTableBlock.class);
        registration.registerBlockComponent(StationJadeProvider.INSTANCE, GemCuttingBlock.class);
        registration.registerBlockComponent(StationJadeProvider.INSTANCE, AugmentingTableBlock.class);
        registration.registerBlockComponent(StationJadeProvider.INSTANCE, SmithingTableBlock.class);
    }
}
