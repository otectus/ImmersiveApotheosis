package com.otectus.immersiveapotheosis.test;

import com.otectus.immersivetanning.leather.Finish;
import com.otectus.immersivetanning.leather.LeatherworkData;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingRecipe;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Bodies of the Tanning bridge tests; loaded only when Immersive Tanning is present. */
final class TanningChecks {

    static void leatherSalvage(GameTestHelper h) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("apotheosis", "salvaging/other/leather_horse_armor");
        SalvagingRecipe recipe = h.getLevel().getRecipeManager().byKey(id)
                .map(holder -> holder.value())
                .filter(r -> r instanceof SalvagingRecipe)
                .map(r -> (SalvagingRecipe) r).orElse(null);
        h.assertTrue(recipe != null, "Apotheosis's leather horse armor salvage exists");
        SalvagingRecipe.OutputData output = recipe.getOutputs().get(0);
        ResourceLocation item = BuiltInRegistries.ITEM.getKey(output.stack().getItem());
        h.assertTrue(ResourceLocation.fromNamespaceAndPath("immersive_tanning", "binding_leather").equals(item),
                "it yields Binding Leather, got " + item);
        h.assertTrue(output.min() == 3, "with Apotheosis's own count range, min " + output.min());
        h.succeed();
    }

    static void socketFloors(GameTestHelper h) {
        ItemStack master = new ItemStack(Items.LEATHER_CHESTPLATE);
        new LeatherworkData(Finish.HARNESS, 100, 100, null, "Tanner").apply(master);
        LeatherworkData.stampCrafter(master, java.util.UUID.randomUUID());
        h.assertTrue(SocketHelper.getSockets(master) == 2, "bench Masterwork leatherwork has two sockets, got " + SocketHelper.getSockets(master));
        // A named MCA villager's work carries a crafter name but no player: no floor.
        ItemStack village = new ItemStack(Items.LEATHER_CHESTPLATE);
        new LeatherworkData(Finish.HARNESS, 100, 100, null, "Elena Marsh").apply(village);
        h.assertTrue(SocketHelper.getSockets(village) == 0, "villager leatherwork has none, however it is named");
        h.succeed();
    }

    private TanningChecks() {}
}
