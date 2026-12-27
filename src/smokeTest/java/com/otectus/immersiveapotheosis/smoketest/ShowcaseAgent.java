package com.otectus.immersiveapotheosis.smoketest;

import com.mojang.blaze3d.platform.InputConstants;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.StationCache;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationFocus;
import com.otectus.immersiveapotheosis.client.StationInput;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.minigame.CuttingState;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.testsupport.WorldGestureDriver;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.SocketedGems;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Multi-angle HD video + audio showcase recorder covering all six Immersive Apotheosis workstations
 * across complete operational cycles, camera modes, failure states, lighting conditions, and edge cases.
 * Runs ONLY when {@code -Dimmersive_apotheosis.showcase=true} is passed (never affects normal smoke tests or prod).
 */
@EventBusSubscriber(modid = SmokeTestAgent.MOD_ID, value = Dist.CLIENT)
public final class ShowcaseAgent {
    private record Step(String name, int timeout, Predicate<Minecraft> done, @Nullable Consumer<Minecraft> action) {}
    private record StageOp(StationRecord.Role role, int index, boolean crouch, Function<Minecraft, ItemStack> stackFn) {}

    private static final Deque<Step> PLAN = new ArrayDeque<>();
    private static final WorldStationDriver DRIVER = new WorldStationDriver();

    private static Path outDir;
    private static boolean initialized;
    private static boolean finished;
    private static int stepTicks;
    private static BlockPos basePos;
    @Nullable private static BlockPos lastTempStepPos;
    @Nullable private static VideoClipRecorder recorder;
    private static int lastStageLogged = -1;
    private static StationRecord.Phase lastPhaseLogged = null;
    private static boolean overheatDemoArmed;
    private static boolean overheatDemoDone;
    private static int overheatHoldSteps;

    private static boolean enabled() {
        return Boolean.getBoolean("immersive_apotheosis.showcase");
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Post event) {
        if (!enabled() || finished) return;
        VideoClipRecorder r = recorder;
        if (r != null) r.captureIfDue();
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (!enabled() || finished) return;
        VideoClipRecorder r = recorder;
        if (r == null || event.getSound() == null) return;
        var s = event.getSound();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sound", s.getLocation().toString());
        m.put("source", s.getSource().getName());
        m.put("x", round2(s.getX()));
        m.put("y", round2(s.getY()));
        m.put("z", round2(s.getZ()));
        try {
            m.put("vol", round2(s.getVolume()));
            m.put("pitch", round2(s.getPitch()));
        } catch (Throwable ignored) {}
        r.logEvent("sound", m);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!enabled() || finished) return;
        Minecraft mc = Minecraft.getInstance();
        if (!initialized) {
            initialized = true;
            String out = System.getProperty("immersive_apotheosis.showcase.output", "run/showcase");
            outDir = Path.of(out);
            configureClientOptions(mc);
            buildShowcasePlan();
        }

        trackLiveTelemetry();

