package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.category.WornAffixes;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.AttributeTooltipContext;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;

/**
 * Worn jewelry's Apotheosis contributions rendered from the single {@link WornAffixes} resolver (§4.1 / D13):
 * scaled attribute modifiers, hook-only active affixes, rarity cap notice, unsupported-at-cap warning,
 * dormant entries, and hidden/unavailable gem warning.
 */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class JewelryAffixTooltip {
    private static final String KEY = "tooltip.immersive_apotheosis.jewelry.";
    private static final ResourceLocation DISPLAY = ImmersiveApotheosis.id("jewelry_display");

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        WornAffixes.of(event.getItemStack()).ifPresent(worn -> {
            List<WornAffixes.Mod> mods = worn.modifiers();
            List<AffixInstance> hookOnly = worn.hookOnlyActive();
            if (mods.isEmpty() && hookOnly.isEmpty() && worn.dormant().isEmpty()
                    && worn.unsupported().isEmpty() && !worn.hasHiddenGems()) {
                return;
            }
            AttributeTooltipContext ctx = AttributeTooltipContext.of(event.getEntity(), event.getContext(), event.getFlags());
            List<Component> tip = event.getToolTip();
            tip.add(Component.translatable(KEY + "worn").withStyle(ChatFormatting.GRAY));
            for (WornAffixes.Mod m : mods) {
                AttributeModifier modifier = new AttributeModifier(DISPLAY, m.amount(), m.operation());
                tip.add(Component.literal(" ").append(m.attribute().value().toComponent(modifier, event.getFlags())));
            }
            for (AffixInstance a : hookOnly) {
                tip.add(Component.literal(" ").append(a.getDescription(ctx).withStyle(ChatFormatting.BLUE)));
            }
            if (worn.rarityCap() != null) {
                tip.add(Component.translatable(KEY + "capped", worn.rarityCap().toComponent()).withStyle(ChatFormatting.DARK_GRAY));
            }
            for (AffixInstance a : worn.unsupported()) {
                tip.add(Component.translatable(KEY + "unsupported", a.getName(true)).withStyle(ChatFormatting.DARK_RED));
            }
            for (AffixInstance a : worn.dormant()) {
                tip.add(Component.translatable(KEY + "dormant", a.getName(true)).withStyle(ChatFormatting.DARK_GRAY));
            }
            if (worn.hasHiddenGems()) {
                tip.add(Component.translatable(KEY + "hidden_gems", worn.effectiveSockets()).withStyle(ChatFormatting.GOLD));
            }
        });
    }

    private JewelryAffixTooltip() {}
}
