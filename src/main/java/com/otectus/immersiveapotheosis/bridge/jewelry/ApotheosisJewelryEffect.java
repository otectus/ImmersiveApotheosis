package com.otectus.immersiveapotheosis.bridge.jewelry;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.category.ApothicCuriosExclusion;
import com.otectus.immersiveapotheosis.category.WornAffixes;
import com.otectus.immersivejewelry.api.effect.EffectDescription;
import com.otectus.immersivejewelry.api.effect.JewelryContext;
import com.otectus.immersivejewelry.api.effect.JewelryEffect;
import com.otectus.immersivejewelry.api.effect.JewelryHook;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A worn piece's Apotheosis affixes and socketed gems, run as one Immersive Jewelry effect: attribute modifiers on
 * equip (scaled, cleanly removed on unequip/replace/reload), and affix/gem hooks through Jewelry's own dispatch.
 */
final class ApotheosisJewelryEffect extends JewelryEffect {
    private static final Set<JewelryHook> HOOKS = EnumSet.of(JewelryHook.OUTGOING_DAMAGE, JewelryHook.INCOMING_DAMAGE,
            JewelryHook.DAMAGE_TAKEN, JewelryHook.BLOCK_BREAK, JewelryHook.PROJECTILE_FIRED);

    private static final AtomicBoolean LOGGED_CURIOS_FALLBACK = new AtomicBoolean(false);
    private static final ThreadLocal<Boolean> IN_OUTGOING_HOOK = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private record AppliedMod(Holder<Attribute> attribute, ResourceLocation id) {}

    private final WornAffixes worn;
    private final List<WornAffixes.Mod> modifiers;
    private final boolean runsHooks;
    /** Exact applied modifier IDs per (playerUUID + ":" + slot) so reload/replace removes every prior ID once. */
    private final Map<String, List<AppliedMod>> appliedBySlot = new ConcurrentHashMap<>();

    ApotheosisJewelryEffect(WornAffixes worn) {
        this.worn = worn;
        this.modifiers = worn.modifiers();
        this.runsHooks = ApothicCuriosExclusion.jewelryRunsHooks();
        if (!this.runsHooks && LOGGED_CURIOS_FALLBACK.compareAndSet(false, true)) {
            ImmersiveApotheosis.LOGGER.warn(
                    "ApothicCurios exclusion mixin did not apply; suppressing overlapping worn jewelry hook dispatch "
                            + "to prevent double firing while keeping unrelated curios intact");
        }
    }

    @Override
    public Set<JewelryHook> hooks() {
        return runsHooks && BridgeBootstrap.active("immersive_jewelry") ? HOOKS : Set.of();
    }

    @Override
    public void describe(EffectDescription out) {
        // Shown by the hub's own tooltip section (client/JewelryAffixTooltip), from the same WornAffixes resolution.
    }

    private static ResourceLocation modifierId(JewelryContext ctx, int index) {
        String rawSlot = String.valueOf(ctx.slot()).toLowerCase(Locale.ROOT);
        StringBuilder clean = new StringBuilder(rawSlot.length());
        for (int i = 0; i < rawSlot.length(); i++) {
            char c = rawSlot.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '/') {
                clean.append(c);
            } else {
                clean.append('_');
            }
        }
        return ImmersiveApotheosis.id("jewelry/" + clean + "/" + index);
    }

    private static String slotKey(JewelryContext ctx) {
        return ctx.player().getUUID() + ":" + ctx.slot();
    }

    @Override
    public void onEquip(JewelryContext ctx) {
        onUnequip(ctx); // Always clean any stale modifier IDs before applying new transient modifiers.
        if (!BridgeBootstrap.active("immersive_jewelry")) return;
        List<AppliedMod> applied = new ArrayList<>(modifiers.size());
        for (int i = 0; i < modifiers.size(); i++) {
            WornAffixes.Mod m = modifiers.get(i);
            AttributeInstance instance = ctx.player().getAttribute(m.attribute());
            if (instance == null) continue;
            ResourceLocation id = modifierId(ctx, i);
            instance.removeModifier(id);
            instance.addTransientModifier(new AttributeModifier(id, m.amount(), m.operation()));
            applied.add(new AppliedMod(m.attribute(), id));
        }
        if (!applied.isEmpty()) {
            appliedBySlot.put(slotKey(ctx), List.copyOf(applied));
        }
    }

    @Override
    public void onUnequip(JewelryContext ctx) {
        List<AppliedMod> prev = appliedBySlot.remove(slotKey(ctx));
        if (prev != null) {
            for (AppliedMod am : prev) {
                AttributeInstance instance = ctx.player().getAttribute(am.attribute());
                if (instance != null) instance.removeModifier(am.id());
            }
            return;
        }
        // Fallback cleanup if unequip is called on a freshly reconstructed instance.
        for (int i = 0; i < modifiers.size(); i++) {
            AttributeInstance instance = ctx.player().getAttribute(modifiers.get(i).attribute());
            if (instance != null) instance.removeModifier(modifierId(ctx, i));
        }
    }

    @Override
    public void onOutgoingDamage(JewelryContext ctx, LivingDamageEvent.Pre event) {
        if (!runsHooks || Boolean.TRUE.equals(IN_OUTGOING_HOOK.get())) return;
        IN_OUTGOING_HOOK.set(Boolean.TRUE);
        try {
            for (AffixInstance a : worn.active()) a.doPostAttack(ctx.player(), event.getEntity());
            worn.gems().doPostAttack(ctx.player(), event.getEntity());
        } finally {
            IN_OUTGOING_HOOK.set(Boolean.FALSE);
        }
    }

    @Override
    public void onIncomingDamage(JewelryContext ctx, LivingDamageEvent.Pre event) {
        if (!runsHooks) return;
        float amount = event.getNewDamage();
        for (AffixInstance a : worn.active()) amount = a.onHurt(event.getSource(), ctx.player(), amount);
        amount = worn.gems().onHurt(event.getSource(), ctx.player(), amount);
        event.setNewDamage(amount);
    }

    @Override
    public void onDamageTaken(JewelryContext ctx, LivingDamageEvent.Post event) {
        if (!runsHooks) return;
        if (event.getSource() == null) return;
        for (AffixInstance a : worn.active()) a.doPostHurt(ctx.player(), event.getSource());
        worn.gems().doPostHurt(ctx.player(), event.getSource());
    }

    @Override
    public void onBlockBreak(JewelryContext ctx, BlockEvent.BreakEvent event) {
        if (!runsHooks) return;
        for (AffixInstance a : worn.active()) a.onBlockBreak(ctx.player(), event.getLevel(), event.getPos(), event.getState());
        worn.gems().onBlockBreak(ctx.player(), event.getLevel(), event.getPos(), event.getState());
    }

    @Override
    public void onProjectileFired(JewelryContext ctx, Projectile projectile) {
        if (!runsHooks) return;
        for (AffixInstance a : worn.active()) a.onProjectileFired(ctx.player(), projectile);
        worn.gems().onProjectileFired(ctx.player(), projectile);
    }

    /** The modifiers this effect applies (tests). */
    List<WornAffixes.Mod> modifiers() {
        return new ArrayList<>(modifiers);
    }
}
