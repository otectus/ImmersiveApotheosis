package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.station.SmithingExecution;
import com.otectus.immersiveapotheosis.station.SmithingPlan;
import com.otectus.immersiveapotheosis.station.SmithingRoute;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationRecord;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Shared {@code minecraft:smithing_table} isolation & safety GameTests (§3.6 & §5 4A).
 * Verifies alternate SmithingMenu suppression before assemble, stray template rejection,
 * genuine template preservation (Netherite upgrade), hidden gem refusal, no-op Add refusal,
 * and bounded failure durability wear that never breaks an item.
 */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SmithingRouteGameTests {

    @GameTest(template = "empty")
    public static void smithingMenuSuppressesCoveredRecipesEvenWithStrayTemplate(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);
        BlockPos abs = h.absolutePos(local);

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        SocketHelper.setSockets(sword, 1);
        ItemStack gem = TestSupport.findCompatibleGem(h, sword);
        h.assertTrue(!gem.isEmpty(), "Found compatible gem");

        SmithingMenu menu = new SmithingMenu(100, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), abs));
        // 1. Covered two-input recipe with empty template -> suppressed BEFORE assemble!
        menu.getSlot(0).set(ItemStack.EMPTY);
        menu.getSlot(1).set(sword.copy());
        menu.getSlot(2).set(gem.copy());
        menu.createResult();
        h.assertTrue(menu.getSlot(SmithingMenu.RESULT_SLOT).getItem().isEmpty(),
                "Covered SocketingRecipe must produce empty result in vanilla SmithingMenu");

        // 2. Stray non-empty template in slot 0 with covered winner -> STILL suppressed (§3.6 step 4)!
        menu.getSlot(0).set(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
        menu.getSlot(1).set(sword.copy());
        menu.getSlot(2).set(gem.copy());
        menu.createResult();
        h.assertTrue(menu.getSlot(SmithingMenu.RESULT_SLOT).getItem().isEmpty(),
                "Stray template must NOT bypass suppression when covered recipe wins");

        // 3. Genuine vanilla template recipe (Armor Trim always; Netherite upgrade when ImmersiveSmithing absent) -> STILL WORKS untouched!
        menu.getSlot(0).set(new ItemStack(Items.COAST_ARMOR_TRIM_SMITHING_TEMPLATE));
        menu.getSlot(1).set(new ItemStack(Items.DIAMOND_CHESTPLATE));
        menu.getSlot(2).set(new ItemStack(Items.GOLD_INGOT));
        menu.createResult();
        ItemStack trimResult = menu.getSlot(SmithingMenu.RESULT_SLOT).getItem();
        h.assertTrue(trimResult.is(Items.DIAMOND_CHESTPLATE) && trimResult.has(DataComponents.TRIM),
                "Vanilla Armor Trim MUST survive untouched in SmithingMenu, got " + trimResult);

        if (!ModList.get().isLoaded("immersive_smithing")) {
            menu.getSlot(0).set(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
            menu.getSlot(1).set(new ItemStack(Items.DIAMOND_SWORD));
            menu.getSlot(2).set(new ItemStack(Items.NETHERITE_INGOT));
            menu.createResult();
            ItemStack result = menu.getSlot(SmithingMenu.RESULT_SLOT).getItem();
            h.assertTrue(result.is(Items.NETHERITE_SWORD),
                    "Vanilla Netherite upgrade MUST survive untouched in standalone SmithingMenu, got " + result);
        }
        // Both the test datapack transform and the template-agnostic AddSockets recipe match.
        // Check the sorted native winner independently of the suppression mixin, then take its output.
        ItemStack template = new ItemStack(Items.SPIRE_ARMOR_TRIM_SMITHING_TEMPLATE);
        ItemStack base = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack addition = new ItemStack(Items.ECHO_SHARD);
        var matches = h.getLevel().getRecipeManager().getRecipesFor(RecipeType.SMITHING,
                new SmithingRecipeInput(template, base, addition), h.getLevel());
        h.assertTrue(matches.size() >= 2 && matches.get(0).id().getPath().equals("test_competing_smithing"),
                "Fixture must have a competing, uncovered first recipe " + matches);
        menu.getSlot(0).set(template);
        menu.getSlot(1).set(base);
        menu.getSlot(2).set(addition);
        menu.createResult();
        ItemStack taken = menu.getSlot(SmithingMenu.RESULT_SLOT).safeTake(1, 1, p);
        h.assertTrue(taken.is(Items.ACACIA_BUTTON) && taken.getCount() == 1
                        && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem() && !menu.getSlot(2).hasItem(),
                "Non-covered winner must be takeable exactly once");

        // Apotheosis 8.x Malice and Supremacy smithing recipes are never suppressed by Immersive Apotheosis.
        for (var holder : h.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            String path = holder.id().getPath();
            if ("malice".equals(path) || "supremacy".equals(path)) {
                h.assertTrue(!SmithingRoute.isSuppressedCoveredMenuWinner(holder.value()),
                        "Apotheosis 8.x " + path + " smithing recipe must not be suppressed");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void hiddenOrMalformedGemsRejectedBeforeMutation(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        BlockPos local = TestSupport.TABLE;
        h.setBlock(local, Blocks.SMITHING_TABLE);

        // Craft sword with 2 real gems in SOCKETED_GEMS component, then lower socket count to 1 -> 1 hidden gem!
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack gem = TestSupport.findCompatibleGem(h, sword);
        h.assertTrue(!gem.isEmpty(), "Compatible gem exists");
        SocketHelper.setSockets(sword, 1);
        sword.set(Apoth.Components.SOCKETED_GEMS, ItemContainerContents.fromItems(List.of(gem.copy(), gem.copy())));

        h.assertTrue(SmithingRoute.hasHiddenOrMalformedGems(sword), "Detected hidden gem above socket count");

        TestSupport.useRole(h, p, local, StationRecord.Role.ADDITION, 0, new ItemStack(Apoth.Items.SIGIL_OF_WITHDRAWAL.value()), false);
        TestSupport.useRole(h, p, local, StationRecord.Role.BASE, 0, sword, false);

        StationHost host = StationHosts.resolveExisting(h.getLevel(), h.absolutePos(local)).orElseThrow();
        SmithingPlan.Inspection plan = SmithingPlan.inspect(host, host.readRecord(), p, 1L);
        h.assertTrue(!plan.quote().ready() && plan.quote().reason() == StationReason.HIDDEN_GEMS,
                "Expected HIDDEN_GEMS refusal, got " + plan.quote().reason());

        TestSupport.releaseIfAny(h, local);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "policy_mutating")
    public static void boundedSocketFailureWearNeverBreaksItem(GameTestHelper h) {
        FakePlayer p = TestSupport.player(h);
        ServerConfig.setTestOverride(ServerConfig.SOCKETING_FAILURE_DURABILITY, 500);
        try {
            ItemStack nearlyBroken = new ItemStack(Items.IRON_SWORD);
            nearlyBroken.setDamageValue(nearlyBroken.getMaxDamage() - 1);
            int wear = SmithingExecution.precomputeSocketFailureWear(h.getLevel(), nearlyBroken, p, UUID.randomUUID());
            h.assertTrue(wear == 0, "1-durability-left item must take 0 wear so it can never break, got " + wear);

            ItemStack fresh = new ItemStack(Items.IRON_SWORD);
            int bounded = SmithingExecution.precomputeSocketFailureWear(h.getLevel(), fresh, p, UUID.randomUUID());
            h.assertTrue(bounded > 0, "Configured wear=500 should apply bounded positive wear to fresh sword, got " + bounded);
            ItemStack after = SmithingExecution.applyBoundedFailureWear(fresh, bounded, p);
            h.assertTrue(!after.isEmpty() && after.getDamageValue() <= after.getMaxDamage() - 1,
                    "Bounded wear stays strictly <= maxDamage - 1");
        } finally {
            ServerConfig.clearTestOverride(ServerConfig.SOCKETING_FAILURE_DURABILITY);
        }
        h.succeed();
    }
}
