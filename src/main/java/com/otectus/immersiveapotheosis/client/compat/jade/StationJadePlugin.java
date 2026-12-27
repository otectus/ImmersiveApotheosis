package com.otectus.immersiveapotheosis.client.compat.jade;

import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * Optional client-only Jade plugin (§4.3).
 * Jade scans and loads {@code @WailaPlugin} classes on both physical sides, so this entry class
 * references no client-only types and delegates {@link #registerClient} to {@link StationJadeClient}.
 */
@WailaPlugin
public final class StationJadePlugin implements IWailaPlugin {

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        StationJadeClient.register(registration);
    }
}
