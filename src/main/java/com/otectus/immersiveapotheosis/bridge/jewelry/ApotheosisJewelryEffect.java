package com.otectus.immersiveapotheosis.bridge.jewelry;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.category.ApothicCuriosExclusion;
import com.otectus.immersiveapotheosis.category.WornAffixes;
import com.otectus.immersivejewelry.api.effect.EffectDescription;
import com.otectus.immersivejewelry.api.effect.JewelryContext;
import com.otectus.immersivejewelry.api.effect.JewelryEffect;
import com.otectus.immersivejewelry.api.effect.JewelryHook;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.level.BlockEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

    private record AppliedMod(Attribute attribute, UUID id) {}

    private final WornAffixes worn;
    private final List<WornAffixes.Mod> modifiers;
    private final boolean runsHooks;
    /** Exact applied modifier UUIDs per (playerUUID + ":" + slot) so reload/replace removes every prior UUID once. */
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

    private static UUID uuid(JewelryContext ctx, int index) {
        return UUID.nameUUIDFromBytes(("immersive_apotheosis:" + ctx.slot() + "/" + index).getBytes(StandardCharsets.UTF_8));
    }

    private static String slotKey(JewelryContext ctx) {
        return ctx.player().getUUID() + ":" + ctx.slot();
    }

    @Override
    public void onEquip(JewelryContext ctx) {
        onUnequip(ctx); // Always clean any stale UUIDs before applying new transient modifiers.
        if (!BridgeBootstrap.active("immersive_jewelry")) return;
        List<AppliedMod> applied = new ArrayList<>(modifiers.size());
        for (int i = 0; i < modifiers.size(); i++) {
            WornAffixes.Mod m = modifiers.get(i);
            AttributeInstance instance = ctx.player().getAttribute(m.attribute());
            if (instance == null) continue;
            UUID id = uuid(ctx, i);
            instance.removeModifier(id);
            instance.addTransientModifier(new AttributeModifier(id, "Immersive Apotheosis", m.amount(), m.operation()));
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
            if (instance != null) instance.removeModifier(uuid(ctx, i));
        }
    }

    @Override
    public void onOutgoingDamage(JewelryContext ctx, LivingHurtEvent event) {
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
    public void onIncomingDamage(JewelryContext ctx, LivingHurtEvent event) {
        if (!runsHooks) return;
        float amount = event.getAmount();
        for (AffixInstance a : worn.active()) amount = a.onHurt(event.getSource(), ctx.player(), amount);
        amount = worn.gems().onHurt(event.getSource(), ctx.player(), amount);
        event.setAmount(amount);
    }

    @Override
    public void onDamageTaken(JewelryContext ctx, LivingDamageEvent event) {
        if (!runsHooks) return;
        Entity attacker = event.getSource().getEntity();
        if (attacker == null) return;
        for (AffixInstance a : worn.active()) a.doPostHurt(ctx.player(), attacker);
        worn.gems().doPostHurt(ctx.player(), attacker);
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
        if (!(projectile instanceof AbstractArrow arrow)) return;
        for (AffixInstance a : worn.active()) a.onArrowFired(ctx.player(), arrow);
        worn.gems().onArrowFired(ctx.player(), arrow);
    }

    /** The modifiers this effect applies (tests). */
    List<WornAffixes.Mod> modifiers() {
        return new ArrayList<>(modifiers);
    }
}
