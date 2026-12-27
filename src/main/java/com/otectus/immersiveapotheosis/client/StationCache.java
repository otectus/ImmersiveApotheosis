package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.network.ForgetS2C;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.RulesS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.network.StationWire;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-local cache of redacted public station projections, private owner quotes, and synced server rules.
 * Owner messages never populate public caches; stale revisions/sequences are discarded (§2.5).
 */
public final class StationCache {
    public record Key(ResourceLocation dimension, BlockPos pos) {
        public Key { pos = pos.immutable(); }
    }

    public record AnchoredVerdict(ResolvedS2C resolved, StationRecord.Op op, OwnerViewS2C before, long receivedMs) {}

    private static volatile RulesS2C rules = defaultRules();
    private static volatile boolean rulesSynced;
    private static final Map<Key, StationViewS2C> PUBLIC_VIEWS = new ConcurrentHashMap<>();
    private static final Map<Key, Long> LAST_SEQUENCES = new ConcurrentHashMap<>();
    @Nullable private static volatile OwnerViewS2C ownerView;
    @Nullable private static volatile AnchoredVerdict anchoredVerdict;
    private static final Set<UUID> SEEN_VERDICT_TX = ConcurrentHashMap.newKeySet();

    private static RulesS2C defaultRules() {
        return new RulesS2C(1L, 0x3F, false, true, true, 1000, 40, 600, 1200, 100, 450,
                RulesS2C.FLAG_ALLOW_TOGGLE_HOLD | RulesS2C.FLAG_SHORT_SALVAGE | RulesS2C.FLAG_HANDS_ON_SIGILS);
    }

    public static RulesS2C rules() { return rules; }

    public static boolean hasSyncedRules() { return rulesSynced; }

    public static void putRules(RulesS2C next) {
        if (next.epoch() < rules.epoch()) return;
        rules = next;
        rulesSynced = true;
    }

    public static void putPublicView(StationViewS2C view) {
        if (view.epoch() < rules.epoch()) return;
        Key key = new Key(view.host().dimension(), view.host().pos());
        StationViewS2C prev = PUBLIC_VIEWS.get(key);
        if (prev != null && prev.host().incarnation().equals(view.host().incarnation())) {
            if (view.revision() < prev.revision()) return;
            Long lastSeq = LAST_SEQUENCES.get(key);
            if (lastSeq != null && view.sequence() <= lastSeq && view.revision() == prev.revision()) return;
        }
        AnchoredVerdict av = anchoredVerdict;
        if (av != null && samePlace(av.resolved().host(), view.host()) && superseded(av.resolved(), view)) {
            dismissVerdict();
        }
        OwnerViewS2C owner = ownerView;
        if (owner != null && samePlace(owner.header().host(), view.host())
                && !owner.header().host().equals(view.host())) ownerView = null;
        if (view.phase() == StationRecord.Phase.EMPTY && view.views().isEmpty()) {
            PUBLIC_VIEWS.remove(key);
            LAST_SEQUENCES.remove(key);
            OwnerViewS2C ov = ownerView;
            if (ov != null && ov.header().host().dimension().equals(view.host().dimension())
                    && ov.header().host().pos().equals(view.host().pos())) {
                ownerView = null;
            }
            return;
        }
        PUBLIC_VIEWS.put(key, view);
        LAST_SEQUENCES.put(key, view.sequence());
    }

    @Nullable
    public static StationViewS2C getPublicView(ResourceLocation dim, BlockPos pos) {
        return PUBLIC_VIEWS.get(new Key(dim, pos));
    }

    @Nullable
    public static StationViewS2C getPublicView(Level level, BlockPos pos) {
        return getPublicView(level.dimension().location(), pos);
    }

    public static Collection<StationViewS2C> allPublicViews() {
        return PUBLIC_VIEWS.values();
    }

    public static boolean isOccupied(Level level, BlockPos pos) {
        StationViewS2C v = getPublicView(level, pos);
        if (v == null) return false;
        return v.phase() != StationRecord.Phase.EMPTY || !v.views().isEmpty();
    }

    public static boolean isSuppressingNativeArt(Level level, BlockPos pos) {
        StationViewS2C v = getPublicView(level, pos);
        if (v == null) return false;
        return v.phase() != StationRecord.Phase.EMPTY || !v.views().isEmpty();
    }

    private static boolean samePlace(StationWire.HostRef a, StationWire.HostRef b) {
        return a.pos().equals(b.pos()) && a.dimension().equals(b.dimension());
    }

    static boolean superseded(ResolvedS2C result, StationViewS2C view) {
        return !result.host().equals(view.host()) || view.revision() > result.revision()
                || view.revision() == result.revision() && view.phase() != StationRecord.Phase.OUTPUT
                && view.phase() != StationRecord.Phase.RECOVERY && view.phase() != StationRecord.Phase.STAGED
                && view.phase() != StationRecord.Phase.READY;
    }

