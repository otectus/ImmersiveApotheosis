package com.otectus.immersiveapotheosis.client.compat.jade;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.StationCache;
import com.otectus.immersiveapotheosis.client.StationHints;
import com.otectus.immersiveapotheosis.client.StationHud;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/**
 * Client-only Jade block component provider (§4.3).
 * Reads ONLY {@link StationCache} public views and local owner views via {@link BlockAccessor#getPosition()};
 * NEVER fetches server NBT or exposes another player's private quote.
 */
public final class StationJadeProvider implements IBlockComponentProvider {
    public static final StationJadeProvider INSTANCE = new StationJadeProvider();
    public static final ResourceLocation UID = ImmersiveApotheosis.id("station_info");

    private StationJadeProvider() {}

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (ClientConfig.get(ClientConfig.DISCOVERY) == ClientConfig.DiscoveryMode.HUD) return;
        StationKind kind = StationHosts.kindOf(accessor.getBlockState());
        if (kind == null || !StationCache.rules().isStationActive(kind)) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        BlockPos pos = accessor.getPosition();

        StationViewS2C pv = StationCache.getPublicView(mc.level, pos);
        OwnerViewS2C ov = StationCache.ownerViewFor(mc.level.dimension().location(), pos);

        // The owner card handles quotes, consent and retrieval even when discovery is off.
        if (ov != null || com.otectus.immersiveapotheosis.client.StationClient.isEngaged()
                || com.otectus.immersiveapotheosis.client.StationInput.isDetailsHeld()
                || !ClientConfig.get(ClientConfig.SHOW_HINTS)) return;
        tooltip.add(StationHints.approachPrompt(kind, pv, null, null).copy().withStyle(ChatFormatting.GRAY));
        StationHud.markJadeContributed(mc.level.getGameTime());
    }
}
