package com.otectus.immersiveapotheosis.config;

import com.otectus.immersiveapotheosis.world.StationKind;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gameplay configuration, per world ({@code serverconfig/immersive_apotheosis-server.toml}) and synced via RulesS2C.
 * Every read goes through a helper that falls back to the default while no world is loaded and guards against non-finite doubles.
 */
public final class ServerConfig {
    public static final ForgeConfigSpec SPEC;

    public enum TriState { INHERIT, ON, OFF }
    public enum ReforgeFailureCost { DUST_AND_LEVELS, FULL, NONE }
    public enum CuttingFailureCost { BOTH, DUST, MATERIALS, NONE }

    // sockets
    public static final ForgeConfigSpec.BooleanValue SOCKET_FLOORS;
    public static final ForgeConfigSpec.IntValue FINE_SOCKET_FLOOR;
    public static final ForgeConfigSpec.IntValue MASTERWORK_SOCKET_FLOOR;
    public static final ForgeConfigSpec.BooleanValue SOCKETS_FROM_SMITHING;
    public static final ForgeConfigSpec.BooleanValue SOCKETS_FROM_TANNING;
    public static final ForgeConfigSpec.BooleanValue SOCKETS_FROM_JEWELRY;

    // smithing & tanning
    public static final ForgeConfigSpec.BooleanValue REFUSE_SOCKETED_MELTING;
    public static final ForgeConfigSpec.BooleanValue BINDING_LEATHER_SALVAGE;

    // jewelry
    public static final ForgeConfigSpec.BooleanValue JEWELRY_ENABLED;
    public static final ForgeConfigSpec.BooleanValue JEWELRY_RINGS;
    public static final ForgeConfigSpec.BooleanValue JEWELRY_AMULETS;
    public static final ForgeConfigSpec.BooleanValue JEWELRY_BRACELETS;
    public static final ForgeConfigSpec.BooleanValue JEWELRY_CIRCLETS;
    public static final ForgeConfigSpec.ConfigValue<String> JEWELRY_MAX_RARITY;
    public static final ForgeConfigSpec.DoubleValue JEWELRY_AFFIX_VALUE_MULTIPLIER;
    public static final ForgeConfigSpec.DoubleValue JEWELRY_GEM_VALUE_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue JEWELRY_MAX_SOCKETS;
    public static final ForgeConfigSpec.IntValue JEWELRY_MAX_ACTIVE_AFFIXES;

    // stations switches
    public static final ForgeConfigSpec.BooleanValue PERFORMED_SALVAGING;
    public static final ForgeConfigSpec.BooleanValue PERFORMED_SOCKETING;
    public static final ForgeConfigSpec.BooleanValue PERFORMED_GEM_CUTTING;
    public static final ForgeConfigSpec.BooleanValue PERFORMED_REFORGING;
    public static final ForgeConfigSpec.EnumValue<TriState> PERFORMED_SIMPLE_REFORGING;
    public static final ForgeConfigSpec.BooleanValue PERFORMED_AUGMENTING;
    public static final ForgeConfigSpec.EnumValue<TriState> PERFORMED_SIGILS;

    // stations eligibility & timing
    public static final ForgeConfigSpec.BooleanValue CREATIVE_BYPASS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_PERMISSION_BYPASS;
    public static final ForgeConfigSpec.DoubleValue TIMING_WINDOW_MULTIPLIER;
    public static final ForgeConfigSpec.IntValue SESSION_GRACE_SECONDS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_FOCUS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_TOGGLE_HOLD;
    public static final ForgeConfigSpec.DoubleValue MAX_REACH;
    public static final ForgeConfigSpec.IntValue COUNT_IN_TICKS;
    public static final ForgeConfigSpec.IntValue IDLE_SECONDS;
    public static final ForgeConfigSpec.IntValue OWNER_PROTECTION_SECONDS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_OUTPUT_EXTRACTION;

    // stations economy
    public static final ForgeConfigSpec.IntValue SALVAGE_MIN_OUTPUTS;
    public static final ForgeConfigSpec.BooleanValue SHORT_SALVAGE;
    public static final ForgeConfigSpec.DoubleValue REFORGE_FRAYED_RETENTION;
    public static final ForgeConfigSpec.DoubleValue REFORGE_WEAK_RETENTION;
    public static final ForgeConfigSpec.EnumValue<ReforgeFailureCost> REFORGE_FAILURE_COST;
    public static final ForgeConfigSpec.EnumValue<CuttingFailureCost> CUTTING_FAILURE_COST;
    public static final ForgeConfigSpec.DoubleValue CUTTING_PERFECT_DUST_REFUND;
    public static final ForgeConfigSpec.IntValue SOCKETING_FAILURE_DURABILITY;

