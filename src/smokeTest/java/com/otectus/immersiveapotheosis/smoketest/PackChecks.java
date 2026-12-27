package com.otectus.immersiveapotheosis.smoketest;

import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.bridge.tanning.LeatherSalvage;
import com.otectus.immersiveapotheosis.category.ApothicCuriosExclusion;
import com.otectus.immersiveapotheosis.category.JewelryCategories;
import com.otectus.immersiveapotheosis.category.WornAffixes;
import com.otectus.immersivejewelry.api.gem.GemData;
import com.otectus.immersivejewelry.data.JewelryDefinitions;
import com.otectus.immersivejewelry.jewelry.JewelryFactory;
import com.otectus.immersivesmithing.quality.MakersMark;
import com.otectus.immersivesmithing.quality.QualityData;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Full-modpack acceptance checks (§5 6B).
 * Explicitly distinguishes expected bridge absence ({@code ABSENT}) from a failed present bridge ({@code FAILED}).
 */
final class PackChecks {

    static void run(ServerPlayer player, Map<String, Object> out) {
        ServerLevel level = player.serverLevel();

        // Distinguish expected ABSENT from FAILED present bridges (§5 6B).
        BridgeBootstrap.status().forEach((mod, status) -> {
            out.put("fact_bridge_status_" + mod, status.name());
            boolean loaded = ModList.get().isLoaded(mod);
            if (loaded) {
                out.put("bridge_" + mod + "_healthy", status == BridgeBootstrap.Status.ACTIVE);
            }
        });

        boolean hasApothicCurios = ModList.get().isLoaded("apothiccurios") && ModList.get().isLoaded("curios");
        out.put("fact_apothiccurios_status", ApothicCuriosExclusion.status().name());
        if (hasApothicCurios) {
            out.put("apothiccurios_exclusion_applied", ApothicCuriosExclusion.status() == ApothicCuriosExclusion.Status.APPLIED);
        }

        // Enchanting table ownership check (never interfered with by Immersive Apotheosis).
        BlockPos table = player.blockPosition().offset(0, 0, -3);
        level.setBlockAndUpdate(table, Blocks.ENCHANTING_TABLE.defaultBlockState());
        BlockEntity tile = level.getBlockEntity(table);
        out.put("fact_enchanting_table_tile", tile == null ? "none" : tile.getClass().getName());

        List<String> order = lootModifierOrder();
        int affixLoot = order.indexOf("apotheosis:affix_loot");
        int forged = order.indexOf("immersive_smithing:forged_loot");
        out.put("fact_loot_modifier_order", "affix_loot@" + affixLoot + ", forged_loot@" + forged + " of " + order.size());

        if (BridgeBootstrap.active("immersive_smithing")) {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            new QualityData(95, 95, false).apply(sword);
            MakersMark.stamp(sword, player);
            out.put("masterwork_socket_floor", SocketHelper.getSockets(sword) == 2);
        }

        if (BridgeBootstrap.active("immersive_tanning")) {
            out.put("leather_salvage_rewritten",
                    LeatherSalvage.rewritten().contains(ResourceLocation.fromNamespaceAndPath("apotheosis", "salvaging/other/leather_horse_armor")));
        }

        if (BridgeBootstrap.active("immersive_jewelry")) {
            JewelryDefinitions defs = JewelryDefinitions.server();
            GemData stone = JewelryFactory.sampleCut(defs.gem(ResourceLocation.fromNamespaceAndPath("immersive_jewelry", "ruby")),
                    defs.cut(ResourceLocation.fromNamespaceAndPath("immersive_jewelry", "round")), 0.95F);
            ItemStack ring = JewelryFactory.jewelry(ResourceLocation.fromNamespaceAndPath("immersive_jewelry", "ring"),
                    JewelryFactory.metal(defs, ResourceLocation.withDefaultNamespace("gold")), List.of(stone), null, null, 0.95F, 0.95F, "PackTest");
            out.put("jewelry_category", JewelryCategories.isJewelry(LootCategory.forItem(ring)));
            ItemStack reforged = LootController.createLootItem(ring.copy(),
                    RarityRegistry.INSTANCE.getValue(ResourceLocation.fromNamespaceAndPath("apotheosis", "rare")),
                    GenContext.dummy(RandomSource.create(3)));
            out.put("jewelry_affixes_written", !AffixHelper.getAffixes(reforged).isEmpty());
            out.put("jewelry_affixes_apply", WornAffixes.of(reforged).map(w -> !w.modifiers().isEmpty()).orElse(false));
            out.put("jewelry_socket_cap", SocketHelper.getSockets(ring) == 1);
        }
    }

    @SuppressWarnings("unchecked")
    static List<String> lootModifierOrder() {
        try {
            java.lang.reflect.Method getter = net.neoforged.neoforge.common.NeoForgeEventHandler.class.getDeclaredMethod("getLootModifierManager");
            getter.setAccessible(true);
            Object manager = getter.invoke(null);
            for (Field field : manager.getClass().getDeclaredFields()) {
                if (!Map.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                Map<ResourceLocation, ?> map = (Map<ResourceLocation, ?>) field.get(manager);
                List<String> out = new ArrayList<>();
                map.keySet().forEach(k -> out.add(k.toString()));
                return out;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of("unreadable: " + e);
        }
        return List.of();
    }

    private PackChecks() {}
}
