package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.category.WornAffixes;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.attributeslib.api.IFormattableAttribute;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.UUID;

/**
 * Worn jewelry's Apotheosis contributions rendered from the single {@link WornAffixes} resolver (§4.1 / D13):
 * scaled attribute modifiers, hook-only active affixes, rarity cap notice, unsupported-at-cap warning,
 * dormant entries, and hidden/unavailable gem warning.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class JewelryAffixTooltip {
    private static final String KEY = "tooltip.immersive_apotheosis.jewelry.";
    private static final UUID DISPLAY = new UUID(0L, 0L);

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        WornAffixes.of(event.getItemStack()).ifPresent(worn -> {
            List<WornAffixes.Mod> mods = worn.modifiers();
            List<AffixInstance> hookOnly = worn.hookOnlyActive();
            if (mods.isEmpty() && hookOnly.isEmpty() && worn.dormant().isEmpty()
                    && worn.unsupported().isEmpty() && !worn.hasHiddenGems()) {
                return;
            }
            List<Component> tip = event.getToolTip();
            tip.add(Component.translatable(KEY + "worn").withStyle(ChatFormatting.GRAY));
            for (WornAffixes.Mod m : mods) {
                AttributeModifier modifier = new AttributeModifier(DISPLAY, "display", m.amount(), m.operation());
                tip.add(Component.literal(" ").append(IFormattableAttribute.toComponent(m.attribute(), modifier, event.getFlags())));
            }
            for (AffixInstance a : hookOnly) {
                tip.add(Component.literal(" ").append(a.getDescription().withStyle(ChatFormatting.BLUE)));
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
