package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.station.StationAdapter;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.station.StationRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * Unified hands-on world interaction router (§2.4).
 * Observes {@code RightClickBlock} at {@code LOWEST} on both sides and {@code LeftClickBlock} on server side.
 */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class StationRouter {

    /** Optional hook provided by Phase 4A SmithingRoute to decide smithing table opt-in items. */
    public interface SmithingOptInPredicate {
        boolean isOptInAddition(Level level, ItemStack stack);
        boolean isOptInBase(Level level, ItemStack stack);
    }

    @Nullable private static volatile SmithingOptInPredicate smithingOptIn;
    /** Public facing of an occupied host, or null for an unclaimed host. */
    @Nullable private static volatile BiFunction<BlockPos, Level, Byte> clientOccupiedFacing;
    /** Tracks empty-hand unclaimed hint cycling index per player UUID. */
    private static final Map<UUID, Integer> HINT_CYCLE = new ConcurrentHashMap<>();

    public static void setSmithingOptIn(@Nullable SmithingOptInPredicate predicate) {
        smithingOptIn = predicate;
    }

    public static void setClientOccupiedFacing(@Nullable BiFunction<BlockPos, Level, Byte> check) {
        clientOccupiedFacing = check;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getUseBlock() == TriState.FALSE) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        StationKind kind = StationHosts.kindOf(state);
        if (kind == null) return;

        // Check whether hands-on routing applies (also handle occupied recovery when toggled off).
        boolean handsOn = StationRules.handsOnActive(level, kind);
        if (!handsOn) {
            if (!level.isClientSide && level instanceof ServerLevel sl) {
                Optional<StationHost> existing = StationHosts.resolveExisting(sl, pos);
                if (existing.isEmpty() || !existing.get().hasPersistedRecord()) return;
                StationRecord rec = existing.get().readRecord();
                if (rec.roles().isEmpty() && rec.tx() == null && !rec.isQuarantined()) return;
                // Pending custom items exist while disabled: allow recovery retrieval without native menu!
            } else {
                BiFunction<BlockPos, Level, Byte> cc = clientOccupiedFacing;
                if (cc == null || cc.apply(pos, level) == null) return;
            }
        }

        // Only main-hand interactions operate stations; suppress offhand follow-up when a main-hand interaction applies.
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            if (kind != StationKind.SOCKETING || isOccupiedQuick(level, pos)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.PASS);
            }
            return;
        }

        BlockHitResult hit = event.getHitVec();
        Direction face = hit.getDirection();
        ItemStack held = event.getEntity().getItemInHand(InteractionHand.MAIN_HAND);
        boolean crouching = event.getEntity().isShiftKeyDown();

        // Allow an unclaimed crouching player to place an unrelated block against the side (§2.4).
        if (crouching && face != Direction.UP && !held.isEmpty() && held.getItem() instanceof BlockItem
                && !isOccupiedQuick(level, pos)) {
            return;
        }

        // Special vanilla-preservation routing for minecraft:smithing_table (§3.6).
        if (kind == StationKind.SOCKETING) {
            if (!shouldInterceptSmithing(level, pos, hit, held, crouching, event.getEntity().getEyePosition())) {
                return;
            }
        }

        // Client side: cancel with sidedSuccess so vanilla sends the single UseItemOn packet and suppresses offhand/item use.
        if (level.isClientSide) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        if (!(level instanceof ServerLevel serverLevel) || !(event.getEntity() instanceof ServerPlayer player)) return;

        // Server side: cancel native block/item use so rejected station clicks never eat, equip, or place wrong items.
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);

        handleServerUse(serverLevel, player, pos, state, kind, hit.getDirection(), hit.getLocation(), crouching, false);
    }

    /** Rejects block damage by an actively working operator on their own host (§2.4). */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer player)) return;
        Optional<StationSession> opt = ClaimManager.byPlayer(player.getUUID());
        if (opt.isEmpty()) return;
        StationSession session = opt.get();
        if (!session.dimension().equals(player.serverLevel().dimension()) || !session.pos().equals(event.getPos())) {
            return;
        }
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(player.serverLevel(), event.getPos());
        if (hostOpt.isEmpty()) return;
        StationRecord rec = hostOpt.get().readRecord();
        if (rec.isLockedForWork() || rec.phase() == StationRecord.Phase.ARMING) {
            event.setCanceled(true);
        }
    }

    private static boolean isOccupiedQuick(Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) {
            Optional<StationHost> h = StationHosts.resolveExisting(sl, pos);
            if (h.isEmpty()) return false;
            if (h.get().hasPersistedRecord()) {
                StationRecord rec = h.get().readRecord();
                return rec.phase() != StationRecord.Phase.EMPTY || !rec.roles().isEmpty() || h.get().hasAnyNativeItems();
            }
            return h.get().hasAnyNativeItems();
        }
        BiFunction<BlockPos, Level, Byte> cc = clientOccupiedFacing;
        return cc != null && cc.apply(pos, level) != null;
    }

    /** Read-only mirror for client integrations that run outside the NeoForge event. Never sends a packet. */
    public static boolean claimsClientSmithing(Player player, InteractionHand hand, BlockHitResult hit) {
        if (player == null || hit == null || player.isSpectator()) return false;
        Level level = player.level();
        BlockPos pos = hit.getBlockPos();
        if (!level.isClientSide || StationHosts.kindOf(level.getBlockState(pos)) != StationKind.SOCKETING) return false;
        if (hand != InteractionHand.MAIN_HAND) return isOccupiedQuick(level, pos);
        if (!StationRules.handsOnActive(level, StationKind.SOCKETING) && !isOccupiedQuick(level, pos)) return false;
        return shouldInterceptSmithing(level, pos, hit, player.getMainHandItem(), player.isShiftKeyDown(), player.getEyePosition());
    }

    private static boolean shouldInterceptSmithing(Level level, BlockPos pos,
                                                   BlockHitResult hit, ItemStack held, boolean crouching, Vec3 eyePos) {
        boolean occupied = isOccupiedQuick(level, pos);
        byte facing = StationLayout.computeFacing(pos, eyePos);
        if (level instanceof ServerLevel sl) {
            Optional<StationHost> h = StationHosts.resolveExisting(sl, pos);
            if (h.isPresent() && h.get().hasPersistedRecord()) {
                facing = h.get().readRecord().facing();
            }
        } else if (occupied) {
            var lookup = clientOccupiedFacing;
            Byte cached = lookup == null ? null : lookup.apply(pos, level);
            if (cached != null) facing = cached;
        }
        Vec3 local = StationLayout.worldToLocal(pos, facing, hit.getLocation());
        Direction front = StationLayout.frontFace(facing);

        if (occupied) {
            // While claimed, free ordinary-use strip 0..16 / 0..2 and side faces (excluding front return rim) remain vanilla!
            if (hit.getDirection() == Direction.UP) {
                if (StationLayout.isSmithingFreeStrip(local.x, local.z)) return false;
                return true;
            }
            if (hit.getDirection() == front && StationZone.returnRim(StationKind.SOCKETING.surfaceHeight).containsFrontRim(local.x, local.y)) {
                return true;
            }
            return false;
        }

        // Unclaimed smithing table: opt in ONLY via right-mark gem/sigil/AddSockets addition OR crouch-use eligible base on left mark.
        if (hit.getDirection() != Direction.UP) return false;
        if (StationLayout.isSmithingFreeStrip(local.x, local.z)) return false;
        if (held.isEmpty()) return false;
        SmithingOptInPredicate pred = smithingOptIn;
        if (pred == null) return false;

        Optional<StationRay.PickResult> pick = StationRay.pickPoint(pos, StationKind.SOCKETING, facing,
                StationRecord.Phase.EMPTY, 0, 0, hit.getDirection(), hit.getLocation(), eyePos);
        if (pick.isEmpty()) return false;
        StationRecord.Role role = pick.get().zone().role();
        if (role == StationRecord.Role.ADDITION && pred.isOptInAddition(level, held)) return true;
        if (role == StationRecord.Role.BASE && crouching && pred.isOptInBase(level, held)) return true;
        return false;
    }

    /**
     * Core server-side interaction handler (shared by physical right-click and keyboard mark activation).
     */
    public static StationReason handleServerUse(ServerLevel level, ServerPlayer player, BlockPos pos,
                                                BlockState state, StationKind kind, Direction hitFace,
                                                Vec3 hitLocation, boolean crouching, boolean fromIntent) {
        StationReason adm = StationProtection.validateActorAndPos(player, level, pos, hitLocation);
        if (adm != StationReason.OK) {
            notifyRejection(player, adm);
            return adm;
        }
        if (!fromIntent && !StationRay.verifyLineOfSight(player, pos, hitLocation, StationProtection.effectiveReach(player))) {
            notifyRejection(player, StationReason.BLOCKED);
            return StationReason.BLOCKED;
        }

        // First settle any orphaned record on already-present host before deciding zone/action.
        Optional<StationHost> existingOpt = StationHosts.resolveExisting(level, pos);
        StationRecord record;
        byte facing;
        if (existingOpt.isPresent()) {
            StationHost existing = existingOpt.get();
            StationRecord raw = existing.readRecord();
            boolean live = ClaimManager.hasLiveSessionAt(level.dimension(), pos, raw.incarnation());
            record = StationRecovery.settleIfOrphaned(existing, live);
            facing = existing.hasPersistedRecord() ? record.facing()
                    : StationLayout.computeFacing(pos, player.getEyePosition());
        } else {
            facing = StationLayout.computeFacing(pos, player.getEyePosition());
            record = StationRecord.empty(kind, facing);
        }

        if (record.isQuarantined()) {
            notifyRejection(player, StationReason.FAULT);
            return StationReason.FAULT;
        }
        if (record.isLockedForWork()) {
            notifyRejection(player, StationReason.BUSY);
            return StationReason.BUSY;
        }

        int page = record.selection() != null ? record.selection().page() : 0;
        int totalEntries = 0;
        Optional<StationSession> existingSession = ClaimManager.byHost(level.dimension(), pos);
        if (existingSession.isPresent() && existingSession.get().currentQuote() != null) {
            totalEntries = existingSession.get().currentQuote().totalEntries();
        }

        Optional<StationRay.PickResult> pickOpt = StationRay.pickPoint(
                pos, kind, facing, record.phase(), page, totalEntries, hitFace, hitLocation, player.getEyePosition());
        if (pickOpt.isEmpty()) {
            // Empty-hand on unclaimed non-smithing surface cycles 3 onboarding hints (§4.3).
            ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (held.isEmpty() && record.phase() == StationRecord.Phase.EMPTY && kind != StationKind.SOCKETING) {
                sendOnboardingHint(player, kind);
                return StationReason.OK;
            }
            if (hitFace != Direction.UP) {
                sendOnboardingHint(player, kind);
                return StationReason.OK;
            }
            return StationReason.OK;
        }

        StationZone zone = pickOpt.get().zone();
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);

        // If hands-on is disabled, only allow retrieval of pending items (never new deposits or confirmation).
        boolean handsOn = StationRules.handsOnActive(kind);
        if (!handsOn) {
            return handleRecoveryOnlyUse(level, player, pos, kind, zone, held, crouching);
        }

        // Empty-hand on unclaimed EMPTY surface cycles onboarding hints (§4.3).
        if (record.phase() == StationRecord.Phase.EMPTY && held.isEmpty() && existingOpt.map(h -> !h.hasAnyNativeItems()).orElse(true)) {
            if (kind != StationKind.SOCKETING) {
                sendOnboardingHint(player, kind);
            }
            return StationReason.OK;
        }

        // Resolve or create BE now that we have a real interaction on an active host.
        Optional<StationHost> hostOpt = StationHosts.resolveOrCreate(level, pos);
        if (hostOpt.isEmpty()) {
            notifyRejection(player, StationReason.INCOMPATIBLE);
            return StationReason.INCOMPATIBLE;
        }
        StationHost host = hostOpt.get();
        record = host.readRecord();
        if (!host.hasPersistedRecord()) {
            record = record.toBuilder().facing(facing).build();
        }

        long now = level.getGameTime();
        if (!StationController.canAccessOwned(record, player, now)) {
            notifyRejection(player, record.owner() != null ? StationReason.BUSY : StationReason.NOT_OWNER);
            return StationReason.BUSY;
        }

        // Enforce single active session per player: refuse switching while another host is actively WORKING,
        // but cleanly release an idle/arming session on another table so adjacent workshop stations work seamlessly.
        Optional<StationSession> playerSession = ClaimManager.byPlayer(player.getUUID());
        if (playerSession.isPresent()) {
            StationSession other = playerSession.get();
            if (!other.dimension().equals(level.dimension()) || !other.pos().equals(pos)) {
                ServerLevel otherLevel = player.getServer() != null ? player.getServer().getLevel(other.dimension()) : null;
                boolean otherLocked = otherLevel != null && otherLevel.isLoaded(other.pos())
                        && StationHosts.resolveExisting(otherLevel, other.pos())
                                .map(h -> h.readRecord().isLockedForWork())
                                .orElse(false);
                if (otherLocked) {
                    notifyRejection(player, StationReason.BUSY);
                    return StationReason.BUSY;
                }
                StationController.interruptSession(player.getServer(), other, StationReason.OK);
            }
        }

        // Route based on zone role & phase.
        return switch (zone.role()) {
            case RETURN -> handleReturnRim(host, player);
            case TRAY -> handleCollectTray(host, player, crouching);
            case OVERFLOW -> handleOverflowLip(host, player, crouching);
            case SEAL -> handleSealPress(host, player, held);
            case CHOICE, AFFIX -> handleSelectEntry(host, player, zone.index());
            case MODE -> handleSelectMode(host, player, zone.index());
            case PAGE -> handlePageButton(host, player, zone.index());
            case TARGET, MATERIAL, REBIRTH, ENHANCEMENT, GEM, TWIN, DUST, BASE, ADDITION, BATCH ->
                    held.isEmpty()
                            ? handleRetrieveRole(host, player, zone.role(), zone.index(), crouching)
                            : handleDepositRole(host, player, zone.role(), zone.index(), held, crouching);
            default -> StationReason.OK;
        };
    }

    private static StationReason handleRecoveryOnlyUse(ServerLevel level, ServerPlayer player, BlockPos pos,
                                                       StationKind kind, StationZone zone, ItemStack held, boolean crouching) {
        if (!held.isEmpty()) {
            notifyRejection(player, StationReason.DISABLED);
            return StationReason.DISABLED;
        }
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty()) return StationReason.DISABLED;
        StationHost host = hostOpt.get();
        StationRecord rec = host.readRecord();
        if (!StationController.canAccessOwned(rec, player, level.getGameTime())) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        if (zone.role() == StationRecord.Role.RETURN) return handleReturnRim(host, player);
        if (zone.role() == StationRecord.Role.TRAY) return handleCollectTray(host, player, crouching);
        return handleRetrieveRole(host, player, zone.role(), zone.index(), crouching);
    }

    private static StationReason handleDepositRole(StationHost host, ServerPlayer player,
                                                   StationRecord.Role role, int index, ItemStack held, boolean depositAll) {
        StationAdapter adapter = StationController.adapter(host.kind());
        if (adapter == null) return StationReason.DISABLED;
        StationRecord current = host.readRecord();
        long now = host.level().getGameTime();
        if (!StationController.canCraftAt(current, player, now)) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        if (current.phase() == StationRecord.Phase.OUTPUT || current.phase() == StationRecord.Phase.ARMING) {
            notifyRejection(player, StationReason.BUSY);
            return StationReason.BUSY;
        }

        StationAdapter.DepositPlan plan = adapter.planDeposit(host, current, player, role, index, held, depositAll);
        if (!plan.accepted()) {
            notifyRejection(player, plan.reason());
            return plan.reason();
        }

        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord base = ctx.before();
            ItemStack handNow = player.getItemInHand(InteractionHand.MAIN_HAND);
            if (!StationInventory.exactMatch(handNow, held) || handNow.getCount() < plan.moveCount()) {
                throw new IllegalStateException("hand_changed");
            }
            byte chosenFacing = host.hasPersistedRecord() ? base.facing()
                    : StationLayout.computeFacing(host.pos(), player.getEyePosition());

            StationRecord.Builder b = base.toBuilder()
                    .bumpRevision()
                    .facing(chosenFacing)
                    .owner(player.getUUID())
                    .ownerUntil(0L);

            int totalMoved = plan.moveCount();
            if (plan.intoNative()) {
                ItemStack existing = host.getNativeCopy(plan.targetSlot());
                ItemStack moved = handNow.copy();
                moved.setCount(plan.moveCount());
                if (existing.isEmpty()) {
                    host.setNative(plan.targetSlot(), moved);
                } else {
                    existing.grow(plan.moveCount());
                    host.setNative(plan.targetSlot(), existing);
                }
                b.markNativeOrder(plan.targetSlot());
            } else if (plan.targetRole() == StationRecord.Role.BATCH && depositAll && handNow.getCount() > 1) {
                // Crouch-load matching single units into consecutive free BATCH slots (0..11, §3.3).
                int loaded = 0;
                boolean[] used = new boolean[StationRecord.MAX_SALVAGE_SOURCES];
                for (StationRecord.RoleEntry e : base.rolesOf(StationRecord.Role.BATCH)) {
                    if (e.index() >= 0 && e.index() < used.length) used[e.index()] = true;
                }
                for (int slot = 0; slot < used.length && loaded < handNow.getCount(); slot++) {
                    if (used[slot]) continue;
                    ItemStack unit = handNow.copy();
                    unit.setCount(1);
                    b.putRole(StationRecord.Role.BATCH, slot, unit);
                    loaded++;
                }
                totalMoved = loaded;
            } else {
                Optional<StationRecord.RoleEntry> existing = base.findRole(plan.targetRole(), plan.targetIndex());
                ItemStack nextStack;
                if (existing.isEmpty()) {
                    nextStack = handNow.copy();
                    nextStack.setCount(plan.moveCount());
                } else {
                    nextStack = existing.get().copyStack();
                    nextStack.grow(plan.moveCount());
                }
                b.putRole(plan.targetRole(), plan.targetIndex(), nextStack);
            }

            b.phase(StationRecord.Phase.STAGED);
            StationRecord next = b.build();
            if (!StationTransaction.preflightRecord(next)) {
                throw new IllegalStateException("oversized");
            }
            // Creative still moves real staged items (§2.3).
            handNow.shrink(totalMoved);
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
            host.writeRecord(next);
            return next;
        });

        if (!outcome.committed() || outcome.value() == null) {
            notifyRejection(player, outcome.reason());
            return outcome.reason();
        }

        StationIndex.markOccupied(host.level().dimension(), host.pos());
        playDepositSound(host.level(), host.pos(), role, held);
        refreshQuoteAndSync(host, player, outcome.value());
        return StationReason.OK;
    }

    private static void playDepositSound(ServerLevel level, BlockPos pos, StationRecord.Role role, ItemStack placed) {
        switch (role) {
            case GEM, TWIN, DUST, MATERIAL -> level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.BLOCKS, 0.65F, 1.10F + level.random.nextFloat() * 0.12F);
            case REBIRTH, ENHANCEMENT -> {
                level.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.70F, 1.05F);
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.35F, 1.35F);
            }
            case ADDITION -> {
                boolean isGem = placed.getItem().getClass().getSimpleName().contains("Gem");
                level.playSound(null, pos, isGem ? SoundEvents.AMETHYST_BLOCK_PLACE : SoundEvents.BOOK_PAGE_TURN,
                        SoundSource.BLOCKS, 0.65F, isGem ? 1.15F : 1.05F);
            }
            case TARGET, BASE, BATCH -> level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.65F, 0.98F + level.random.nextFloat() * 0.10F);
            default -> level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.70F, 1.0F);
        }
    }

    private static StationReason handleRetrieveRole(StationHost host, ServerPlayer player,
                                                    StationRecord.Role role, int index, boolean takeAll) {
        StationRecord current = host.readRecord();
        if (current.phase() == StationRecord.Phase.ARMING) {
            StationController.interruptPlayer(player.getServer(), player.getUUID(), StationReason.OK);
            current = host.readRecord();
        }
        // Check native slot mapping first
        int nativeSlot = mapRoleToNativeSlot(host.kind(), role);
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord base = ctx.before();
            StationRecord.Builder b = base.toBuilder().bumpRevision();

            if (nativeSlot >= 0) {
                ItemStack stack = host.getNativeCopy(nativeSlot);
                if (stack.isEmpty()) return null;
                int takeCount = takeAll ? stack.getCount() : 1;
                ItemStack toGive = stack.copy();
                toGive.setCount(takeCount);
                ItemStack remainder = StationInventory.giveToPlayer(player, toGive);
                int taken = takeCount - remainder.getCount();
                if (taken <= 0) throw new IllegalStateException("inventory_full");
                stack.shrink(taken);
                host.setNative(nativeSlot, stack);
                if (stack.isEmpty()) b.clearNativeOrder(nativeSlot);
            } else {
                // For salvage BATCH, lift the currently selected batch entry!
                int effectiveIndex = role == StationRecord.Role.BATCH ? resolveSelectedBatchIndex(base) : index;
                Optional<StationRecord.RoleEntry> opt = base.findRole(role, effectiveIndex);
                if (opt.isEmpty()) return null;
                ItemStack stack = opt.get().copyStack();
                int takeCount = takeAll ? stack.getCount() : 1;
                ItemStack toGive = stack.copy();
                toGive.setCount(takeCount);
                ItemStack remainder = StationInventory.giveToPlayer(player, toGive);
                int taken = takeCount - remainder.getCount();
                if (taken <= 0) throw new IllegalStateException("inventory_full");
                stack.shrink(taken);
                if (stack.isEmpty()) {
                    b.removeRole(role, effectiveIndex);
                } else {
                    b.putRolePreservingOrder(role, effectiveIndex, stack, opt.get().placed());
                }
            }

            b.selection(null);
            StationRecord next = finalizePhaseAfterRemoval(host, b);
            if (next.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                host.clearRecord();
            } else {
                host.writeRecord(next);
            }
            return next;
        });

        if (!outcome.committed()) {
            notifyRejection(player, StationReason.INVENTORY_FULL);
            return StationReason.INVENTORY_FULL;
        }
        if (outcome.value() == null) {
            return StationReason.EMPTY_HAND;
        }
        host.level().playSound(null, host.pos(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);
        afterMutationSync(host, player, outcome.value());
        return StationReason.OK;
    }

    private static StationReason handleCollectTray(StationHost host, ServerPlayer player, boolean collectAll) {
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord base = ctx.before();
            StationRecord.Builder b = base.toBuilder().bumpRevision();
            boolean movedAny = false;

            // 1. Collect custom TRAY entries first (front result), then native salvage output slots, then OVERFLOW.
            List<StationRecord.RoleEntry> tray = base.rolesOf(StationRecord.Role.TRAY);
            for (StationRecord.RoleEntry e : tray) {
                ItemStack rem = StationInventory.giveToPlayer(player, e.copyStack());
                if (rem.getCount() < e.stack().getCount()) {
                    movedAny = true;
                    if (rem.isEmpty()) b.removeRole(e.role(), e.index());
                    else b.putRolePreservingOrder(e.role(), e.index(), rem, e.placed());
                }
                if (!collectAll && movedAny) break;
            }

            if (host.kind() == StationKind.SALVAGING && (collectAll || !movedAny)) {
                for (int i = 0; i < host.nativeSlotCount(); i++) {
                    ItemStack slot = host.getNativeCopy(i);
                    if (slot.isEmpty()) continue;
                    ItemStack rem = StationInventory.giveToPlayer(player, slot);
                    if (rem.getCount() < slot.getCount()) {
                        movedAny = true;
                        host.setNative(i, rem);
                    }
                    if (!collectAll && movedAny) break;
                }
            }

            if (collectAll || !movedAny) {
                List<StationRecord.RoleEntry> overflow = base.rolesOf(StationRecord.Role.OVERFLOW);
                for (StationRecord.RoleEntry e : overflow) {
                    ItemStack rem = StationInventory.giveToPlayer(player, e.copyStack());
                    if (rem.getCount() < e.stack().getCount()) {
                        movedAny = true;
                        if (rem.isEmpty()) b.removeRole(e.role(), e.index());
                        else b.putRolePreservingOrder(e.role(), e.index(), rem, e.placed());
                    }
                    if (!collectAll && movedAny) break;
                }
            }

            if (!movedAny) throw new IllegalStateException("inventory_full");

            StationRecord next = finalizePhaseAfterRemoval(host, b);
            if (next.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                host.clearRecord();
            } else {
                host.writeRecord(next);
            }
            return next;
        });

        if (!outcome.committed() || outcome.value() == null) {
            notifyRejection(player, StationReason.INVENTORY_FULL);
            return StationReason.INVENTORY_FULL;
        }
        host.level().playSound(null, host.pos(), SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, 1.1F);
        afterMutationSync(host, player, outcome.value());
        return StationReason.OK;
    }

    /** Front return rim: returns loose inputs in reverse placement order without starting work (§2.3, §2.4). */
    private static StationReason handleReturnRim(StationHost host, ServerPlayer player) {
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord base = ctx.before();
            StationRecord.Builder b = base.toBuilder().bumpRevision().selection(null);
            boolean movedAny = false;

            // Collect returnable inputs ordered by descending placement ordinal, ties descending index.
            record ReturnItem(boolean nativeSlot, int slotOrIndex, StationRecord.Role role, long order, ItemStack stack) {}
            List<ReturnItem> items = new ArrayList<>();
            for (StationRecord.RoleEntry e : base.roles()) {
                if (e.role() == StationRecord.Role.TRAY || e.role() == StationRecord.Role.OVERFLOW) continue;
                items.add(new ReturnItem(false, e.index(), e.role(), e.placed(), e.copyStack()));
            }
            if (host.kind() != StationKind.SALVAGING) {
                long[] nativeOrd = base.nativeOrderCopy();
                for (int i = 0; i < host.nativeSlotCount(); i++) {
                    ItemStack s = host.getNativeCopy(i);
                    if (!s.isEmpty()) {
                        long ord = i < nativeOrd.length ? nativeOrd[i] : 0L;
                        items.add(new ReturnItem(true, i, StationRecord.Role.MATERIAL, ord, s));
                    }
                }
            }
            items.sort(Comparator.comparingLong(ReturnItem::order).reversed()
                    .thenComparingInt(ReturnItem::slotOrIndex));

            for (ReturnItem ri : items) {
                ItemStack rem = StationInventory.giveToPlayer(player, ri.stack());
                if (rem.getCount() < ri.stack().getCount()) {
                    movedAny = true;
                    if (ri.nativeSlot()) {
                        host.setNative(ri.slotOrIndex(), rem);
                        if (rem.isEmpty()) b.clearNativeOrder(ri.slotOrIndex());
                    } else {
                        if (rem.isEmpty()) b.removeRole(ri.role(), ri.slotOrIndex());
                        else b.putRolePreservingOrder(ri.role(), ri.slotOrIndex(), rem, ri.order());
                    }
                }
            }

            if (!movedAny) throw new IllegalStateException("inventory_full");

            StationRecord next = finalizePhaseAfterRemoval(host, b);
            if (next.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                host.clearRecord();
            } else {
                host.writeRecord(next);
            }
            return next;
        });

        if (!outcome.committed() || outcome.value() == null) {
            notifyRejection(player, StationReason.INVENTORY_FULL);
            return StationReason.INVENTORY_FULL;
        }
        host.level().playSound(null, host.pos(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 0.9F);
        afterMutationSync(host, player, outcome.value());
        return StationReason.OK;
    }

    private static StationReason handleOverflowLip(StationHost host, ServerPlayer player, boolean crouching) {
        if (!crouching) {
            // Non-crouch on overflow lip collects normally without dropping excess.
            return handleCollectTray(host, player, false);
        }
        StationAdapter adapter = StationController.adapter(host.kind());
        if (adapter == null) return StationReason.WRONG_ITEM;
        StationTransaction.Outcome<StationReason> outcome = StationTransaction.execute(host, ctx -> adapter.handleOverflow(ctx, player));
        StationReason res = outcome.committed() && outcome.value() != null ? outcome.value() : outcome.reason();
        if (res != StationReason.OK) notifyRejection(player, res);
        afterMutationSync(host, player, host.readRecord());
        return res;
    }

    private static StationReason handleSelectEntry(StationHost host, ServerPlayer player, int localIndex) {
        StationRecord current = host.readRecord();
        if (!StationController.canCraftAt(current, player, host.level().getGameTime())) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        int page = current.selection() != null ? current.selection().page() : 0;
        int globalIndex = host.kind() == StationKind.AUGMENTING ? page * 3 + localIndex : localIndex;
        StationRecord.Selection prev = current.selection() != null ? current.selection() : StationRecord.Selection.empty();
        net.minecraft.resources.ResourceLocation affixId = host.kind() == StationKind.AUGMENTING
                ? com.otectus.immersiveapotheosis.network.StationWorkHandler.resolveAugmentAffixId(current, globalIndex)
                : prev.affix();
        StationRecord.Selection nextSel = new StationRecord.Selection(globalIndex, affixId, prev.mode(), prev.recipe(), page);
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord next = ctx.before().toBuilder()
                    .bumpRevision()
                    .owner(player.getUUID())
                    .selection(nextSel)
                    .phase(ctx.before().phase() == StationRecord.Phase.ARMING ? StationRecord.Phase.STAGED : ctx.before().phase())
                    .build();
            host.writeRecord(next);
            return next;
        });
        if (outcome.committed() && outcome.value() != null) {
            host.level().playSound(null, host.pos(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.5F, 1.15F);
            refreshQuoteAndSync(host, player, outcome.value());
        }
        return StationReason.OK;
    }

    private static StationReason handleSelectMode(StationHost host, ServerPlayer player, int modeIndex) {
        if (host.kind() != StationKind.AUGMENTING) return StationReason.INVALID_MODE;
        StationRecord current = host.readRecord();
        if (!StationController.canCraftAt(current, player, host.level().getGameTime())) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        StationRecord.Mode mode = modeIndex == 0 ? StationRecord.Mode.UPGRADE : StationRecord.Mode.REROLL;
        StationRecord.Selection prev = current.selection() != null ? current.selection() : StationRecord.Selection.empty();
        StationRecord.Selection nextSel = new StationRecord.Selection(prev.choice(), prev.affix(), mode, prev.recipe(), prev.page());
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord next = ctx.before().toBuilder()
                    .bumpRevision()
                    .owner(player.getUUID())
                    .selection(nextSel)
                    .phase(ctx.before().phase() == StationRecord.Phase.ARMING ? StationRecord.Phase.STAGED : ctx.before().phase())
                    .build();
            host.writeRecord(next);
            return next;
        });
        if (outcome.committed() && outcome.value() != null) {
            host.level().playSound(null, host.pos(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.5F, 1.0F);
            refreshQuoteAndSync(host, player, outcome.value());
        }
        return StationReason.OK;
    }

    private static StationReason handlePageButton(StationHost host, ServerPlayer player, int buttonIndex) {
        StationRecord current = host.readRecord();
        if (!StationController.canCraftAt(current, player, host.level().getGameTime())) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        StationRecord.Selection prev = current.selection() != null ? current.selection() : StationRecord.Selection.empty();
        int delta = buttonIndex == 0 ? -1 : 1;
        int nextPage = Math.max(0, prev.page() + delta);
        if (host.kind() == StationKind.SALVAGING) {
            int batchCount = Math.max(1, current.rolesOf(StationRecord.Role.BATCH).size());
            nextPage = Math.floorMod(prev.page() + delta, batchCount);
        }
        StationRecord.Selection nextSel = new StationRecord.Selection(prev.choice(), prev.affix(), prev.mode(), prev.recipe(), nextPage);
        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord next = ctx.before().toBuilder()
                    .bumpRevision()
                    .owner(player.getUUID())
                    .selection(nextSel)
                    .build();
            host.writeRecord(next);
            return next;
        });
        if (outcome.committed() && outcome.value() != null) {
            host.level().playSound(null, host.pos(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.2F);
            refreshQuoteAndSync(host, player, outcome.value());
        }
        return StationReason.OK;
    }

    /** Pressing the front confirmation seal transitions READY -> ARMING (never skips confirmation). */
    public static StationReason handleSealPress(StationHost host, ServerPlayer player, ItemStack held) {
        if (!held.isEmpty()) {
            notifyRejection(player, StationReason.WRONG_HAND);
            return StationReason.WRONG_HAND;
        }
        StationAdapter adapter = StationController.adapter(host.kind());
        if (adapter == null) return StationReason.DISABLED;

        StationRecord current = host.readRecord();
        long now = host.level().getGameTime();
        if (!StationController.canCraftAt(current, player, now)) {
            notifyRejection(player, StationReason.NOT_OWNER);
            return StationReason.NOT_OWNER;
        }
        if (current.phase() == StationRecord.Phase.ARMING) {
            // Already arming: client must acknowledge control release & send fresh confirm intent.
            notifyRejection(player, StationReason.RELEASE_FIRST);
            return StationReason.RELEASE_FIRST;
        }

        long epoch = StationController.ruleEpoch();
        Quote quote = adapter.inspect(host, current, player, epoch);
        if (!quote.ready()) {
            notifyRejection(player, quote.reason());
            refreshQuoteAndSync(host, player, current);
            return quote.reason();
        }

        Optional<StationSession> sessionOpt = ClaimManager.acquire(
                player.getUUID(), host.level().dimension(), host.pos(), current.incarnation(), host.kind(), now);
        if (sessionOpt.isEmpty()) {
            notifyRejection(player, StationReason.BUSY);
            return StationReason.BUSY;
        }
        StationSession session = sessionOpt.get();

        StationTransaction.Outcome<StationRecord> outcome = StationTransaction.execute(host, ctx -> {
            StationRecord next = ctx.before().toBuilder()
                    .bumpRevision()
                    .owner(player.getUUID())
                    .phase(StationRecord.Phase.ARMING)
                    .build();
            host.writeRecord(next);
            return next;
        });
        if (!outcome.committed() || outcome.value() == null) {
            notifyRejection(player, outcome.reason());
            return outcome.reason();
        }

        int countInTicks = ServerConfig.get(ServerConfig.COUNT_IN_TICKS);
        session.setCurrentQuote(quote);
        session.beginArming(quote.quoteId(), now, countInTicks);
        host.level().playSound(null, host.pos(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.7F, 0.95F);

        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) {
            bridge.broadcastView(host.level(), host.pos(), outcome.value(), session);
            bridge.sendOwnerView(player, session, outcome.value(), quote);
        }
        return StationReason.OK;
    }

    public static void refreshQuoteAndSync(StationHost host, ServerPlayer player, StationRecord record) {
        long now = host.level().getGameTime();
        StationAdapter adapter = StationController.adapter(host.kind());
        Quote quote = adapter != null
                ? adapter.inspect(host, record, player, StationController.ruleEpoch())
                : Quote.unavailable(host.kind(), StationRecord.Op.REFORGE, StationReason.DISABLED, StationController.ruleEpoch());

        // Promote STAGED -> READY or demote READY -> STAGED based on fresh quote.
        StationRecord finalRec = record;
        if (record.phase() == StationRecord.Phase.STAGED && quote.ready()) {
            StationRecord promoted = record.toBuilder().phase(StationRecord.Phase.READY).build();
            host.writeRecord(promoted);
            finalRec = promoted;
        } else if (record.phase() == StationRecord.Phase.READY && !quote.ready()) {
            StationRecord demoted = record.toBuilder().phase(StationRecord.Phase.STAGED).build();
            host.writeRecord(demoted);
            finalRec = demoted;
        }

        Optional<StationSession> sessionOpt = ClaimManager.acquire(
                player.getUUID(), host.level().dimension(), host.pos(), finalRec.incarnation(), host.kind(), now);
        StationSession session = sessionOpt.orElse(null);
        if (session != null) {
            session.setCurrentQuote(quote);
        }
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) {
            bridge.broadcastView(host.level(), host.pos(), finalRec, session);
            if (session != null) {
                bridge.sendOwnerView(player, session, finalRec, quote);
            }
        }
    }

    private static void afterMutationSync(StationHost host, ServerPlayer player, StationRecord record) {
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (record.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
            StationIndex.markEmpty(host.level().dimension(), host.pos());
            ClaimManager.detachAt(host.level().dimension(), host.pos(), StationReason.OK);
            if (bridge != null) {
                bridge.sendForget(host.level(), host.pos(), record, StationReason.OK);
            }
            return;
        }
        refreshQuoteAndSync(host, player, record);
    }

    private static StationRecord finalizePhaseAfterRemoval(StationHost host, StationRecord.Builder b) {
        List<StationRecord.RoleEntry> roles = b.rolesView();
        boolean hasOutput = false;
        for (StationRecord.RoleEntry e : roles) {
            if (e.role() == StationRecord.Role.TRAY || e.role() == StationRecord.Role.OVERFLOW) {
                hasOutput = true;
                break;
            }
        }
        boolean hasNative = host.hasAnyNativeItems();
        if (hasOutput || (host.kind() == StationKind.SALVAGING && hasNative)) {
            b.phase(StationRecord.Phase.OUTPUT);
        } else if (!roles.isEmpty() || hasNative) {
            b.phase(StationRecord.Phase.STAGED);
        } else {
            // Fully drained: clear owner while keeping current incarnation on this final record so ForgetS2C
            // matches the client's cached view cleanly; the next fresh claim allocates a brand-new incarnation.
            b.phase(StationRecord.Phase.EMPTY)
                    .owner(null)
                    .ownerUntil(0L)
                    .selection(null);
        }
        return b.build();
    }

    private static int mapRoleToNativeSlot(StationKind kind, StationRecord.Role role) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> switch (role) {
                case MATERIAL -> 0;
                case REBIRTH -> 1;
                default -> -1;
            };
            case AUGMENTING -> role == StationRecord.Role.ENHANCEMENT ? 0 : -1;
            default -> -1;
        };
    }

    private static int resolveSelectedBatchIndex(StationRecord record) {
        List<StationRecord.RoleEntry> batch = record.rolesOf(StationRecord.Role.BATCH);
        if (batch.isEmpty()) return 0;
        int page = record.selection() != null ? record.selection().page() : 0;
        int idx = Math.floorMod(page, batch.size());
        return batch.get(idx).index();
    }

    private static void sendOnboardingHint(ServerPlayer player, StationKind kind) {
        int step = HINT_CYCLE.merge(player.getUUID(), 1, (a, b) -> (a + 1) % 3);
        String suffix = switch (step % 3) {
            case 0 -> "place";
            case 1 -> "work";
            default -> "collect";
        };
        player.displayClientMessage(Component.translatable("station.immersive_apotheosis.guide." + kind.id + "." + suffix), true);
    }

    private static void notifyRejection(ServerPlayer player, StationReason reason) {
        StationController.recordSanitizedReason(reason);
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) {
            bridge.sendActionHint(player, reason);
        } else {
            player.displayClientMessage(Component.translatable(reason.translationKey()), true);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.STONE_HIT, SoundSource.BLOCKS, 0.5F, 0.7F);
    }

    private StationRouter() {}
}