    // per-station difficulty tolerances
    public static final ForgeConfigSpec.DoubleValue DIFF_SIMPLE_REFORGING;
    public static final ForgeConfigSpec.DoubleValue DIFF_REFORGING;
    public static final ForgeConfigSpec.DoubleValue DIFF_SALVAGING;
    public static final ForgeConfigSpec.DoubleValue DIFF_GEM_CUTTING;
    public static final ForgeConfigSpec.DoubleValue DIFF_AUGMENTING;
    public static final ForgeConfigSpec.DoubleValue DIFF_SOCKETING;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Master craftsmanship leaves room for gems: player-made Fine and Masterwork work always has at least",
                "this many sockets. A floor, never a bonus: reforging and Sigils of Socketing still work as usual, and",
                "floor sockets count toward the sigil maximum. Loot and villager work have no maker and get no floor.").push("sockets");
        SOCKET_FLOORS = b.define("enabled", true);
        FINE_SOCKET_FLOOR = b.comment("Sockets guaranteed for Fine work (Jewelry: Fine and Exceptional).")
                .defineInRange("fineFloor", 1, 0, 3);
        MASTERWORK_SOCKET_FLOOR = b.comment("Sockets guaranteed for Masterwork.").defineInRange("masterworkFloor", 2, 0, 3);
        SOCKETS_FROM_SMITHING = b.comment("Immersive Smithing: pieces with a Maker's Mark that are not Faulty.")
                .define("smithing", true);
        SOCKETS_FROM_TANNING = b.comment("Immersive Tanning: leatherwork made by a player at the bench.").define("tanning", true);
        SOCKETS_FROM_JEWELRY = b.comment("Immersive Jewelry: pieces with a jeweler's name (needs jewelry categories).")
                .define("jewelry", true);
        b.pop();

        b.push("smithing");
        REFUSE_SOCKETED_MELTING = b.comment("The Smith's Forge refuses gear with socketed gems, which melting would destroy.",
                        "Players pry the gems out first with a Sigil of Withdrawal.")
                .define("refuseSocketedMelting", true);
        b.pop();

        b.push("tanning");
        BINDING_LEATHER_SALVAGE = b.comment("Salvaging recipes that yield vanilla leather yield Binding Leather instead,",
                        "so every route to leather still ends at the Tanner's Rack.")
                .define("bindingLeatherSalvage", true);
        b.pop();

        b.comment("Immersive Jewelry pieces take Apotheosis affixes and gems: they reforge, socket and salvage like gear, and",
                "worn pieces apply them through Jewelry's own rules (a broken piece is inert, and only as many pieces of a form",
                "count as Jewelry allows). Defaults budget for five jewelry slots; 1.0 multipliers give gear parity.").push("jewelry");
        JEWELRY_ENABLED = b.comment("Master switch. Off: jewelry has no Apotheosis category, so no affixes, sockets or gems.")
                .define("enabled", true);
        JEWELRY_RINGS = b.define("rings", true);
        JEWELRY_AMULETS = b.define("amulets", true);
        JEWELRY_BRACELETS = b.define("bracelets", true);
        JEWELRY_CIRCLETS = b.define("circlets", true);
        JEWELRY_MAX_RARITY = b.comment("Worn jewelry counts as at most this rarity: a higher-rarity piece's affixes take this",
                        "rarity's values. An Apotheosis rarity id.")
                .define("maxRarity", "apotheosis:epic");
        JEWELRY_AFFIX_VALUE_MULTIPLIER = b.comment("Scales the attribute values of worn jewelry's affixes.")
                .defineInRange("affixValueMultiplier", 0.5, 0.0, 2.0);
        JEWELRY_GEM_VALUE_MULTIPLIER = b.comment("Scales the attribute values of gems socketed in worn jewelry.")
                .defineInRange("gemValueMultiplier", 0.5, 0.0, 2.0);
        JEWELRY_MAX_SOCKETS = b.comment("The most sockets a jewelry piece can have, whatever rolled or was added.")
                .defineInRange("maxSockets", 1, 0, 3);
        JEWELRY_MAX_ACTIVE_AFFIXES = b.comment("How many of a piece's affixes act when worn; the rest are dormant (shown in the tooltip).")
                .defineInRange("maxActiveAffixes", 2, 0, 8);
        b.pop();

        b.comment("Apotheosis's stations, performed hands-on in the world. Apotheosis still decides what is rolled;",
                "your skill decides how well it lands, never beyond Apotheosis's own bounds.").push("stations");
        PERFORMED_SALVAGING = b.comment("Salvaging Table: hands-on dismantling inside Apotheosis's own count range.")
                .define("salvaging", true);
        PERFORMED_SOCKETING = b.comment("Socketing at the smithing table: hands-on setting; a failed setting keeps the gem.")
                .define("socketing", true);
        PERFORMED_GEM_CUTTING = b.comment("Gem Cutting Table: Stable or better upgrades the gem; a failed cut keeps both gems.")
                .define("gemCutting", true);
        PERFORMED_REFORGING = b.comment("Reforging Table: a weaker performance keeps the rolled affixes at lower values.")
                .define("reforging", true);
        PERFORMED_SIMPLE_REFORGING = b.comment("Simple Reforging Table: INHERIT follows reforging, ON/OFF overrides it.")
                .defineEnum("simpleReforging", TriState.INHERIT);
        PERFORMED_AUGMENTING = b.comment("Augmenting Table: hands-on affix upgrade and reroll ritual.")
                .define("augmenting", true);
        PERFORMED_SIGILS = b.comment("Hands-on sigils at the smithing table (add sockets, withdrawal, unnaming): INHERIT follows socketing.")
                .defineEnum("sigils", TriState.INHERIT);

        CREATIVE_BYPASS = b.comment("Creative players confirm stations without the work gesture.").define("creativeBypass", false);
        ALLOW_PERMISSION_BYPASS = b.comment("Players with immersive_apotheosis.bypass_performances confirm stations without the work gesture.")
                .define("allowPermissionBypass", true);
        TIMING_WINDOW_MULTIPLIER = b.comment("Crafting assistance multiplier (0.5..2.0): above 1 widens spatial, pressure, heat and alignment tolerances.")
                .defineInRange("timingWindowMultiplier", 1.0, 0.5, 2.0);
        SESSION_GRACE_SECONDS = b.comment("Cumulative seconds of network starvation grace before interrupting active work.")
                .defineInRange("sessionGraceSeconds", 5, 1, 30);
        ALLOW_FOCUS = b.comment("Permit optional SHOULDER/CINEMATIC station camera focus on clients.").define("allowFocus", true);
        ALLOW_TOGGLE_HOLD = b.comment("Permit client toggle-hold accessibility mode during active work.").define("allowToggleHold", true);
        MAX_REACH = b.comment("Maximum server interaction reach to a station mark in blocks (also capped by player block reach).")
                .defineInRange("maxReach", 4.5, 1.0, 8.0);
        COUNT_IN_TICKS = b.comment("Arming count-in duration in server ticks before final bind press is accepted (0..100).")
                .defineInRange("countInTicks", 40, 0, 100);
        IDLE_SECONDS = b.comment("Idle staging lease duration in seconds before releasing claim.").defineInRange("idleSeconds", 30, 5, 300);
        OWNER_PROTECTION_SECONDS = b.comment("Seconds after interruption that only the owner (or op) can collect results/items (0..3600).")
                .defineInRange("ownerProtectionSeconds", 60, 0, 3600);
        ALLOW_OUTPUT_EXTRACTION = b.comment("Allow hoppers/pipes to extract unlocked settled salvage output slots 1..6 (insertion is always blocked).")
                .define("allowOutputExtraction", false);

        SALVAGE_MIN_OUTPUTS = b.comment("Batches whose summed maxima are below this threshold use the short physical sever gesture when shortSalvage is enabled.")
                .defineInRange("salvageMinOutputs", 4, 0, 64);
        SHORT_SALVAGE = b.comment("Enable the physical single-sever gesture for batches below salvageMinOutputs (off = full salvage for all batches).")
                .define("shortSalvage", true);
        REFORGE_FRAYED_RETENTION = b.comment("A Frayed reforge keeps this share of each affix's roll within its rarity's range.")
                .defineInRange("reforgeFrayedRetention", 0.75, 0.0, 1.0);
        REFORGE_WEAK_RETENTION = b.comment("A Weak reforge keeps this share (clamped to <= reforgeFrayedRetention).")
                .defineInRange("reforgeWeakRetention", 0.45, 0.0, 1.0);
        REFORGE_FAILURE_COST = b.comment("Legacy key retained for config compatibility. In 1.2.0 bound hands-on reforges always spend the full native cost (FULL).")
                .defineEnum("reforgeFailureCost", ReforgeFailureCost.FULL);
        CUTTING_FAILURE_COST = b.comment("A failed cut keeps both gems and consumes: BOTH gem dust and materials, DUST, MATERIALS or NONE.")
                .defineEnum("gemCuttingFailureCost", CuttingFailureCost.BOTH);
        CUTTING_PERFECT_DUST_REFUND = b.comment("Share of actual debited gem dust returned on a Perfect cut.")
                .defineInRange("gemCuttingPerfectDustRefund", 0.5, 0.0, 1.0);
        SOCKETING_FAILURE_DURABILITY = b.comment("Maximum durability a failed gem setting wears on the base item (never breaks the item; 0 = free).")
                .defineInRange("socketingFailureDurability", 0, 0, 1000);
        b.pop();

        b.comment("Per-station physical tolerance multipliers (0.5..2.0). Higher widens tolerances; never changes costs, seeds or rarities.").push("difficulty");
        DIFF_SIMPLE_REFORGING = b.defineInRange("simpleReforging", 1.0, 0.5, 2.0);
        DIFF_REFORGING = b.defineInRange("reforging", 1.0, 0.5, 2.0);
        DIFF_SALVAGING = b.defineInRange("salvaging", 1.0, 0.5, 2.0);
        DIFF_GEM_CUTTING = b.defineInRange("gemCutting", 1.0, 0.5, 2.0);
        DIFF_AUGMENTING = b.defineInRange("augmenting", 1.0, 0.5, 2.0);
        DIFF_SOCKETING = b.defineInRange("socketing", 1.0, 0.5, 2.0);
        b.pop();

        SPEC = b.build();
    }

    /** In-memory runtime overrides used by automated tests so config-policy tests never race NightConfig's file watcher. */
    private static final Map<ForgeConfigSpec.ConfigValue<?>, Object> TEST_OVERRIDES = new ConcurrentHashMap<>();

    public static <T> void setTestOverride(ForgeConfigSpec.ConfigValue<T> key, T value) {
        TEST_OVERRIDES.put(key, value);
    }

    public static void clearTestOverride(ForgeConfigSpec.ConfigValue<?> key) {
        TEST_OVERRIDES.remove(key);
    }

    public static void clearAllTestOverrides() {
        TEST_OVERRIDES.clear();
    }

    public static boolean get(ForgeConfigSpec.BooleanValue value) {
        Object ov = TEST_OVERRIDES.get(value);
        if (ov instanceof Boolean b) return b;
        return SPEC.isLoaded() ? value.get() : value.getDefault();
    }

    public static int get(ForgeConfigSpec.IntValue value) {
        Object ov = TEST_OVERRIDES.get(value);
        if (ov instanceof Integer i) return i;
        return SPEC.isLoaded() ? value.get() : value.getDefault();
    }

    public static double get(ForgeConfigSpec.DoubleValue value) {
        Object ov = TEST_OVERRIDES.get(value);
        double v = ov instanceof Double d ? d : (SPEC.isLoaded() ? value.get() : value.getDefault());
        return Double.isFinite(v) ? v : value.getDefault();
    }

    public static String get(ForgeConfigSpec.ConfigValue<String> value) {
        Object ov = TEST_OVERRIDES.get(value);
        String v = ov instanceof String s ? s : (SPEC.isLoaded() ? value.get() : value.getDefault());
        return v != null ? v : value.getDefault();
    }

    @SuppressWarnings("unchecked")
    public static <T extends Enum<T>> T get(ForgeConfigSpec.EnumValue<T> value) {
        Object ov = TEST_OVERRIDES.get(value);
        if (ov != null) return (T) ov;
        T v = SPEC.isLoaded() ? value.get() : value.getDefault();
        return v != null ? v : value.getDefault();
    }

    public static boolean isEnabled(StationKind kind) {
        return switch (kind) {
            case SIMPLE_REFORGING -> {
                TriState ts = get(PERFORMED_SIMPLE_REFORGING);
                yield ts == TriState.INHERIT ? get(PERFORMED_REFORGING) : ts == TriState.ON;
            }
            case REFORGING -> get(PERFORMED_REFORGING);
            case SALVAGING -> get(PERFORMED_SALVAGING);
            case GEM_CUTTING -> get(PERFORMED_GEM_CUTTING);
            case AUGMENTING -> get(PERFORMED_AUGMENTING);
            case SOCKETING -> get(PERFORMED_SOCKETING);
        };
    }

    public static boolean sigilsEnabled() {
        TriState ts = get(PERFORMED_SIGILS);
        return ts == TriState.INHERIT ? get(PERFORMED_SOCKETING) : ts == TriState.ON;
    }

    public static double difficultyFor(StationKind kind) {
        return switch (kind) {
            case SIMPLE_REFORGING -> get(DIFF_SIMPLE_REFORGING);
            case REFORGING -> get(DIFF_REFORGING);
            case SALVAGING -> get(DIFF_SALVAGING);
            case GEM_CUTTING -> get(DIFF_GEM_CUTTING);
            case AUGMENTING -> get(DIFF_AUGMENTING);
            case SOCKETING -> get(DIFF_SOCKETING);
        };
    }

    /** Weak retention is always clamped <= Frayed retention. */
    public static double effectiveWeakRetention() {
        return Math.min(get(REFORGE_WEAK_RETENTION), get(REFORGE_FRAYED_RETENTION));
    }

    private ServerConfig() {}
}
