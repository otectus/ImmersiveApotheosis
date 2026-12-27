package com.otectus.immersiveapotheosis.test;

import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.station.StationAdapter;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.util.UUID;

/** Verifies item capability isolation across all 6 faces + null, cached handlers, and optional salvage output extraction. */
@GameTestHolder(ImmersiveApotheosis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutomationGameTests {

    @GameTest(template = "empty", batch = "policy_mutating")
    public static void salvageAutomationBlockedAcrossAllFacesAndCachedHandlers(GameTestHelper h) {
        BlockPos local = new BlockPos(2, 1, 2);
        BlockPos abs = h.absolutePos(local);
        h.setBlock(local, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("apotheosis", "salvaging_table")));
        StationHost host = StationHosts.resolveOrCreate(h.getLevel(), abs).orElseThrow();

        // Populate a custom staged record so hands-on guard is active even before full adapter registration.
        StationRecord rec = host.readRecord().toBuilder()
                .phase(StationRecord.Phase.OUTPUT)
                .owner(UUID.randomUUID())
                .ownerUntil(h.getLevel().getGameTime() + 1000L)
                .putRole(StationRecord.Role.TRAY, 0, new ItemStack(Items.IRON_NUGGET))
                .build();
        host.writeRecord(rec);
        host.setNative(0, new ItemStack(TestSupport.material("rare"), 2));

        ItemStack rareSword = TestSupport.reforge(new ItemStack(Items.IRON_SWORD), TestSupport.rarity("rare"), RandomSource.create(1));

        Direction[] sides = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
        for (Direction side : sides) {
            IItemHandler cap = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, abs, side);
            h.assertTrue(cap != null, "Item capability exists on side " + side);
            h.assertTrue(!(cap instanceof IItemHandlerModifiable), "Wrapped handler must not expose IItemHandlerModifiable");
            // Virtual auto-salvage slot 0 must reject insertion
            ItemStack rem = cap.insertItem(0, rareSword.copy(), false);
            h.assertTrue(rem.getCount() == 1, "Auto-salvage insertion rejected on side " + side);
            // Owner-protected output extraction must return EMPTY
            h.assertTrue(cap.extractItem(1, 1, false).isEmpty(), "Protected salvage output cannot be extracted on side " + side);
        }

        // Now expire owner protection and enable output extraction -> cached handler allows extracting slot 1 only, still blocks slot 0!
        IItemHandler cached = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, abs, Direction.DOWN);
        h.assertTrue(cached != null, "Cached item handler exists on DOWN");
        try {
            ServerConfig.setTestOverride(ServerConfig.ALLOW_OUTPUT_EXTRACTION, true);
            StationRecord unlocked = host.readRecord().toBuilder()
                    .ownerUntil(1L) // expired!
                    .build();
            host.writeRecord(unlocked);
            h.assertTrue(cached.insertItem(0, rareSword.copy(), false).getCount() == 1, "Virtual slot 0 remains permanently inert");
            ItemStack extracted = cached.extractItem(1, 1, false);
            h.assertTrue(extracted.getCount() == 1, "Unlocked settled salvage output slot 1 extracts when enabled");
        } finally {
            ServerConfig.clearTestOverride(ServerConfig.ALLOW_OUTPUT_EXTRACTION);
        }
        h.succeed();
    }
}
