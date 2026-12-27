package com.otectus.immersiveapotheosis.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Local client presentation and control preferences ({@code config/immersive_apotheosis-client.toml}).
 * Never grants crafting assistance or bypass (§4.2).
 */
public final class ClientConfig {
    public static final ForgeConfigSpec SPEC;

    public enum CameraMode { WORLD, SHOULDER, CINEMATIC }
    public enum DiscoveryMode { AUTO, HUD, JADE }

    // view
    public static final ForgeConfigSpec.EnumValue<CameraMode> CAMERA;
    public static final ForgeConfigSpec.IntValue TRANSITION_TICKS;
    public static final ForgeConfigSpec.BooleanValue REDUCED_MOTION;
    public static final ForgeConfigSpec.BooleanValue HIGH_CONTRAST;
    public static final ForgeConfigSpec.BooleanValue COLOR_INDEPENDENT;
    public static final ForgeConfigSpec.BooleanValue NARRATE;
    public static final ForgeConfigSpec.BooleanValue COMPACT;
    public static final ForgeConfigSpec.BooleanValue SHOW_HINTS;
    public static final ForgeConfigSpec.BooleanValue SHOW_COSTS;
    public static final ForgeConfigSpec.BooleanValue CHAT_VERDICT;
    public static final ForgeConfigSpec.DoubleValue HUD_SCALE;
    public static final ForgeConfigSpec.DoubleValue PARTICLES;
    public static final ForgeConfigSpec.DoubleValue TOOL_VOLUME;
    public static final ForgeConfigSpec.EnumValue<DiscoveryMode> DISCOVERY;

    // controls
    public static final ForgeConfigSpec.BooleanValue TOGGLE_HOLD;
    public static final ForgeConfigSpec.BooleanValue SWAP_BUTTONS;
    public static final ForgeConfigSpec.BooleanValue WHEEL_SELECTION;
    public static final ForgeConfigSpec.BooleanValue KEYBOARD_CURSOR;
    public static final ForgeConfigSpec.DoubleValue SENSITIVITY;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("In-world station camera, accessibility, feedback and discovery settings.").push("view");
        CAMERA = b.comment("Camera perspective while working at a station: WORLD (default), SHOULDER, or CINEMATIC.")
                .defineEnum("camera", CameraMode.WORLD);
        TRANSITION_TICKS = b.comment("Ticks to ease into station focus (0 = instantaneous). Exit takes round(0.625 * this).")
                .defineInRange("transitionTicks", 8, 0, 20);
        REDUCED_MOTION = b.comment("Stays in WORLD and stops local decorative motion and station particles.").define("reducedMotion", false);
        HIGH_CONTRAST = b.comment("Uses high-contrast outlines and text backdrops on station prompts.").define("highContrast", false);
        COLOR_INDEPENDENT = b.comment("Draws shape notches and numerals alongside color cues.").define("colorIndependent", true);
        NARRATE = b.comment("Narrates station steps and verdicts via Minecraft's accessibility narrator.").define("narrate", false);
        COMPACT = b.comment("Hides secondary discovery text. Prices at bind, risks and release instructions stay visible.").define("compact", false);
        SHOW_HINTS = b.comment("Shows first-approach guidance hints on unclaimed stations.").define("showHints", true);
        SHOW_COSTS = b.comment("Shows item/XP price lines while staging (mandatory confirmation prices always show).")
                .define("showCosts", true);
        CHAT_VERDICT = b.comment("Prints late or dismissed verdicts to chat as a fallback.").define("chatVerdict", true);
        HUD_SCALE = b.comment("Scale factor for the in-world station prompt.").defineInRange("hudScale", 1.0, 0.6, 1.5);
        PARTICLES = b.comment("Particle density multiplier for local station effects (0 disables all station particles).")
                .defineInRange("particles", 1.0, 0.0, 1.0);
        TOOL_VOLUME = b.comment("Volume multiplier for local station tool sounds (0 = muted).").defineInRange("toolVolume", 0.7, 0.0, 1.0);
        DISCOVERY = b.comment("Tooltip/prompt integration: AUTO (suppresses duplicate HUD line if Jade renders), HUD, or JADE.")
                .defineEnum("discovery", DiscoveryMode.AUTO);
        b.pop();

        b.comment("Local station controls (never alters server tolerances or bypass permissions).").push("controls");
        TOGGLE_HOLD = b.comment("Allows tapping primary/secondary to toggle hold during active work (when server allows).")
                .define("toggleHold", false);
        SWAP_BUTTONS = b.comment("Swaps primary and secondary mouse/tool actions for left-handed play.").define("swapButtons", false);
        WHEEL_SELECTION = b.comment("Allows modifier + mouse wheel to cycle enabled choices over a station.").define("wheelSelection", true);
        KEYBOARD_CURSOR = b.comment("Arrow keys hold the cursor until mouse movement. Home recenters and Control slows it. Keys can be remapped.").define("keyboardCursor", true);
        SENSITIVITY = b.comment("Cursor sensitivity multiplier in focused station view.").defineInRange("sensitivity", 1.0, 0.25, 3.0);
        b.pop();

        SPEC = b.build();
    }

    public static boolean get(ForgeConfigSpec.BooleanValue v) { return SPEC.isLoaded() ? v.get() : v.getDefault(); }
    public static int get(ForgeConfigSpec.IntValue v) { return SPEC.isLoaded() ? v.get() : v.getDefault(); }
    public static double get(ForgeConfigSpec.DoubleValue v) {
        double val = SPEC.isLoaded() ? v.get() : v.getDefault();
        return Double.isFinite(val) ? val : v.getDefault();
    }
    public static <T extends Enum<T>> T get(ForgeConfigSpec.EnumValue<T> v) { return SPEC.isLoaded() ? v.get() : v.getDefault(); }

    private ClientConfig() {}
}
