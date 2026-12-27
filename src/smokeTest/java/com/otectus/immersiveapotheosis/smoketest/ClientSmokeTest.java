package com.otectus.immersiveapotheosis.smoketest;

import com.google.gson.GsonBuilder;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.client.StationCache;
import com.otectus.immersiveapotheosis.client.StationClient;
import com.otectus.immersiveapotheosis.client.StationFocus;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.testsupport.WorldGestureDriver;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Real-client hands-on 1.2.0 smoke test agent (§5 6B & §7.4).
 * Creates a fresh flat world, places all six hands-on station tables, operates them via real world rays,
 * {@code useItemOn}, {@code SEAL -> READY_ACK -> CONFIRM_BIND}, and physical gesture input through
 * {@link StationClient}'s live tick pipeline while asserting ZERO station screens/menus ever open,
 * captures in-world screenshots, writes {@code smoketest-result.json}, and quits cleanly.
 */
@EventBusSubscriber(modid = SmokeTestAgent.MOD_ID, value = Dist.CLIENT)
public final class ClientSmokeTest {
    private record Step(String name, int timeout, Predicate<Minecraft> done, Consumer<Minecraft> action) {}
    private record StageOp(StationRecord.Role role, int index, boolean crouch, Function<Minecraft, ItemStack> stackFn) {}

    private static final Deque<Step> PLAN = new ArrayDeque<>();
    private static final Map<String, Object> CHECKS = new LinkedHashMap<>();
    private static final WorldStationDriver DRIVER = new WorldStationDriver();

    private static Path outDir;
    private static boolean initialized;
    private static boolean finished;
    private static int stepTicks;
    private static BlockPos basePos;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (finished) return;
        String prop = System.getProperty(SmokeTestAgent.OUTPUT_PROPERTY);
        if (prop == null || prop.isBlank()) return;
        if (Boolean.getBoolean("immersive_apotheosis.screenshots")
                || Boolean.getBoolean("immersive_apotheosis.showcase")) return;

        Minecraft mc = Minecraft.getInstance();
        if (!initialized) {
            initialized = true;
            mc.options.pauseOnLostFocus = false;
            mc.options.enableVsync().set(false);
            mc.getWindow().updateVsync(false);
            outDir = Path.of(prop);
            buildPlan();
        }

        DRIVER.observeScreen(mc);