    public static void putOwnerView(OwnerViewS2C view) {
        if (view.header().epoch() < rules.epoch()) return;
        var header = view.header();
        var current = getPublicView(header.host().dimension(), header.host().pos());
        if (current != null && current.host().equals(header.host()) && current.revision() > header.revision()) return;
        if (ownerView != null && ownerView.header().host().equals(header.host())
                && ownerView.header().revision() > header.revision()) return;
        ownerView = view;
    }

    @Nullable
    public static OwnerViewS2C ownerView() {
        return ownerView;
    }

    @Nullable
    public static OwnerViewS2C ownerViewFor(ResourceLocation dim, BlockPos pos) {
        OwnerViewS2C ov = ownerView;
        if (ov == null) return null;
        if (ov.header().host().dimension().equals(dim) && ov.header().host().pos().equals(pos)) return ov;
        return null;
    }

    public static void clearOwnerView() {
        ownerView = null;
    }

    public static void forget(ForgetS2C msg) {
        Key key = new Key(msg.host().dimension(), msg.host().pos());
        AnchoredVerdict av = anchoredVerdict;
        if (av != null && av.resolved().host().equals(msg.host()) && msg.revision() >= av.resolved().revision()) dismissVerdict();
        StationViewS2C existing = PUBLIC_VIEWS.get(key);
        if (existing != null && existing.host().equals(msg.host()) && msg.revision() >= existing.revision()) {
            PUBLIC_VIEWS.remove(key);
            LAST_SEQUENCES.remove(key);
        }
        OwnerViewS2C ov = ownerView;
        if (ov != null && ov.header().host().equals(msg.host()) && msg.revision() >= ov.header().revision()) {
            ownerView = null;
        }
    }

    public static boolean recordVerdictIfNew(ResolvedS2C resolved, StationRecord.Op op, OwnerViewS2C before, long nowMs) {
        UUID tx = resolved.txId();
        boolean nonZero = tx.getMostSignificantBits() != 0L || tx.getLeastSignificantBits() != 0L;
        if (nonZero && !SEEN_VERDICT_TX.add(tx)) {
            return false;
        }
        if (SEEN_VERDICT_TX.size() > 256) SEEN_VERDICT_TX.clear();
        StationViewS2C live = getPublicView(resolved.host().dimension(), resolved.host().pos());
        if (live != null && superseded(resolved, live)) return false;
        anchoredVerdict = new AnchoredVerdict(resolved, op, before, nowMs);
        return true;
    }

    @Nullable
    public static AnchoredVerdict anchoredVerdict() { return anchoredVerdict; }

    public static void dismissVerdict() { anchoredVerdict = null; }

    public static void clearAll() {
        PUBLIC_VIEWS.clear();
        LAST_SEQUENCES.clear();
        ownerView = null;
        anchoredVerdict = null;
        SEEN_VERDICT_TX.clear();
        StationScene.clearObserverState();
        rules = defaultRules();
        rulesSynced = false;
    }

    /** Resolves an Apotheosis 8.x {@link Purity} encoded as {@code apotheosis:purity/<name>}, or null. */
    @Nullable
    public static Purity parsePurity(@Nullable ResourceLocation id) {
        if (id == null) return null;
        String path = id.getPath();
        if (path.startsWith("purity/")) {
            path = path.substring("purity/".length());
        }
        for (Purity p : Purity.values()) {
            if (p.getSerializedName().equals(path)) return p;
        }
        return null;
    }

    /**
     * Reconstructs a safe cosmetic render-only {@link ItemStack} from a redacted {@link StationWire.VisibleRole}.
     * Never deserializes raw NBT from the network (§2.5).
     */
    public static ItemStack buildCosmeticStack(StationWire.VisibleRole role) {
        if (role.model() == StationWire.VisibleRole.MODEL_GEM && role.gem() != null && role.rarity() != null) {
            try {
                Gem gem = GemRegistry.INSTANCE.getValue(role.gem());
                Purity purity = parsePurity(role.rarity());
                if (gem != null && purity != null) {
                    ItemStack g = GemRegistry.createGemStack(gem, purity);
                    g.setCount(Math.max(1, Math.min(64, role.count())));
                    return g;
                }
            } catch (Throwable ignored) {}
        }
        Item item = BuiltInRegistries.ITEM.containsKey(role.item()) ? BuiltInRegistries.ITEM.get(role.item()) : null;
        if (item == null || item == Items.AIR) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item);
        stack.setCount(Math.max(1, Math.min(Math.max(1, stack.getMaxStackSize()), role.count())));
        if (role.damagePermille() > 0 && stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            int dmg = (int) Math.round(role.damagePermille() * stack.getMaxDamage() / 1000.0);
            stack.setDamageValue(Math.max(0, Math.min(stack.getMaxDamage() - 1, dmg)));
        }
        return stack;
    }

    private StationCache() {}
}
