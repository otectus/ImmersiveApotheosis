package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.Station;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Stable identity for the six supported hands-on station hosts.
 * Wire IDs 0..5 are frozen; never serialize Java ordinals to world saves (use {@link #id}).
 */
public enum StationKind {
    SIMPLE_REFORGING(0, "simple_reforging", Station.REFORGING, 12.0, 12.10, true),
    REFORGING(1, "reforging", Station.REFORGING, 12.0, 12.10, true),
    SALVAGING(2, "salvaging", Station.SALVAGING, 16.0, 16.10, true),
    GEM_CUTTING(3, "gem_cutting", Station.GEM_CUTTING, 16.0, 16.10, false),
    AUGMENTING(4, "augmenting", null, 12.0, 12.10, true),
    SOCKETING(5, "socketing", Station.SOCKETING, 16.0, 16.10, false);

    public final int wireId;
    public final String id;
    public final ResourceLocation resourceId;
    @Nullable public final Station legacyStation;
    /** Top-face interaction plane height H in model units (0..16). */
    public final double surfaceHeight;
    /** Visible inlay height D in model units. */
    public final double inlayHeight;
    /** True for Apotheosis native BE hosts; false for retrofit StationBlockEntity hosts. */
    public final boolean nativeTile;

    private static final StationKind[] BY_WIRE = new StationKind[6];
    static {
        for (StationKind k : values()) BY_WIRE[k.wireId] = k;
    }

    StationKind(int wireId, String id, @Nullable Station legacyStation,
                double surfaceHeight, double inlayHeight, boolean nativeTile) {
        this.wireId = wireId;
        this.id = id;
        this.resourceId = ImmersiveApotheosis.id(id);
        this.legacyStation = legacyStation;
        this.surfaceHeight = surfaceHeight;
        this.inlayHeight = inlayHeight;
        this.nativeTile = nativeTile;
    }

    @Nullable
    public static StationKind byWireId(int id) {
        return id >= 0 && id < BY_WIRE.length ? BY_WIRE[id] : null;
    }

    @Nullable
    public static StationKind byName(@Nullable String name) {
        if (name == null || name.isEmpty()) return null;
        for (StationKind k : values()) {
            if (k.id.equals(name)) return k;
        }
        return null;
    }

    public int bitMask() {
        return 1 << wireId;
    }

    public String translationKey() {
        return "station.immersive_apotheosis.kind." + id;
    }
}
