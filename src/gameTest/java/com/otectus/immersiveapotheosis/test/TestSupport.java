package com.otectus.immersiveapotheosis.test;

import com.mojang.authlib.GameProfile;
import com.otectus.immersiveapotheosis.minigame.AugmentDefinition;
import com.otectus.immersiveapotheosis.testsupport.WorkAutoplay;
import com.otectus.immersiveapotheosis.minigame.WorkDefinition;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.InputsC2S;
import com.otectus.immersiveapotheosis.network.ModNetwork;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.StartS2C;
import com.otectus.immersiveapotheosis.network.StationIntentC2S;
import com.otectus.immersiveapotheosis.network.StationWorkHandler;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRouter;
import com.otectus.immersiveapotheosis.world.StationZone;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.SocketedGems;
import dev.shadowsoffire.apotheosis.socket.gem.GemInstance;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Shared real-server GameTest harness driving 1.2.0 hands-on stations strictly via world rays & protocol 3.3. */
final class TestSupport {
    static final BlockPos TABLE = new BlockPos(2, 1, 2);
    private static final Map<UUID, List<Object>> SENT = new ConcurrentHashMap<>();
    private static final Map<GameTestHelper, TickScheduler> SCHEDULERS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Per-helper tick scheduler registered ONCE at test setup to avoid vanilla 1.20.1 GameTestInfo's
     * fastutil Object2LongOpenHashMap iterator corruption when scheduling delayed work inside callbacks.
     */
    private static final class TickScheduler {
        record Delayed(long fireTick, Runnable action) {}
        final List<Delayed> delayed = new ArrayList<>();
        final List<BooleanSupplier> tickers = new ArrayList<>();

        void tick(long gameTime) {
            if (!delayed.isEmpty()) {
                List<Delayed> ready = new ArrayList<>();
                delayed.removeIf(d -> {
                    if (gameTime >= d.fireTick()) {
                        ready.add(d);
                        return true;
                    }
                    return false;
                });
                for (Delayed d : ready) {
                    d.action().run();
                }
            }
            if (!tickers.isEmpty()) {
                List<BooleanSupplier> snapshot = new ArrayList<>(tickers);
                for (BooleanSupplier bs : snapshot) {
                    if (!bs.getAsBoolean()) {
                        tickers.remove(bs);
                    }
                }
            }
        }
    }

    private static TickScheduler scheduler(GameTestHelper h) {
        synchronized (SCHEDULERS) {
            TickScheduler s = SCHEDULERS.get(h);
            if (s == null) {
                // Forge clears a cavity under normal terrain for the 5x5x5 empty template.
                // Catch falling gravel above the actor and the ray, without changing the station surface.
                for (int x = 0; x < 5; x++) {
                    for (int z = 0; z < 5; z++) {
                        h.setBlock(new BlockPos(x, 4, z), net.minecraft.world.level.block.Blocks.GLASS);
                    }
                }
                s = new TickScheduler();
                TickScheduler ref = s;
                SCHEDULERS.put(h, ref);
                h.onEachTick(() -> ref.tick(h.getLevel().getGameTime()));
            }
            return s;
        }
    }

    static void afterTicks(GameTestHelper h, long delayTicks, Runnable action) {
        long target = h.getLevel().getGameTime() + Math.max(1L, delayTicks);
        scheduler(h).delayed.add(new TickScheduler.Delayed(target, action));
    }

    static void everyTick(GameTestHelper h, BooleanSupplier keepRunning) {
        scheduler(h).tickers.add(keepRunning);
    }

    static {
        ModNetwork.fakePlayerSink =
                (player, message) -> SENT.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(message);
    }

    static void clearSent(Player player) {
        SENT.remove(player.getUUID());
    }

    static <T> List<T> all(Player player, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (Object o : SENT.getOrDefault(player.getUUID(), List.of())) {
            if (type.isInstance(o)) out.add(type.cast(o));
        }
        return out;
    }

    @Nullable
    static <T> T last(Player player, Class<T> type) {
        T found = null;
        for (Object o : SENT.getOrDefault(player.getUUID(), List.of())) {
            if (type.isInstance(o)) found = type.cast(o);
        }
        return found;
    }

    static FakePlayer player(GameTestHelper h) {
        return player(h, "ApotheosisTest", 0.5, 0.0, 1.6);
    }

