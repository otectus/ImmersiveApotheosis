package com.otectus.immersiveapotheosis.station;

import javax.annotation.Nullable;

/**
 * Bounded, localized rejection and lifecycle reason codes.
 * Wire IDs follow the frozen §6.3 order starting at 0 (OK).
 */
public enum StationReason {
    OK("ok"),
    BUSY("busy"),
    NOT_OWNER("not_owner"),
    WRONG_HAND("wrong_hand"),
    EMPTY_HAND("empty_hand"),
    WRONG_ITEM("wrong_item"),
    INVALID_BASE("invalid_base"),
    BAD_GEM("bad_gem"),
    BAD_TWIN("bad_twin"),
    MAX_GEM("max_gem"),
    INVALID_MATERIAL("invalid_material"),
    CAP("cap"),
    NO_RECIPE("no_recipe"),
    NO_AFFIX("no_affix"),
    NO_ALTERNATIVE("no_alternative"),
    MAX_LEVEL("max_level"),
    NO_SOCKET("no_socket"),
    NO_GAIN("no_gain"),
    NO_NAME("no_name"),
    NO_GEMS("no_gems"),
    HIDDEN_GEMS("hidden_gems"),
    MISSING_MATERIAL("missing_material"),
    MISSING_SIGIL("missing_sigil"),
    MISSING_DUST("missing_dust"),
    LOW_LEVEL("low_level"),
    LOW_POINTS("low_points"),
    ROLE_FULL("role_full"),
    INVENTORY_FULL("inventory_full"),
    TRAY_FULL("tray_full"),
    CHANGED("changed"),
    STALE("stale"),
    EARLY("early"),
    LATE("late"),
    TOO_FAR("too_far"),
    BLOCKED("blocked"),
    DENIED("denied"),
    INTERRUPTED("interrupted"),
    DISABLED("disabled"),
    RELOADED("reloaded"),
    INVALID_DATA("invalid_data"),
    INCOMPATIBLE("incompatible"),
    OVERSIZED("oversized"),
    RECOVERY("recovery"),
    FAULT("fault"),
    NO_TARGET("no_target"),
    NO_CHOICE("no_choice"),
    INVALID_MODE("invalid_mode"),
    RELEASE_FIRST("release_first"),
    HOLD_STILL("hold_still"),
    EMPTY_OUTPUT("empty_output"),
    WORK_TIMEOUT("work_timeout");

    public final String id;

    StationReason(String id) {
        this.id = id;
    }

    public int wireId() {
        return ordinal();
    }

    public String translationKey() {
        return "station.immersive_apotheosis.reason." + id;
    }

    @Nullable
    public static StationReason byWireId(int id) {
        StationReason[] all = values();
        return id >= 0 && id < all.length ? all[id] : null;
    }
}