        Step cur = PLAN.peek();
        if (cur == null) {
            finish(mc, true, null);
            return;
        }
        // A transient Diegesis menu may close again before the next action. Check every tick.
        if (cur.name.startsWith("socketing:") && mc.screen != null
                && mc.screen.getClass().getName().equals("com.pockyl.diegesis.impl.client.focus.FocusScreen")) {
            capture(mc, "socketing_focus_conflict.png");
            finish(mc, false, "Unexpected Diegesis focus during " + cur.name);
            return;
        }
        if (stepTicks == 0 && cur.action != null) {
            try {
                cur.action.accept(mc);
            } catch (Throwable t) {
                ImmersiveApotheosis.LOGGER.error("SmokeTest action failed at {}", cur.name, t);
                finish(mc, false, cur.name + ": " + t);
                return;
            }
        }
        stepTicks++;
        boolean ready;
        try {
            ready = cur.done.test(mc);
        } catch (Throwable t) {
            ImmersiveApotheosis.LOGGER.error("SmokeTest predicate failed at {}", cur.name, t);
            finish(mc, false, cur.name + " predicate: " + t);
            return;
        }
        if (ready) {
            ImmersiveApotheosis.LOGGER.info("SMOKETEST step done: {} ({} ticks)", cur.name, stepTicks);
            PLAN.poll();
            stepTicks = 0;
        } else if (stepTicks > cur.timeout) {
            OwnerViewS2C ov = StationCache.ownerView();
            String diag = ov == null ? "ownerView=null"
                    : ("phase=" + ov.phase() + ",reason=" + ov.reason() + ",op=" + ov.op()
                            + ",sel=" + ov.selectedIndex() + ",entries=" + ov.entries().size());
            finish(mc, false, "Timed out on step: " + cur.name + " (" + diag + ")");
        }
    }

    private static void buildPlan() {
        // RunecraftCore replaces TitleScreen with a standalone Screen. Dismiss vanilla first-run onboarding if shown.
        step("title screen", 600, mc -> {
            if (mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) {
                mc.options.onboardAccessibility = false;
                mc.options.save();
                mc.setScreen(new TitleScreen());
                return false;
            }
            return stepTicks >= 20 && (mc.screen instanceof TitleScreen
                    || mc.screen != null && mc.screen.getClass().getName().equals(
                            "com.runecraftcore.client.menu.RunecraftTitleScreen"));
        });
        act("create flat world", 20, ClientSmokeTest::createWorld);
        step("world created & player joined", 1600,
                mc -> mc.level != null && mc.player != null && mc.getSingleplayerServer() != null
                        && mc.screen == null && stepTicks >= 20);

        act("setup flat arena & run pack checks", 20, mc -> {
            CHECKS.put("fact_jei_loaded", ModList.get().isLoaded("jei"));
            CHECKS.put("fact_jade_loaded", ModList.get().isLoaded("jade"));
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                level.setDayTime(6000);
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
                sp.setGameMode(GameType.SURVIVAL);
                sp.setExperienceLevels(300);
                basePos = sp.blockPosition();
                for (int x = -2; x <= 20; x++) {
                    for (int z = -4; z <= 4; z++) {
                        level.setBlockAndUpdate(basePos.offset(x, -1, z), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                        for (int y = 0; y <= 3; y++) {
                            level.setBlockAndUpdate(basePos.offset(x, y, z), Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                if (Boolean.getBoolean("immersive_apotheosis.smoketest.pack")) {
                    PackChecks.run(sp, CHECKS);
                }
            });
        });
        waitTicks("arena settled", 10);

        // 1. Simple Reforging Table
        enqueueStation("simple_reforging", 0, "apotheosis:simple_reforging_table",
                new StageOp(StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD)),
                new StageOp(StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("rare"), 16)),
                new StageOp(StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16)),
                new StageOp(StationRecord.Role.CHOICE, 1, false, mc -> ItemStack.EMPTY));

        // 2. Full Reforging Table
        enqueueStation("reforging", 3, "apotheosis:reforging_table",
                new StageOp(StationRecord.Role.TARGET, 0, false, mc -> new ItemStack(Items.DIAMOND_SWORD)),
                new StageOp(StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("rare"), 16)),
                new StageOp(StationRecord.Role.REBIRTH, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_REBIRTH.value(), 16)),
                new StageOp(StationRecord.Role.CHOICE, 0, false, mc -> ItemStack.EMPTY));

        // 3. Salvaging Table (short sever path with cracked gem, max=2 < 4)
        enqueueStation("salvaging", 6, "apotheosis:salvaging_table",
                new StageOp(StationRecord.Role.BATCH, 0, false, mc -> {
                    Gem gem = GemRegistry.INSTANCE.getValues().stream()
                            .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                            .findFirst().orElseThrow();
                    return GemRegistry.createGemStack(gem, Purity.CRACKED);
                }));

        // 4. Gem Cutting Table
        enqueueStation("gem_cutting", 9, "apotheosis:gem_cutting_table",
                new StageOp(StationRecord.Role.GEM, 0, false, mc -> {
                    Gem gem = GemRegistry.INSTANCE.getValues().stream()
                            .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                            .findFirst().orElseThrow();
                    return GemRegistry.createGemStack(gem, Purity.CRACKED);
                }),
                new StageOp(StationRecord.Role.TWIN, 0, false, mc -> {
                    Gem gem = GemRegistry.INSTANCE.getValues().stream()
                            .filter(g -> g.getMinPurity().ordinal() <= Purity.CRACKED.ordinal())
                            .findFirst().orElseThrow();
                    return GemRegistry.createGemStack(gem, Purity.CRACKED);
                }),
                new StageOp(StationRecord.Role.DUST, 0, true, mc -> new ItemStack(Apoth.Items.GEM_DUST.value(), 16)),
                new StageOp(StationRecord.Role.MATERIAL, 0, true, mc -> new ItemStack(rarityMat("common"), 8)));

        // 5. Augmenting Table
        enqueueStation("augmenting", 12, "apotheosis:augmenting_table",
                new StageOp(StationRecord.Role.TARGET, 0, false, mc -> LootController.createLootItem(
                        new ItemStack(Items.DIAMOND_SWORD),
                        RarityRegistry.INSTANCE.getValue(ResourceLocation.fromNamespaceAndPath("apotheosis", "epic")),
                        GenContext.dummy(RandomSource.create(77)))),
                new StageOp(StationRecord.Role.ENHANCEMENT, 0, true, mc -> new ItemStack(Apoth.Items.SIGIL_OF_ENHANCEMENT.value(), 8)),
                new StageOp(StationRecord.Role.AFFIX, 0, false, mc -> ItemStack.EMPTY),
                new StageOp(StationRecord.Role.MODE, 0, false, mc -> ItemStack.EMPTY));

        // 6. Socketing on Shared Smithing Table
        enqueueStation("socketing", 15, "minecraft:smithing_table",
                new StageOp(StationRecord.Role.ADDITION, 0, false, mc -> {
                    ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                    SocketHelper.setSockets(sword, 1);
                    RandomSource rand = RandomSource.create(42);
                    GenContext ctx = GenContext.standalone(rand, WorldTier.PINNACLE, 0F,
                            mc.getSingleplayerServer().overworld(), basePos);
                    for (int i = 0; i < 200; i++) {
                        ItemStack cand = GemRegistry.createRandomGemStack(ctx);
                        if (GemInstance.socketed(sword, cand, 0).isValid()) return cand;
                    }
                    return ItemStack.EMPTY;
                }),
                new StageOp(StationRecord.Role.BASE, 0, false, mc -> {
                    ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                    SocketHelper.setSockets(sword, 1);
                    return sword;
                }));

        step("socketing: collected gem and drained host", 80, mc -> {
            if (mc.player == null || mc.level == null || StationCache.isOccupied(mc.level, basePos.offset(15, 0, -2))) {
                return false;
            }
            return mc.player.getInventory().items.stream()
                    .filter(stack -> stack.is(Items.DIAMOND_SWORD) && SocketHelper.getSockets(stack) == 1
                            && SocketHelper.getGems(stack).streamValidGems().count() == 1)
                    .count() == 1;
        });
        waitTicks("focus restore settle", 15);
        act("assert zero station screens opened", 20, mc -> {
            CHECKS.put("zero_station_screens_opened", DRIVER.openedStationScreens() == 0);
            CHECKS.put("opened_station_screen_count", DRIVER.openedStationScreens());
            CHECKS.put("camera_focus_cleanly_restored", !StationFocus.isFocused());
        });
    }

    private static net.minecraft.world.item.Item rarityMat(String id) {
        return RarityRegistry.INSTANCE.getValue(ResourceLocation.fromNamespaceAndPath("apotheosis", id)).getMaterial();
    }

    private static void createWorld(Minecraft mc) {
        String name = "SmokeTest" + System.currentTimeMillis();
        LevelSettings settings = new LevelSettings(name, GameType.SURVIVAL, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(20260926L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), mc.screen);
    }

    private static void enqueueStation(String label, int offsetX, String blockId, StageOp... ops) {
        act(label + ": place host", 40, mc -> {
            BlockPos pos = basePos.offset(offsetX, 0, -2);
            Block blk = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(blockId)).orElse(null);
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                sp.serverLevel().setBlockAndUpdate(pos, blk != null ? blk.defaultBlockState() : Blocks.SMITHING_TABLE.defaultBlockState());
                sp.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 1.5);
                sp.setExperienceLevels(300);
            });
        });
        step(label + ": settled near host", 60,
                mc -> mc.player != null && mc.level != null && basePos != null
                        && com.otectus.immersiveapotheosis.world.StationHosts.kindOf(mc.level.getBlockState(basePos.offset(offsetX, 0, -2))) != null
                        && mc.player.blockPosition().distManhattan(basePos.offset(offsetX, 0, -2)) <= 3
                        && stepTicks >= 5);

        for (int i = 0; i < ops.length; i++) {
            final int opIdx = i;
            final StageOp op = ops[i];
            act(label + ": give #" + opIdx, 20, mc -> {
                ItemStack s = op.stackFn().apply(mc);
                if (mc.getSingleplayerServer() != null) {
                    mc.getSingleplayerServer().execute(() -> {
                        ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                        sp.setItemInHand(InteractionHand.MAIN_HAND, s.copy());
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                if (mc.player != null) {
                    mc.player.setItemInHand(InteractionHand.MAIN_HAND, s.copy());
                }
            });
            waitTicks(label + ": sync hand #" + opIdx, 3);
            act(label + ": use " + op.role().id, 20, mc ->
                    DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), op.role(), op.index(), op.crouch()));
            waitTicks(label + ": post-use #" + opIdx, 4);
        }

        step(label + ": owner view ready", 100, mc -> {
            OwnerViewS2C ov = StationCache.ownerView();
            BlockPos pos = basePos.offset(offsetX, 0, -2);
            return ov != null && ov.header().host().pos().equals(pos) && ov.phase() == StationRecord.Phase.READY;
        });

        act(label + ": clear hand & arm seal", 20, mc -> {
            capture(mc, label + "_ready.png");
            if (mc.getSingleplayerServer() != null) {
                mc.getSingleplayerServer().execute(() -> {
                    ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                    sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                });
            }
            if (mc.player != null) mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        waitTicks(label + ": sync empty hand", 2);
        act(label + ": press seal", 20, mc -> {
            DRIVER.resetGesture(WorldGestureDriver.Mode.MOUSE);
            StationClient.setInputSampler((work, pos, kind, facing, assist) -> DRIVER.nextWorkFrame(work, false));
            DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), StationRecord.Role.SEAL, 0, false);
        });

        step(label + ": confirm bind after countdown", 160, mc -> {
            if (StationClient.isWorking()) return true;
            OwnerViewS2C ov = StationCache.ownerView();
            if (ov != null && ov.phase() == StationRecord.Phase.ARMING && mc.level != null && mc.level.getGameTime() >= ov.untilTick()) {
                StationClient.tryConfirmBind();
            }
            return StationClient.isWorking();
        });

        act(label + ": capture working", 10, mc -> capture(mc, label + "_working.png"));

        step(label + ": work verdict received", 2400, mc -> !StationClient.isWorking() && StationCache.anchoredVerdict() != null);

        act(label + ": record verdict and collect tray", 40, mc -> {
            StationClient.setInputSampler(null);
            var av = StationCache.anchoredVerdict();
            ResolvedS2C res = av != null ? av.resolved() : null;
            CHECKS.put(label + "_completed", res != null && res.disposition() == ResolvedS2C.DISP_COMPLETED);
            CHECKS.put(label + "_band", res != null && res.band() != null ? res.band().id : "none");
            capture(mc, label + "_output.png");
            DRIVER.useZone(mc, basePos.offset(offsetX, 0, -2), StationRecord.Role.TRAY, 0, true);
            StationCache.dismissVerdict();
        });
        waitTicks(label + ": post-collect", 8);
    }

    private static void capture(Minecraft mc, String fileName) {
        try {
            Path shots = outDir.resolve("screenshots");
            Files.createDirectories(shots);
            Screenshot.grab(shots.toFile(), fileName, mc.getMainRenderTarget(), c -> {});
        } catch (Exception ignored) {}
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

    private static void finish(Minecraft mc, boolean ok, String error) {
        finished = true;
        StationClient.setInputSampler(null);
        boolean allTrue = ok && CHECKS.entrySet().stream()
                .filter(e -> !e.getKey().startsWith("fact_") && e.getValue() instanceof Boolean)
                .allMatch(e -> (Boolean) e.getValue());
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("pass", allTrue);
        report.put("error", error);
        report.put("checks", CHECKS);
        try {
            Files.createDirectories(outDir);
            Files.writeString(outDir.resolve("smoketest-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Exception e) {
            ImmersiveApotheosis.LOGGER.error("Failed writing smoketest-result.json", e);
        }
        mc.stop();
    }

    private ClientSmokeTest() {}
}