    static FakePlayer player(GameTestHelper h, String name, double dx, double dy, double dz) {
        FakePlayer player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), name)) {
            @Override
            public boolean hasDisconnected() {
                return false;
            }
        };
        BlockPos pos = h.absolutePos(TABLE);
        player.setPos(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
        com.otectus.immersiveapotheosis.world.StationProtection.allowTestActor(player);
        scheduler(h);
        return player;
    }

    static Block block(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return BuiltInRegistries.BLOCK.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("Missing block: " + id));
    }

    static Item item(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return BuiltInRegistries.ITEM.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("Missing item: " + id));
    }

    static Item material(String rarityId) {
        return rarity(rarityId).getMaterial();
    }

    static LootRarity rarity(String id) {
        LootRarity r = RarityRegistry.INSTANCE.getValue(ResourceLocation.fromNamespaceAndPath("apotheosis", id));
        if (r == null) throw new IllegalStateException("Missing rarity: " + id);
        return r;
    }

    static LootRarity common() {
        return rarity("common");
    }

    static ItemStack reforge(ItemStack stack, LootRarity rarity, RandomSource random) {
        return LootController.createLootItem(stack.copy(), rarity, GenContext.dummy(random));
    }

    /** Places or interacts with a physical station mark via {@link StationRouter#handleServerUse}. */
    static StationReason useRole(GameTestHelper h, FakePlayer player, BlockPos localPos,
                                 StationRecord.Role role, int index, ItemStack held, boolean crouching) {
        ServerLevel level = h.getLevel();
        BlockPos absPos = h.absolutePos(localPos);
        BlockState state = level.getBlockState(absPos);
        StationKind kind = StationHosts.kindOf(state);
        if (kind == null) throw new IllegalStateException("Not a station host at " + absPos + ": " + state);

        byte facing;
        StationRecord.Phase phase = StationRecord.Phase.EMPTY;
        int page = 0;
        int totalEntries = 6;
        Optional<StationHost> existing = StationHosts.resolveExisting(level, absPos);
        if (existing.isPresent() && existing.get().hasPersistedRecord()) {
            StationRecord rec = existing.get().readRecord();
            facing = rec.facing();
            phase = rec.phase();
            page = rec.selection() != null ? rec.selection().page() : 0;
        } else {
            facing = StationLayout.computeFacing(absPos, player.getEyePosition());
        }

        List<StationZone> zones = StationLayout.zones(kind, phase, page, totalEntries);
        StationZone target = null;
        for (StationZone z : zones) {
            if (z.role() == role && z.index() == index) {
                target = z;
                break;
            }
        }
        if (target == null) {
            for (StationZone z : zones) {
                if (z.role() == role) {
                    target = z;
                    break;
                }
            }
        }
        Vec3 hitLoc;
        Direction face;
        if (target == null) {
            hitLoc = new Vec3(absPos.getX() + 0.5, absPos.getY() + kind.surfaceHeight / 16.0, absPos.getZ() + 0.5);
            face = Direction.UP;
        } else {
            hitLoc = StationRay.zoneWorldCenter(absPos, facing, target);
            face = target.verticalFrontRim() ? StationLayout.frontFace(facing) : Direction.UP;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return StationRouter.handleServerUse(level, player, absPos, state, kind, face, hitLoc, crouching, false);
    }

    static StationReason clickEmpty(GameTestHelper h, FakePlayer player, BlockPos localPos,
                                    StationRecord.Role role, int index, boolean crouching) {
        return useRole(h, player, localPos, role, index, ItemStack.EMPTY, crouching);
    }

    /** Exercise a complete free exit and restage against the same stock before the real purchase. */
    static void cancelThenBind(GameTestHelper h, FakePlayer player, BlockPos pos, Consumer<StartS2C> onStarted) {
        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(pos)).orElseThrow();
        StationRecord before = host.readRecord();
        List<ItemStack> nativeStock = host.copyNativeSlots();
        int level = player.experienceLevel;
        float progress = player.experienceProgress;
        clearSent(player);
        h.assertTrue(clickEmpty(h, player, pos, StationRecord.Role.SEAL, 0, false) == StationReason.OK,
                "Seal accepted for free cancellation");
        OwnerViewS2C armed = last(player, OwnerViewS2C.class);
        h.assertTrue(armed != null && armed.phase() == StationRecord.Phase.ARMING, "Must arm before free exit");
        StationWorkHandler.onIntent(player, new StationIntentC2S(
                armed.header(), armed.nextIntent(), StationIntentC2S.ACTION_CANCEL, 0, armed.quoteId()));
        StationRecord after = host.readRecord();
        h.assertTrue(after.tx() == null && !after.hasOutputTray() && after.roles().size() == before.roles().size(),
                "Free exit cannot commit or change staged slot count");
        for (var role : before.roles()) {
            var returned = after.findRole(role.role(), role.index()).orElseThrow();
            h.assertTrue(ItemStack.matches(role.stack(), returned.stack()), "Free exit changed " + role.role());
        }
        for (int i = 0; i < nativeStock.size(); i++) {
            h.assertTrue(ItemStack.matches(nativeStock.get(i), host.getNativeCopy(i)), "Free exit changed native stock");
        }
        h.assertTrue(level == player.experienceLevel && progress == player.experienceProgress, "Free exit charged XP");
        armAndBind(h, player, pos, onStarted);
    }

    /** Arms front seal, sends READY_ACK, waits exact count-in ticks, then confirms bind -> calls {@code onStarted}. */
    static void armAndBind(GameTestHelper h, FakePlayer player, BlockPos localPos, Consumer<StartS2C> onStarted) {
        clearSent(player);
        StationReason armReason = clickEmpty(h, player, localPos, StationRecord.Role.SEAL, 0, false);
        h.assertTrue(armReason == StationReason.OK, "Front seal arming expected OK, got " + armReason);

        OwnerViewS2C armed = last(player, OwnerViewS2C.class);
        h.assertTrue(armed != null && armed.phase() == StationRecord.Phase.ARMING, "Expected ARMING OwnerViewS2C");

        // Send ACTION_READY_ACK (simulating control release).
        StationWorkHandler.onIntent(player, new StationIntentC2S(
                armed.header(), armed.nextIntent(), StationIntentC2S.ACTION_READY_ACK, 0, armed.quoteId()));

        OwnerViewS2C acked = last(player, OwnerViewS2C.class);
        h.assertTrue(acked != null, "Expected updated OwnerViewS2C after READY_ACK");
        long wait = Math.max(1L, acked.untilTick() - h.getLevel().getGameTime() + 1L);

        afterTicks(h, wait, () -> {
            OwnerViewS2C cur = last(player, OwnerViewS2C.class);
            h.assertTrue(cur != null, "Missing OwnerViewS2C at bind");
            StationWorkHandler.onIntent(player, new StationIntentC2S(
                    cur.header(), cur.nextIntent(), StationIntentC2S.ACTION_CONFIRM_BIND, 0, cur.quoteId()));
            StartS2C start = last(player, StartS2C.class);
            if (start == null) {
                var sess = ClaimManager.byPlayer(player.getUUID()).orElse(null);
                var hostRec = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(localPos))
                        .map(StationHost::readRecord).orElse(null);
                var pkts = SENT.getOrDefault(player.getUUID(), List.of());
                h.fail("Expected StartS2C after ACTION_CONFIRM_BIND | gameTime=" + h.getLevel().getGameTime()
                        + " untilTick=" + acked.untilTick() + " wait=" + wait
                        + " epoch=" + com.otectus.immersiveapotheosis.station.StationController.ruleEpoch()
                        + " curEpoch=" + cur.header().epoch() + " curRev=" + cur.header().revision()
                        + " curSeq=" + cur.nextIntent() + " curPhase=" + cur.phase()
                        + " recPhase=" + (hostRec != null ? hostRec.phase() : "null")
                        + " recRev=" + (hostRec != null ? hostRec.revision() : -1)
                        + " sess=" + (sess != null ? ("seq=" + sess.nextIntentSeq() + ",ack=" + sess.armingAcked()
                                + ",open=" + sess.bindOpenTick() + ",exp=" + sess.armingExpireTick()) : "null")
                        + " lastReason=" + com.otectus.immersiveapotheosis.station.StationController.lastSanitizedReason()
                        + " pkts=" + pkts.size() + " lastPkt=" + (pkts.isEmpty() ? "none" : pkts.get(pkts.size() - 1)));
            }
            onStarted.accept(start);
        });
    }

    /** Builds the deterministic reference input stream for any {@link StartS2C}. */
    static List<WorkInput> referenceInputs(StartS2C start, boolean partialReforge) {
        if (start.variant() == StartS2C.VARIANT_SHORT_SEVER) {
            return WorkAutoplay.perfectShortSever(start.assist(), start.limit());
        }
        if (start.kind() == StationKind.AUGMENTING) {
            return WorkAutoplay.perfectAugment(new AugmentDefinition(
                    start.tier(), start.gestureSeed(), start.assist(), start.op() == StationRecord.Op.REROLL));
        }
        WorkDefinition def = new WorkDefinition(start.kind().legacyStation, start.tier(), start.gestureSeed(), start.assist());
        if (start.kind() == StationKind.SOCKETING && start.op() == StationRecord.Op.WITHDRAW) {
            return WorkAutoplay.perfectWithdrawal(def);
        }
        return partialReforge ? WorkAutoplay.partialReforge(def) : WorkAutoplay.perfect(def);
    }

    /**
     * Streams batched {@link InputsC2S} frames on real server ticks until {@link ResolvedS2C} arrives,
     * then invokes {@code onResolved}.
     */
    static void streamInputs(GameTestHelper h, FakePlayer player, StartS2C start,
                             List<WorkInput> inputs, Consumer<ResolvedS2C> onResolved) {
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicBoolean done = new AtomicBoolean(false);
        int beforeResolved = all(player, ResolvedS2C.class).size();

        everyTick(h, () -> {
            if (done.get()) return false;
            List<ResolvedS2C> resolved = all(player, ResolvedS2C.class);
            if (resolved.size() > beforeResolved) {
                done.set(true);
                onResolved.accept(resolved.get(resolved.size() - 1));
                return false;
            }
            long now = h.getLevel().getGameTime();
            if (now < start.startTick()) return true;

            int pos = cursor.get();
            // Keep modest lead ahead of WorkClock (send 5 frames every 2 ticks = 10 pkt/s in game time; reset wall-clock limiter because GameTestServer runs unlocked > 20 TPS).
            if (pos < inputs.size() && ((now - start.startTick()) % 2L == 0L)) {
                int end = Math.min(inputs.size(), pos + 5);
                List<WorkInput> batch = inputs.subList(pos, end);
                com.otectus.immersiveapotheosis.network.StationWire.INPUT_LIMITER.remove(player.getUUID());
                StationWorkHandler.onInputs(player, new InputsC2S(start.header(), start.txId(), pos, batch));
                cursor.set(end);
            } else if (pos >= inputs.size() && ((now - start.startTick()) % 2L == 0L) && pos < start.limit()) {
                // Keep ticking idle if inputs were short (e.g. intentional failure stream).
                int end = Math.min(start.limit(), pos + 5);
                List<WorkInput> idle = java.util.Collections.nCopies(end - pos, WorkInput.IDLE);
                com.otectus.immersiveapotheosis.network.StationWire.INPUT_LIMITER.remove(player.getUUID());
                StationWorkHandler.onInputs(player, new InputsC2S(start.header(), start.txId(), pos, idle));
                cursor.set(end);
            }
            return true;
        });
    }

    /** Releases any active claim at {@code localPos} (cleanup helper). */
    static void releaseIfAny(GameTestHelper h, BlockPos localPos) {
        ClaimManager.detachAt(h.getLevel().dimension(), h.absolutePos(localPos), StationReason.OK);
    }

    /** Sets one gem that the item accepts into a single socket, as the smithing table's socketing would. */
    static boolean socketAGem(GameTestHelper h, ItemStack stack) {
        RandomSource random = RandomSource.create(42);
        GenContext ctx = GenContext.standalone(random, WorldTier.PINNACLE, 0F, h.getLevel(), h.absolutePos(TABLE));
        for (int attempt = 0; attempt < 200; attempt++) {
            ItemStack gem = GemRegistry.createRandomGemStack(ctx);
            GemInstance instance = GemInstance.socketed(stack, gem, 0);
            if (!instance.isValid()) continue;
            SocketHelper.setSockets(stack, Math.max(1, SocketHelper.getSockets(stack)));
            SocketHelper.setGems(stack, new SocketedGems(List.of(instance)));
            return SocketHelper.getGems(stack).streamValidGems().findAny().isPresent();
        }
        return false;
    }

    static ItemStack findCompatibleGem(GameTestHelper h, ItemStack base) {
        RandomSource random = RandomSource.create(42);
        GenContext ctx = GenContext.standalone(random, WorldTier.PINNACLE, 0F, h.getLevel(), h.absolutePos(TABLE));
        for (int attempt = 0; attempt < 250; attempt++) {
            ItemStack gem = GemRegistry.createRandomGemStack(ctx);
            if (GemInstance.socketed(base, gem, 0).isValid()) return gem;
        }
        return ItemStack.EMPTY;
    }

    private TestSupport() {}
}