        Step cur = PLAN.peek();
        if (cur == null) {
            finishAll(mc);
            return;
        }
        if (stepTicks == 0 && cur.action != null) {
            try {
                cur.action.accept(mc);
            } catch (Throwable t) {
                ImmersiveApotheosis.LOGGER.error("SHOWCASE action error at {}", cur.name, t);
                if (recorder != null) recorder.logEvent("error", Map.of("step", cur.name, "error", t.toString()));
                PLAN.poll();
                stepTicks = 0;
                return;
            }
        }
        stepTicks++;
        boolean ready;
        try {
            ready = cur.done.test(mc);
        } catch (Throwable t) {
            ImmersiveApotheosis.LOGGER.error("SHOWCASE predicate error at {}", cur.name, t);
            PLAN.poll();
            stepTicks = 0;
            return;
        }
        if (ready) {
            PLAN.poll();
            stepTicks = 0;
        } else if (stepTicks > cur.timeout) {
            ImmersiveApotheosis.LOGGER.warn("SHOWCASE step timed out: {}", cur.name);
            if (recorder != null) recorder.logEvent("timeout", Map.of("step", cur.name));
            StationClient.setInputSampler(null);
            PLAN.poll();
            stepTicks = 0;
        }
    }

    private static void trackLiveTelemetry() {
        VideoClipRecorder r = recorder;
        if (r == null) return;
        OwnerViewS2C ov = StationCache.ownerView();
        StationRecord.Phase p = ov != null ? ov.phase() : null;
        if (p != null && p != lastPhaseLogged) {
            lastPhaseLogged = p;
            r.logEvent("phase", Map.of("phase", p.id, "op", ov.op().id, "reason", ov.reason().id));
        }
        StationClient.ActiveWork w = StationClient.activeWork();
        if (w != null) {
            int st = w.sim.stageWire();
            if (st != lastStageLogged) {
                lastStageLogged = st;
                r.logEvent("work_stage", Map.of("kind", w.start.kind().id, "op", w.start.op().id,
                        "stage", st, "progress", round2(w.sim.progress()), "damage", round2(w.sim.damage())));
            }
        } else {
            lastStageLogged = -1;
        }
    }

    private static void configureClientOptions(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.0);
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(1.0);
        mc.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
        mc.options.getSoundSourceOptionInstance(SoundSource.PLAYERS).set(1.0);
        mc.options.particles().set(ParticleStatus.ALL);
        mc.options.guiScale().set(2);
    }

    private static void buildShowcasePlan() {
        step("wait title", 600, mc -> mc.screen instanceof TitleScreen && stepTicks >= 20);
        act("create workshop world", 20, ShowcaseAgent::createFlatWorld);
        step("join workshop world", 1600,
                mc -> mc.level != null && mc.player != null && mc.getSingleplayerServer() != null
                        && mc.screen == null && stepTicks >= 25);

        act("build workshop hall", 30, ShowcaseAgent::buildWorkshop);
        waitTicks("settle workshop", 15);

        // =========================================================================
        // CLIP 1: SIMPLE REFORGING TABLE (x = 0)
        // =========================================================================
        startClip("01_simple_reforging");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        setDiscoveryMode(ClientConfig.DiscoveryMode.AUTO);
        placeHost(0, "apotheosis:simple_reforging_table");
        moveView(0, 0.5, 0.0, 1.55, 0.5, 0.72, 0.5, "angle_A_front_empty");
        waitTicks("empty approach", 20);
        keyframe("empty_approach");

        // 3 empty-hand onboarding hints
        for (int h = 0; h < 3; h++) {
            final int idx = h;
            doUse(0, StationRecord.Role.TARGET, 0, false, mc -> ItemStack.EMPTY, "empty_hint_" + idx);
            waitTicks("read hint " + idx, 14);
        }

        // Edge case 1: CAP rejection (Epic material on Simple Reforging Table)
        doUse(0, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("epic"), 4), "reject_epic_cap");
        waitTicks("observe CAP rejection", 18);
        keyframe("reject_epic_cap");

        // Edge case 2: D08 Wrong item (Gem Dust into Rebirth slot)
        doUse(0, StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.GEM_DUST.value(), 4), "reject_dust_in_rebirth");
        waitTicks("observe WRONG_ITEM rejection", 18);

        // Stage legal inputs
        doUse(0, StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD), "stage_sword");
        doUse(0, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("rare"), 16), "stage_rare_mat");
        doUse(0, StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16), "stage_rebirth");

        // Angle B: Low side profile & Angle D: Elevated rear/side overview
        moveView(0, -1.10, 0.0, 0.75, 0.5, 0.72, 0.5, "angle_B_low_side_staged");
        waitTicks("inspect low side staged", 26);
        keyframe("low_side_staged");

        moveView(0, 1.15, 1.0, 1.15, 0.5, 0.72, 0.5, "angle_D_overhead_staged");
        waitTicks("inspect overhead staged", 26);
        keyframe("overhead_staged");

        // Back to front operator: cycle offers I -> II -> III + Details key
        moveView(0, 0.5, 0.0, 1.55, 0.5, 0.75, 0.2, "angle_A_select_offers");
        doUse(0, StationRecord.Role.CHOICE, 0, false, mc -> ItemStack.EMPTY, "select_offer_I");
        waitTicks("offer I", 12);
        doUse(0, StationRecord.Role.CHOICE, 2, false, mc -> ItemStack.EMPTY, "select_offer_III");
        waitTicks("offer III", 12);
        doUse(0, StationRecord.Role.CHOICE, 1, false, mc -> ItemStack.EMPTY, "select_offer_II");
        setKey(StationInput.DETAILS, true, "hold_details_on");
        waitTicks("show details", 28);
        keyframe("details_expanded");
        setKey(StationInput.DETAILS, false, "hold_details_off");

        // Full Perfect Run in SHOULDER camera mode FIRST (before testing free-cancel arming wedge bug)!
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(0, false, false, "simple_perfect_shoulder");

        // Inspect OUTPUT tray from low side + collect + front return rim!
        setCameraMode(ClientConfig.CameraMode.WORLD);
        moveView(0, -1.05, 0.0, 0.90, 0.5, 0.75, 0.55, "angle_B_low_side_output");
        waitTicks("inspect output tray", 24);
        keyframe("output_low_side");
        moveView(0, 0.5, 0.0, 1.55, 0.5, 0.75, 0.5, "angle_A_collect");
        doUse(0, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_reforged_sword");
        waitTicks("post collect", 14);
        // Front vertical return rim close-up
        moveView(0, 0.5, 0.0, 1.40, 0.5, 0.65, 1.0, "angle_front_rim");
        waitTicks("aim return rim", 14);
        keyframe("front_return_rim");
        doUse(0, StationRecord.Role.RETURN, 0, true, mc -> ItemStack.EMPTY, "use_front_return_rim");
        waitTicks("after return rim", 18);

        // Edge case 3: Arming count-in + FREE CANCEL via Escape (and observe post-cancel state!)
        moveView(0, 0.5, 0.0, 1.55, 0.5, 0.75, 0.5, "angle_A_free_cancel");
        doUse(0, StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD), "stage_cancel_sword");
        doUse(0, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("rare"), 8), "stage_cancel_mat");
        doUse(0, StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 8), "stage_cancel_rebirth");
        doUse(0, StationRecord.Role.CHOICE, 0, false, mc -> ItemStack.EMPTY, "select_cancel_I");
        doUse(0, StationRecord.Role.SEAL, 0, false, mc -> ItemStack.EMPTY, "arm_for_free_cancel");
        waitTicks("count-in halfway", 20);
        keyframe("arming_countdown");
        act("free cancel via Escape", 10, mc -> {
            logMarker("free_cancel_escape");
            StationInput.consumeEscape(GLFW.GLFW_PRESS);
            StationInput.consumeEscape(GLFW.GLFW_RELEASE);
        });
        waitTicks("verify free cancel", 20);
        keyframe("post_free_cancel");
        stopClip();

        // =========================================================================
        // CLIP 2: FULL REFORGING TABLE (x = 4) — CINEMATIC, PARTIAL, NIGHT PAID FAIL
        // =========================================================================
        startClip("02_reforging");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.CINEMATIC);
        setDiscoveryMode(ClientConfig.DiscoveryMode.HUD); // Show built-in HUD mode too!
        placeHost(4, "apotheosis:reforging_table");
        moveView(4, 0.5, 0.0, 1.55, 0.5, 0.72, 0.5, "angle_A_reforge_hud");
        doUse(4, StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD), "stage_sword");
        doUse(4, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("epic"), 16), "stage_epic_mat");
        doUse(4, StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16), "stage_rebirth");
        doUse(4, StationRecord.Role.CHOICE, 0, false, mc -> ItemStack.EMPTY, "select_epic_I");
        waitTicks("show HUD discovery", 22);
        keyframe("hud_discovery_ready");

        // Partial (Weak/Frayed) Reforge in CINEMATIC focus!
        runStationWork(4, true, false, "reforge_partial_cinematic");
        waitTicks("inspect partial verdict", 24);
        keyframe("partial_verdict");
        doUse(4, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_partial_sword");
        waitTicks("post partial collect", 12);

        // Torchlit Night + Paid Double-Escape Abandonment edge case!
        setTime(15000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        setDiscoveryMode(ClientConfig.DiscoveryMode.AUTO);
        doUse(4, StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD), "stage_night_sword");
        doUse(4, StationRecord.Role.CHOICE, 0, false, mc -> ItemStack.EMPTY, "select_night_I");
        moveView(4, -1.05, 0.0, 0.90, 0.5, 0.75, 0.5, "angle_B_night_side");
        waitTicks("night staged side", 22);
        keyframe("night_staged_side");

        // Bind then double-Escape abandon!
        armAndWaitForWork(4, "night_paid_abandon");
        waitTicks("work 25 ticks at night", 25);
        keyframe("night_working");
        act("1st Escape (confirm abandon warning)", 10, mc -> {
            logMarker("first_escape_warning");
            StationInput.consumeEscape(GLFW.GLFW_PRESS);
            StationInput.consumeEscape(GLFW.GLFW_RELEASE);
        });
        waitTicks("read abandon warning", 16);
        keyframe("confirm_abandon_banner");
        act("2nd Escape (paid abandon)", 10, mc -> {
            logMarker("second_escape_abandon");
            StationInput.consumeEscape(GLFW.GLFW_PRESS);
            StationInput.consumeEscape(GLFW.GLFW_RELEASE);
        });
        step("wait paid fail verdict", 100, mc -> !StationClient.isWorking() && StationCache.anchoredVerdict() != null);
        waitTicks("inspect paid fail tray at night", 28);
        keyframe("night_paid_fail_tray");
        doUse(4, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_original_after_fail");
        waitTicks("end clip 2", 14);
        stopClip();

        // =========================================================================
        // CLIP 3: SALVAGING TABLE (x = 8) — SHORT SEVER, FULL BATCH, OVERFLOW, INTERRUPT
        // =========================================================================
        startClip("03_salvaging");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        setDiscoveryMode(ClientConfig.DiscoveryMode.AUTO);
        placeHost(8, "apotheosis:salvaging_table");
        moveView(8, 0.5, 0.0, 1.55, 0.5, 1.0, 0.5, "angle_A_salvage_short");

        // Part 1: Short Sever path (1 Common Gem, max=2 < 4)
        doUse(8, StationRecord.Role.BATCH, 0, false, ShowcaseAgent::commonGem, "stage_short_gem");
        waitTicks("short staged", 16);
        runStationWork(8, false, false, "salvage_short_sever");
        waitTicks("short output", 18);
        keyframe("short_sever_output");
        doUse(8, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_short_dust");
        waitTicks("observe post collect state", 18);
        keyframe("short_sever_post_collect");

        // Part 2: Full mixed batch (4 rare swords + 1 socketed sword + 1 leather horse armor -> Binding Leather!)
        for (int i = 0; i < 4; i++) {
            final int seed = 10 + i;
            doUse(8, StationRecord.Role.BATCH, i, false,
                    mc -> LootController.createLootItem(new ItemStack(Items.IRON_SWORD), rarity("rare"), GenContext.dummy(RandomSource.create(seed))),
                    "stage_rare_sword_" + i);
        }
        doUse(8, StationRecord.Role.BATCH, 4, false, ShowcaseAgent::socketedAffixedSword, "stage_socketed_sword_warning");
        doUse(8, StationRecord.Role.BATCH, 5, false, mc -> new ItemStack(Items.LEATHER_HORSE_ARMOR), "stage_leather_horse_armor");

        // Cycle batch clips prev/next + multi-angle silhouette stack check!
        doUse(8, StationRecord.Role.PAGE, 1, false, mc -> ItemStack.EMPTY, "cycle_batch_next");
        waitTicks("batch page 1", 12);
        doUse(8, StationRecord.Role.PAGE, 1, false, mc -> ItemStack.EMPTY, "cycle_batch_next_2");
        moveView(8, -1.10, 0.0, 0.75, 0.5, 1.0, 0.5, "angle_B_salvage_batch_side");
        waitTicks("inspect stacked silhouettes side", 26);
        keyframe("batch_stack_side");
        moveView(8, 1.15, 1.0, 1.15, 0.5, 1.0, 0.5, "angle_D_salvage_overhead");
        waitTicks("inspect batch overhead", 24);
        keyframe("batch_stack_overhead");

        // Full Salvage in SHOULDER camera -> collect + overflow lip
        moveView(8, 0.5, 0.0, 1.55, 0.5, 1.0, 0.5, "angle_A_salvage_full");
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(8, false, false, "salvage_full_batch");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        moveView(8, 0.5, 0.65, 1.35, 0.5, 1.0, 0.5, "angle_trough_outputs");
        waitTicks("inspect 6 output trough", 24);
        keyframe("salvage_trough_outputs");
        doUse(8, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_salvage_trough");
        waitTicks("post trough collect", 12);

        // Part 3: Interrupted Salvage -> minimum yield
        for (int i = 0; i < 4; i++) {
            final int seed = 30 + i;
            doUse(8, StationRecord.Role.BATCH, i, false,
                    mc -> LootController.createLootItem(new ItemStack(Items.IRON_SWORD), rarity("rare"), GenContext.dummy(RandomSource.create(seed))),
                    "stage_interrupt_sword_" + i);
        }
        armAndWaitForWork(8, "salvage_interrupt_min");
        waitTicks("salvage work 30 ticks", 30);
        forceInterrupt("salvage_interrupt_min");
        waitTicks("inspect minimum salvage trough", 24);
        keyframe("salvage_interrupted_min");
        doUse(8, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_min_salvage");
        waitTicks("end clip 3", 12);
        stopClip();

        // =========================================================================
        // CLIP 4: GEM CUTTING TABLE (x = 12) — Y=17 ELEVATED INLAY, OVERHEAT, REFUND, FAIL
        // =========================================================================
        startClip("04_gem_cutting");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        placeHost(12, "apotheosis:gem_cutting_table");
        moveView(12, -1.05, 0.0, 0.85, 0.5, 1.05, 0.5, "angle_B_cutting_empty_side");
        waitTicks("inspect empty cutting low side", 22);
        keyframe("cutting_empty_low_side");

        // Edge cases: bad twin & wrong material
        moveView(12, 0.5, 0.0, 1.55, 0.5, 1.05, 0.5, "angle_A_cutting");
        doUse(12, StationRecord.Role.GEM, 0, false, ShowcaseAgent::uncommonGem, "stage_main_uncommon");
        doUse(12, StationRecord.Role.TWIN, 0, false, ShowcaseAgent::commonGem, "reject_mismatched_twin");
        waitTicks("observe BAD_TWIN", 16);
        keyframe("reject_bad_twin");
        doUse(12, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("mythic"), 4), "reject_wrong_mat");
        waitTicks("observe INVALID_MATERIAL", 18);
        keyframe("wrong_mat_test");
        // Retrieve wrongly-accepted Mythic material if planDeposit accepted it so valid cut can proceed cleanly!
        doUse(12, StationRecord.Role.MATERIAL, 0, true, mc -> ItemStack.EMPTY, "clear_wrong_mat");
        waitTicks("post clear wrong mat", 8);

        // Stage exact valid Chipped -> Flawed (3 dust -> 50% refund = 1 left!)
        doUse(12, StationRecord.Role.TWIN, 0, false, ShowcaseAgent::uncommonGem, "stage_twin_uncommon");
        doUse(12, StationRecord.Role.DUST, 0, true, mc -> new ItemStack(Apoth.Items.GEM_DUST.value(), 3), "stage_exact_3_dust");
        doUse(12, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("uncommon"), 4), "stage_uncommon_mat");

        // Low-side & overhead inspection of 4 inputs at Y=17.15!
        moveView(12, -1.10, 0.0, 0.80, 0.5, 1.08, 0.5, "angle_B_cutting_staged_side");
        waitTicks("inspect 4 inputs low side", 26);
        keyframe("cutting_staged_low_side");
        moveView(12, 1.10, 1.0, 1.15, 0.5, 1.08, 0.5, "angle_D_cutting_overhead");
        waitTicks("inspect 4 inputs overhead", 24);
        keyframe("cutting_staged_overhead");

        // Full cut WITH deliberate overheat-and-cool demo in SHOULDER camera!
        moveView(12, 0.5, 0.0, 1.55, 0.5, 1.08, 0.5, "angle_A_cutting_start");
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(12, false, true, "cutting_perfect_with_overheat");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        waitTicks("inspect upgraded gem & 1 refunded dust", 26);
        keyframe("cutting_perfect_output_refund");
        doUse(12, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_rare_gem");
        doUse(12, StationRecord.Role.RETURN, 0, true, mc -> ItemStack.EMPTY, "return_leftover_dust_mat");
        waitTicks("post clean cutting", 12);

        // Failed / Interrupted cut keeping BOTH gems!
        doUse(12, StationRecord.Role.GEM, 0, false, ShowcaseAgent::commonGem, "stage_fail_gem1");
        doUse(12, StationRecord.Role.TWIN, 0, false, ShowcaseAgent::commonGem, "stage_fail_gem2");
        doUse(12, StationRecord.Role.DUST, 0, true, mc -> new ItemStack(Apoth.Items.GEM_DUST.value(), 4), "stage_fail_dust");
        doUse(12, StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("common"), 4), "stage_fail_mat");
        armAndWaitForWork(12, "cutting_failed_preserve_gems");
        waitTicks("grind 40 ticks then fail", 40);
        forceInterrupt("cutting_failed_preserve_gems");
        waitTicks("inspect BOTH gems preserved", 26);
        keyframe("cutting_failed_both_gems_preserved");
        stopClip();

        // =========================================================================
        // CLIP 5: AUGMENTING TABLE (x = 16) — UPGRADE, REROLL, PAGINATION, NIGHT PAID INTERRUPT
        // =========================================================================
        startClip("05_augmenting");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        placeHost(16, "apotheosis:augmenting_table");
        moveView(16, 0.5, 0.0, 1.55, 0.5, 0.75, 0.5, "angle_A_augment");
        doUse(16, StationRecord.Role.TARGET, 0, false, ShowcaseAgent::epicSword, "stage_epic_sword");
        doUse(16, StationRecord.Role.ENHANCEMENT, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_ENHANCEMENT.value(), 12), "stage_enhancements");

        // Low-side & overhead check of 12/16 surface, native star-cube suppression, affix stones & mode seals
        moveView(16, -1.10, 0.0, 0.80, 0.5, 0.78, 0.5, "angle_B_augment_side");
        waitTicks("augment side view", 24);
        keyframe("augment_staged_low_side");
        moveView(16, 1.10, 1.0, 1.15, 0.5, 0.78, 0.5, "angle_D_augment_overhead");
        waitTicks("augment overhead view", 24);
        keyframe("augment_staged_overhead");

        // Test page rocker & affix selection + Details
        moveView(16, 0.5, 0.0, 1.55, 0.5, 0.75, 0.5, "angle_A_augment_select");
        doUse(16, StationRecord.Role.PAGE, 1, false, mc -> ItemStack.EMPTY, "augment_page_next");
        waitTicks("page 2", 14);
        doUse(16, StationRecord.Role.PAGE, 0, false, mc -> ItemStack.EMPTY, "augment_page_prev");
        doUse(16, StationRecord.Role.AFFIX, 0, false, mc -> ItemStack.EMPTY, "select_affix_0");
        doUse(16, StationRecord.Role.MODE, 0, false, mc -> ItemStack.EMPTY, "select_mode_upgrade");
        setKey(StationInput.DETAILS, true, "augment_details_on");
        waitTicks("augment details", 24);
        keyframe("augment_details");
        setKey(StationInput.DETAILS, false, "augment_details_off");

        // Upgrade run (2 sigils, clockwise gold braid) in SHOULDER camera!
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(16, false, false, "augment_upgrade_shoulder");
        waitTicks("upgrade verdict", 20);
        keyframe("augment_upgrade_output");
        doUse(16, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_upgraded_sword");
        waitTicks("post upgrade collect", 12);

        // Reroll run (1 sigil, reverse counter-clockwise violet arcs) in CINEMATIC camera!
        doUse(16, StationRecord.Role.TARGET, 0, false, ShowcaseAgent::epicSword, "stage_reroll_sword");
        doUse(16, StationRecord.Role.AFFIX, 0, false, mc -> ItemStack.EMPTY, "select_reroll_affix");
        doUse(16, StationRecord.Role.MODE, 1, false, mc -> ItemStack.EMPTY, "select_mode_reroll");
        setCameraMode(ClientConfig.CameraMode.CINEMATIC);
        runStationWork(16, false, false, "augment_reroll_cinematic");
        waitTicks("reroll verdict", 20);
        keyframe("augment_reroll_output");
        doUse(16, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_rerolled_sword");
        waitTicks("post reroll collect", 12);

        // Torchlit Night Paid Interruption -> paid upgraded sword STILL delivered!
        setTime(15000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        doUse(16, StationRecord.Role.TARGET, 0, false, ShowcaseAgent::epicSword, "stage_night_aug_sword");
        doUse(16, StationRecord.Role.AFFIX, 0, false, mc -> ItemStack.EMPTY, "select_night_affix");
        doUse(16, StationRecord.Role.MODE, 0, false, mc -> ItemStack.EMPTY, "select_night_upgrade");
        armAndWaitForWork(16, "augment_night_paid_interrupt");
        waitTicks("night attune 35 ticks", 35);
        keyframe("augment_night_working");
        forceInterrupt("augment_night_paid_interrupt");
        waitTicks("inspect paid night tray", 24);
        keyframe("augment_night_paid_tray");
        stopClip();

        // =========================================================================
        // CLIP 6: SHARED SMITHING TABLE — SOCKETING, ADD SOCKETS, WITHDRAWAL, UNNAMING, VANILLA
        // =========================================================================
        startClip("06_socketing_and_sigils");
        setTime(6000);
        setCameraMode(ClientConfig.CameraMode.WORLD);
        placeHost(20, "minecraft:smithing_table");
        moveView(20, 0.5, 0.0, 1.55, 0.5, 1.0, 0.5, "angle_A_smithing_vanilla");
        waitTicks("aim unclaimed smithing", 18);

        // Edge case: Vanilla Smithing Screen coexistence on empty-hand right click!
        doUse(20, StationRecord.Role.BASE, 0, false, mc -> ItemStack.EMPTY, "open_vanilla_smithing");
        step("verify vanilla SmithingScreen opened", 40, mc -> mc.screen instanceof SmithingScreen);
        waitTicks("hold vanilla smithing screen", 22);
        keyframe("vanilla_smithing_coexistence");
        act("close vanilla smithing screen", 10, mc -> {
            if (mc.player != null) mc.player.closeContainer();
            mc.setScreen(null);
        });
        waitTicks("closed vanilla smithing", 10);

        // 1. Gem Socketing (Perfect) in SHOULDER camera + multi-angle staged check!
        doUse(20, StationRecord.Role.ADDITION, 0, false, ShowcaseAgent::swordCompatibleGem, "opt_in_gem");
        doUse(20, StationRecord.Role.BASE, 0, false, ShowcaseAgent::oneSocketSword, "stage_1socket_sword");
        moveView(20, -1.05, 0.0, 0.85, 0.5, 1.0, 0.5, "angle_B_smithing_side");
        waitTicks("smithing side staged", 22);
        keyframe("smithing_staged_low_side");
        moveView(20, 0.5, 0.0, 1.55, 0.5, 1.0, 0.5, "angle_A_smithing_socket");
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(20, false, false, "smithing_socket_perfect");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        waitTicks("socket output", 20);
        keyframe("smithing_socket_output");
        doUse(20, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_socketed_sword");
        waitTicks("observe post socket state", 18);
        keyframe("smithing_post_collect");

        // 2. Failed Setting edge case -> both gem & base preserved!
        doUse(20, StationRecord.Role.ADDITION, 0, false, ShowcaseAgent::swordCompatibleGem, "stage_fail_gem");
        doUse(20, StationRecord.Role.BASE, 0, false, ShowcaseAgent::oneSocketSword, "stage_fail_sword");
        armAndWaitForWork(20, "smithing_failed_setting");
        waitTicks("fail setting 30 ticks", 30);
        forceInterrupt("smithing_failed_setting");
        waitTicks("inspect preserved sword & gem", 24);
        keyframe("smithing_failed_preserved");
        doUse(20, StationRecord.Role.RETURN, 0, true, mc -> ItemStack.EMPTY, "return_failed_setting");
        waitTicks("cleared failed setting", 10);

        // 3. Sigil of Socketing (ADD SOCKETS)
        doUse(20, StationRecord.Role.ADDITION, 0, false, mc -> new ItemStack(Apoth.Items.SIGIL_OF_SOCKETING.value()), "stage_sigil_add");
        doUse(20, StationRecord.Role.BASE, 0, false, ShowcaseAgent::oneSocketSword, "stage_add_sword");
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(20, false, false, "smithing_add_sockets");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        waitTicks("add sockets output", 18);
        keyframe("smithing_add_sockets_output");
        doUse(20, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_2socket_sword");
        waitTicks("post add sockets", 10);

        // 4. Sigil of Withdrawal (WITHDRAW — reversed outward Tool.PULLER!)
        doUse(20, StationRecord.Role.ADDITION, 0, false, mc -> new ItemStack(Apoth.Items.SIGIL_OF_WITHDRAWAL.value()), "stage_sigil_withdraw");
        doUse(20, StationRecord.Role.BASE, 0, false, ShowcaseAgent::socketedSword, "stage_withdraw_sword");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        moveView(20, 0.5, 0.35, 1.45, 0.5, 1.0, 0.5, "angle_A_withdraw_world");
        runStationWork(20, false, false, "smithing_withdraw");
        waitTicks("withdraw output", 20);
        keyframe("smithing_withdraw_output");
        doUse(20, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_withdrawn_sword");
        waitTicks("post withdraw", 10);

        // 5. Sigil of Unnaming (UNNAME — blank Tool.STAMP!)
        doUse(20, StationRecord.Role.ADDITION, 0, false, mc -> new ItemStack(Apoth.Items.SIGIL_OF_UNNAMING.value()), "stage_sigil_unname");
        doUse(20, StationRecord.Role.BASE, 0, false, ShowcaseAgent::epicSword, "stage_unname_sword");
        setCameraMode(ClientConfig.CameraMode.SHOULDER);
        runStationWork(20, false, false, "smithing_unname");
        setCameraMode(ClientConfig.CameraMode.WORLD);
        waitTicks("unname output", 20);
        keyframe("smithing_unname_output");
        doUse(20, StationRecord.Role.TRAY, 0, true, mc -> ItemStack.EMPTY, "collect_unnamed_sword");
        waitTicks("end clip 6", 14);
        stopClip();
    }

    // ------------------------------------------------------------------ Helpers

    private static void createFlatWorld(Minecraft mc) {
        String name = "Showcase" + System.currentTimeMillis();
        LevelSettings settings = new LevelSettings(name, GameType.SURVIVAL, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(20261220L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), mc.screen);
    }

    private static void buildWorkshop(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            ServerLevel level = server.overworld();
            level.setDayTime(6000);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
            sp.setGameMode(GameType.SURVIVAL);
            sp.setExperienceLevels(300);
            basePos = sp.blockPosition();
            // Deepslate tile floor + stonebrick backdrop wall + warm lanterns so both day & night lighting shine.
            for (int x = -4; x <= 25; x++) {
                for (int z = -5; z <= 5; z++) {
                    level.setBlockAndUpdate(basePos.offset(x, -1, z),
                            ((x + z) & 1) == 0 ? Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                                    : Blocks.DEEPSLATE_TILES.defaultBlockState());
                    for (int y = 0; y <= 5; y++) {
                        level.setBlockAndUpdate(basePos.offset(x, y, z), Blocks.AIR.defaultBlockState());
                    }
                }
                // Stonebrick rear workshop wall at z = -4
                for (int y = 0; y <= 3; y++) {
                    level.setBlockAndUpdate(basePos.offset(x, y, -4),
                            y == 0 ? Blocks.CHISELED_STONE_BRICKS.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState());
                }
                if (x >= -2 && x <= 22 && x % 4 == 2) {
                    level.setBlockAndUpdate(basePos.offset(x, 0, -3), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState());
                    level.setBlockAndUpdate(basePos.offset(x, 1, -3), Blocks.LANTERN.defaultBlockState());
                }
            }
        });
    }

    private static void startClip(String clipName) {
        act("start clip " + clipName, 20, mc -> {
            if (recorder != null) {
                recorder.stop();
                recorder = null;
            }
            lastStageLogged = -1;
            lastPhaseLogged = null;
            try {
                recorder = new VideoClipRecorder(outDir, clipName);
            } catch (Exception e) {
                ImmersiveApotheosis.LOGGER.error("Failed starting recorder for {}", clipName, e);
            }
        });
        waitTicks("preroll " + clipName, 6);
    }

    private static void stopClip() {
        waitTicks("postroll", 8);
        act("stop clip", 20, mc -> {
            StationClient.setInputSampler(null);
            StationCache.dismissVerdict();
            if (recorder != null) {
                recorder.stop();
                recorder = null;
            }
        });
    }

    private static void setTime(long dayTime) {
        act("set time " + dayTime, 10, mc -> {
            logMarker("set_time_" + dayTime);
            mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().overworld().setDayTime(dayTime));
        });
        waitTicks("settle light", 6);
    }

    private static void setCameraMode(ClientConfig.CameraMode mode) {
        act("camera " + mode, 10, mc -> {
            logMarker("camera_mode_" + mode.name());
            ClientConfig.CAMERA.set(mode);
            ClientConfig.CAMERA.clearCache();
        });
    }

    private static void setDiscoveryMode(ClientConfig.DiscoveryMode mode) {
        act("discovery " + mode, 10, mc -> {
            logMarker("discovery_mode_" + mode.name());
            ClientConfig.DISCOVERY.set(mode);
            ClientConfig.DISCOVERY.clearCache();
        });
    }

    private static void placeHost(int offsetX, String blockId) {
        act("place " + blockId, 20, mc -> {
            BlockPos pos = basePos.offset(offsetX, 0, -2);
            Block blk = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(blockId)).orElse(null);
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                sp.serverLevel().setBlockAndUpdate(pos, blk != null ? blk.defaultBlockState() : Blocks.SMITHING_TABLE.defaultBlockState());
                sp.setExperienceLevels(300);
            });
        });
        waitTicks("host settled", 4);
    }

    private static void moveView(int offsetX, double dx, double dy, double dz,
                                 double lookX, double lookY, double lookZ, String tag) {
        act("move " + tag, 20, mc -> {
            logMarker(tag);
            BlockPos pos = basePos.offset(offsetX, 0, -2);
            // Clean previous temporary step block and place one underneath if elevated so player stands cleanly!
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                if (lastTempStepPos != null) {
                    sp.serverLevel().setBlockAndUpdate(lastTempStepPos, Blocks.AIR.defaultBlockState());
                    lastTempStepPos = null;
                }
                if (dy > 0.5) {
                    BlockPos stand = BlockPos.containing(pos.getX() + dx, pos.getY() + dy - 0.1, pos.getZ() + dz);
                    sp.serverLevel().setBlockAndUpdate(stand, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                    lastTempStepPos = stand;
                }
                sp.teleportTo(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
            });
        });
        waitTicks("settle pos " + tag, 4);
        act("aim " + tag, 10, mc -> {
            BlockPos pos = basePos.offset(offsetX, 0, -2);
            WorldStationDriver.aimAt(mc, new Vec3(pos.getX() + lookX, pos.getY() + lookY, pos.getZ() + lookZ));
        });
        waitTicks("settle aim " + tag, 3);
    }

    private static void doUse(int offsetX, StationRecord.Role role, int index, boolean crouch,
                              Function<Minecraft, ItemStack> stackFn, String tag) {
        act("give " + tag, 15, mc -> {
            logMarker(tag);
            ItemStack s = stackFn.apply(mc);
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                sp.setItemInHand(InteractionHand.MAIN_HAND, s.copy());
                sp.inventoryMenu.broadcastChanges();
            });
            if (mc.player != null) mc.player.setItemInHand(InteractionHand.MAIN_HAND, s.copy());
        });
        waitTicks("sync hand " + tag, 3);
        act("use " + tag, 15, mc -> DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), role, index, crouch));
        waitTicks("post use " + tag, 5);
    }

    private static void setKey(KeyMapping key, boolean down, String tag) {
        act(tag, 10, mc -> {
            logMarker(tag);
            KeyMapping.set(key.getKey(), down);
            key.setDown(down);
        });
    }

    private static void armAndWaitForWork(int offsetX, String tag) {
        act("clear hand " + tag, 10, mc -> {
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            });
            if (mc.player != null) mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        waitTicks("sync empty " + tag, 2);
        act("arm seal " + tag, 15, mc -> {
            logMarker("arm_" + tag);
            StationCache.dismissVerdict();
            DRIVER.resetGesture(WorldGestureDriver.Mode.MOUSE);
            StationClient.setInputSampler((work, pos, kind, facing, assist) -> {
                WorkInput frame = DRIVER.nextWorkFrame(work, false);
                syncRealCursorToFrame(work, pos, kind, facing, frame);
                return frame;
            });
            DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), StationRecord.Role.SEAL, 0, false);
        });
        step("confirm bind " + tag, 160, mc -> {
            if (StationClient.isWorking()) return true;
            OwnerViewS2C ov = StationCache.ownerView();
            if (ov != null && ov.phase() == StationRecord.Phase.ARMING
                    && mc.level != null && mc.level.getGameTime() >= ov.untilTick()) {
                StationClient.tryConfirmBind();
            }
            return StationClient.isWorking();
        });
    }

    private static void runStationWork(int offsetX, boolean partialReforge, boolean demoOverheat, String tag) {
        act("clear hand " + tag, 10, mc -> {
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            });
            if (mc.player != null) mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        waitTicks("sync empty " + tag, 2);
        act("arm & start " + tag, 15, mc -> {
            logMarker("start_" + tag);
            StationCache.dismissVerdict();
            DRIVER.resetGesture(WorldGestureDriver.Mode.MOUSE);
            overheatDemoArmed = demoOverheat;
            overheatDemoDone = false;
            overheatHoldSteps = 0;
            StationClient.setInputSampler((work, pos, kind, facing, assist) -> {
                WorkInput frame;
                if (overheatDemoArmed && !overheatDemoDone
                        && work.sim.legacyState() instanceof CuttingState cs
                        && cs.stage() == WorkStage.GRIND_FACETS
                        && cs.heat() < 0.86 && overheatHoldSteps < 78) {
                    var f = cs.facets().get(cs.activeFacet());
                    double dist = Math.hypot(f.contact().x() - cs.cursor().x(), f.contact().y() - cs.cursor().y());
                    if (dist <= 40.0) {
                        frame = WorkInput.normalized(f.contact().x(), f.contact().y(), WorkInput.PRIMARY);
                        overheatHoldSteps++;
                        if (cs.heat() >= 0.82) {
                            overheatDemoDone = true;
                            logMarker("overheat_peak_reached");
                        }
                    } else {
                        frame = DRIVER.nextWorkFrame(work, partialReforge);
                    }
                } else {
                    frame = DRIVER.nextWorkFrame(work, partialReforge);
                }
                syncRealCursorToFrame(work, pos, kind, facing, frame);
                return frame;
            });
            DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), StationRecord.Role.SEAL, 0, false);
        });
        step("confirm bind " + tag, 160, mc -> {
            if (StationClient.isWorking()) return true;
            OwnerViewS2C ov = StationCache.ownerView();
            if (ov != null && ov.phase() == StationRecord.Phase.ARMING
                    && mc.level != null && mc.level.getGameTime() >= ov.untilTick()) {
                StationClient.tryConfirmBind();
            }
            return StationClient.isWorking();
        });
        waitTicks("capture mid work " + tag, 25);
        keyframe(tag + "_working_early");
        step("finish work " + tag, 2400, mc -> !StationClient.isWorking() && StationCache.anchoredVerdict() != null);
        act("log verdict " + tag, 10, mc -> {
            StationClient.setInputSampler(null);
            var av = StationCache.anchoredVerdict();
            ResolvedS2C res = av != null ? av.resolved() : null;
            if (recorder != null && res != null) {
                recorder.logEvent("verdict", Map.of("tag", tag, "disp", res.disposition(),
                        "band", res.band() != null ? res.band().id : "none",
                        "score", round2(res.score()), "reason", res.reason().id));
            }
        });
    }

    /**
     * Keeps StationInput's live 3D tool cursor synchronized with the active frame through real input paths:
     * - In SHOULDER/CINEMATIC focus mode: drives {@link StationInput#consumeMouseTurn}.
     * - In WORLD mode: aims the player's actual camera at the work point AND runs {@link StationInput#sampleStep}
     *   if active so the rendered 3D tool model tracks smoothly across the tabletop!
     */
    private static void syncRealCursorToFrame(StationClient.ActiveWork work, BlockPos pos,
                                              StationKind kind, byte facing, WorkInput frame) {
        Minecraft mc = Minecraft.getInstance();
        if (StationFocus.isCapturingMouse()) {
            double sens = ClientConfig.get(ClientConfig.SENSITIVITY) * 4.5;
            if (sens > 1e-4) {
                double dx = (frame.x() - StationInput.cursorX()) / sens;
                double dy = (frame.y() - StationInput.cursorY()) / sens;
                StationInput.consumeMouseTurn(dx, dy);
            }
        } else if (mc.player != null) {
            Vec3 loc = StationLayout.workToLocal(kind, frame.x(), frame.y());
            Vec3 worldPt = StationLayout.localToWorld(pos, facing, loc.x, kind.inlayHeight + 0.15, loc.z);
            WorldStationDriver.aimAt(mc, worldPt);
            if (mc.isWindowActive() && mc.screen == null) {
                StationInput.sampleStep(pos, kind, facing, work.start.assist());
            }
        }
    }

    private static void forceInterrupt(String tag) {
        act("interrupt " + tag, 15, mc -> {
            logMarker("interrupt_" + tag);
            StationClient.setInputSampler(null);
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                StationController.interruptPlayer(mc.getSingleplayerServer(), sp.getUUID(), StationReason.INTERRUPTED);
            });
        });
        step("wait interrupt verdict " + tag, 80, mc -> !StationClient.isWorking());
    }

    private static void keyframe(String tag) {
        act("keyframe " + tag, 4, mc -> {
            if (recorder != null) recorder.captureKeyframe(tag);
        });
    }

    private static void logMarker(String label) {
        if (recorder != null) recorder.logEvent("marker", Map.of("label", label));
    }

    private static void finishAll(Minecraft mc) {
        finished = true;
        StationClient.setInputSampler(null);
        setKeyImmediate(StationInput.DETAILS, false);
        if (recorder != null) {
            recorder.stop();
            recorder = null;
        }
        mc.stop();
    }

    private static void setKeyImmediate(KeyMapping key, boolean down) {
        KeyMapping.set(key.getKey(), down);
        key.setDown(down);
    }

    // Item builders
    private static LootRarity rarity(String id) {
        return RarityRegistry.INSTANCE.getValue(ResourceLocation.fromNamespaceAndPath("apotheosis", id));
    }

    private static Item rarityMat(String id) {
        return rarity(id).getMaterial();
    }

    private static ItemStack commonGem(Minecraft mc) {
        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                .findFirst().orElseThrow();
        return GemRegistry.createGemStack(gem, Purity.CRACKED);
    }

    private static ItemStack uncommonGem(Minecraft mc) {
        Gem gem = GemRegistry.INSTANCE.getValues().stream()
                .filter(g -> g.getMinPurity().ordinal() <= Purity.CHIPPED.ordinal())
                .findFirst().orElseThrow();
        return GemRegistry.createGemStack(gem, Purity.CHIPPED);
    }

    private static ItemStack epicSword(Minecraft mc) {
        return LootController.createLootItem(new ItemStack(Items.DIAMOND_SWORD), rarity("epic"), GenContext.dummy(RandomSource.create(77)));
    }

    private static ItemStack oneSocketSword(Minecraft mc) {
        ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
        SocketHelper.setSockets(s, 1);
        return s;
    }

    private static ItemStack swordCompatibleGem(Minecraft mc) {
        ItemStack s = oneSocketSword(mc);
        RandomSource rand = RandomSource.create(42);
        GenContext ctx = GenContext.standalone(rand, WorldTier.PINNACLE, 0F,
                mc.getSingleplayerServer().overworld(), basePos);
        for (int i = 0; i < 200; i++) {
            ItemStack cand = GemRegistry.createRandomGemStack(ctx);
            if (GemInstance.socketed(s, cand, 0).isValid()) return cand;
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack socketedSword(Minecraft mc) {
        ItemStack s = oneSocketSword(mc);
        ItemStack gem = swordCompatibleGem(mc);
        GemInstance inst = GemInstance.socketed(s, gem, 0);
        SocketHelper.setGems(s, new SocketedGems(java.util.List.of(inst)));
        return s;
    }

    private static ItemStack socketedAffixedSword(Minecraft mc) {
        ItemStack s = LootController.createLootItem(new ItemStack(Items.IRON_SWORD), rarity("rare"), GenContext.dummy(RandomSource.create(99)));
        SocketHelper.setSockets(s, 1);
        ItemStack gem = swordCompatibleGem(mc);
        GemInstance inst = GemInstance.socketed(s, gem, 0);
        SocketHelper.setGems(s, new SocketedGems(java.util.List.of(inst)));
        return s;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static void step(String name, int timeout, Predicate<Minecraft> done) {
        PLAN.add(new Step(name, timeout, done, null));
    }

    private static void act(String name, int timeout, Consumer<Minecraft> action) {
        PLAN.add(new Step(name, timeout, mc -> true, action));
    }

    private static void waitTicks(String name, int ticks) {
        PLAN.add(new Step(name, ticks + 5, mc -> stepTicks >= ticks, null));
    }

    private ShowcaseAgent() {}
}
