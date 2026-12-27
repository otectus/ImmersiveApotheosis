package com.otectus.immersiveapotheosis.category;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.mixin.GemBonusAccessor;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.bonus.AttributeBonus;
import dev.shadowsoffire.apotheosis.socket.gem.bonus.DamageReductionBonus;
import dev.shadowsoffire.apotheosis.socket.gem.bonus.GemBonus;
import dev.shadowsoffire.apotheosis.socket.gem.bonus.MobEffectBonus;
import dev.shadowsoffire.apotheosis.socket.gem.bonus.MultiAttrBonus;
import dev.shadowsoffire.placebo.reload.RegistryCallback;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Every gem, from Apotheosis or any pack, also fits jewelry. After each gem reload (on the server, and on clients
 * after registry sync), each gem that has no explicit bonus for a jewelry category borrows one of its own transferable
 * bonuses via the typed {@link GemBonusAccessor} mixin (zero reflection, §4.1 / D13).
 *
 * <p>Tracks borrowed entries per reload generation so explicit pack entries are preserved and repeated syncs never
 * double-apply.
 */
public final class JewelryGemBonuses {
    private static final Map<JewelryCategories.Form, List<String>> PREFERRED = Map.of(
            JewelryCategories.Form.RING, List.of("melee_weapon", "light_weapon", "sword", "melee", "heavy_weapon", "weapon"),
            JewelryCategories.Form.BRACELET, List.of("ranged_weapon", "ranged", "bow", "crossbow", "light_weapon", "weapon"),
            JewelryCategories.Form.AMULET, List.of("core_armor", "chestplate", "armor", "shield"),
            JewelryCategories.Form.CIRCLET, List.of("helmet", "armor", "core_armor"));

    private static final Object LOCK = new Object();
    private static final Map<Gem, Set<LootCategory>> BORROWED_BY_GEM = new IdentityHashMap<>();
    private static final AtomicLong GENERATION = new AtomicLong(0L);

    private static volatile int gems;
    private static volatile int borrowed;
    private static volatile String failure;

    public static void register() {
        GemRegistry.INSTANCE.addCallback(RegistryCallback.create(
                registry -> onBeginReload(),
                registry -> augment()));
    }

    static void onBeginReload() {
        synchronized (LOCK) {
            BORROWED_BY_GEM.clear();
            GENERATION.incrementAndGet();
        }
    }

    static void augment() {
        synchronized (LOCK) {
            int count = 0;
            int added = 0;
            try {
                for (Gem gem : GemRegistry.INSTANCE.getValues()) {
                    count++;
                    if (!(gem instanceof GemBonusAccessor accessor)) {
                        throw new IllegalStateException("GemBonusAccessor mixin not applied to " + gem.getClass().getName());
                    }
                    Map<LootCategory, GemBonus> map = accessor.immersiveapotheosis$bonusMap();
                    if (map == null) continue;
                    List<GemBonus> allBonuses = new java.util.ArrayList<>();
                    List<GemBonus> baseBonuses = accessor.immersiveapotheosis$bonuses();
                    if (baseBonuses != null) allBonuses.addAll(baseBonuses);
                    List<GemBonus> extraBonuses = accessor.immersiveapotheosis$extraBonuses();
                    if (extraBonuses != null) allBonuses.addAll(extraBonuses);
                    Set<LootCategory> alreadyBorrowed = BORROWED_BY_GEM.computeIfAbsent(gem, g -> new HashSet<>());
                    for (Map.Entry<JewelryCategories.Form, LootCategory> e : JewelryCategories.categories().entrySet()) {
                        LootCategory cat = e.getValue();
                        if (alreadyBorrowed.contains(cat)) {
                            added++;
                            continue;
                        }
                        if (map.containsKey(cat)) continue; // Respect explicit data-defined jewelry bonus.
                        Optional<GemBonus> bonus = pick(allBonuses, e.getKey());
                        if (bonus.isPresent()) {
                            map.put(cat, bonus.get());
                            alreadyBorrowed.add(cat);
                            added++;
                        }
                    }
                }
                failure = null;
            } catch (Throwable t) {
                failure = t.getClass().getSimpleName() + ": " + t.getMessage();
                ImmersiveApotheosis.LOGGER.warn("Could not apply jewelry gem bonuses; borrowing disabled for this reload", t);
            }
            gems = count;
            borrowed = added;
        }
    }

    static Optional<GemBonus> pick(List<GemBonus> bonuses, JewelryCategories.Form form) {
        for (String key : PREFERRED.get(form)) {
            for (GemBonus b : bonuses) {
                if (transferable(b) && b.getGemClass().key().contains(key)) return Optional.of(b);
            }
        }
        return bonuses.stream().filter(JewelryGemBonuses::transferable).findFirst();
    }

    private static boolean transferable(GemBonus bonus) {
        return bonus instanceof AttributeBonus || bonus instanceof MultiAttrBonus || bonus instanceof DamageReductionBonus
                || bonus instanceof MobEffectBonus;
    }

    public static long generation() {
        return GENERATION.get();
    }

    public static int gemCount() {
        return gems;
    }

    public static int borrowedCount() {
        return borrowed;
    }

    public static boolean hasFailure() {
        return failure != null;
    }

    /** For the report: gems seen, jewelry bonuses borrowed, and failure diagnostic if broken. */
    public static String status() {
        return failure != null ? "failed: " + failure : gems + " gems, " + borrowed + " jewelry bonuses (gen " + GENERATION.get() + ")";
    }

    /** Test helper: snapshot borrowed categories for a gem. */
    public static Set<LootCategory> borrowedFor(Gem gem) {
        synchronized (LOCK) {
            Set<LootCategory> set = BORROWED_BY_GEM.get(gem);
            return set == null ? Set.of() : Collections.unmodifiableSet(new HashSet<>(set));
        }
    }

    private JewelryGemBonuses() {}
}
