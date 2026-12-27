package com.otectus.immersiveapotheosis.world;

import com.otectus.immersiveapotheosis.mixin.AugmentInventoryAccessor;
import com.otectus.immersiveapotheosis.mixin.ReforgeInventoryAccessor;
import com.otectus.immersiveapotheosis.mixin.SalvageInventoryAccessor;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingTableTile;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lossless item comparison, native slot access, player transfer, and deterministic output packing.
 */
public final class StationInventory {

    /**
     * Structural comparison including item ID, count, damage, full NBT tag, and serialized Forge capabilities.
     */
    public static boolean exactMatch(ItemStack a, ItemStack b) {
        if (a.isEmpty() && b.isEmpty()) return true;
        if (a.isEmpty() || b.isEmpty()) return false;
        if (!ItemStack.matches(a, b)) return false;
        CompoundTag na = a.serializeNBT();
        CompoundTag nb = b.serializeNBT();
        return Objects.equals(na, nb);
    }

    /**
     * Same item type, NBT tag, and serialized Forge capabilities, ignoring stack count.
     */
    public static boolean sameItemAndData(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        if (!ItemStack.isSameItemSameTags(a, b)) return false;
        CompoundTag na = a.serializeNBT();
        CompoundTag nb = b.serializeNBT();
        na.remove("Count");
        nb.remove("Count");
        return Objects.equals(na, nb);
    }

    /**
     * Returns the backing native {@link InternalItemHandler} for an Apotheosis host tile, or {@code null} for retrofit hosts.
     */
    @Nullable
    public static InternalItemHandler nativeHandlerOf(BlockEntity be, StationKind kind) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING ->
                    be instanceof ReforgingTableTile t ? ((ReforgeInventoryAccessor) t).immersiveapotheosis$inv() : null;
            case SALVAGING ->
                    be instanceof SalvagingTableTile t ? ((SalvageInventoryAccessor) t).immersiveapotheosis$output() : null;
            case AUGMENTING ->
                    be instanceof AugmentingTableTile t ? ((AugmentInventoryAccessor) t).immersiveapotheosis$inv() : null;
            case GEM_CUTTING, SOCKETING -> null;
        };
    }

    /**
     * Transfers {@code incoming} to {@code player}'s main hand first (if empty or stack-compatible),
     * then merges into available inventory slots by simulating on copies first.
     * Returns the exact unmerged remainder (never drops, duplicates, or deletes).
     */
    public static ItemStack giveToPlayer(ServerPlayer player, ItemStack incoming) {
        if (incoming == null || incoming.isEmpty()) return ItemStack.EMPTY;
        ItemStack remaining = incoming.copy();
        int maxStack = Math.max(1, remaining.getMaxStackSize());

        // 1. Main hand first if empty or stack-compatible.
        ItemStack mainHand = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (mainHand.isEmpty()) {
            int move = Math.min(remaining.getCount(), maxStack);
            ItemStack placed = remaining.copy();
            placed.setCount(move);
            player.setItemInHand(InteractionHand.MAIN_HAND, placed);
            remaining.shrink(move);
        } else if (sameItemAndData(mainHand, remaining)) {
            int room = Math.max(0, Math.min(mainHand.getMaxStackSize(), maxStack) - mainHand.getCount());
            int move = Math.min(room, remaining.getCount());
            if (move > 0) {
                mainHand.grow(move);
                remaining.shrink(move);
            }
        }

        // 2. Merge remaining into main inventory slots (0..35) using copy simulation first.
        if (!remaining.isEmpty()) {
            Inventory inv = player.getInventory();
            int size = inv.items.size();
            ItemStack[] sim = new ItemStack[size];
            for (int i = 0; i < size; i++) sim[i] = inv.items.get(i).copy();

            int selected = inv.selected;
            // Existing compatible stacks first
            for (int i = 0; i < size && !remaining.isEmpty(); i++) {
                if (i == selected) continue;
                ItemStack slot = sim[i];
                if (!slot.isEmpty() && sameItemAndData(slot, remaining)) {
                    int room = Math.max(0, Math.min(slot.getMaxStackSize(), maxStack) - slot.getCount());
                    int move = Math.min(room, remaining.getCount());
                    if (move > 0) {
                        slot.grow(move);
                        remaining.shrink(move);
                    }
                }
            }
            // Empty slots next
            for (int i = 0; i < size && !remaining.isEmpty(); i++) {
                if (i == selected) continue;
                if (sim[i].isEmpty()) {
                    int move = Math.min(maxStack, remaining.getCount());
                    ItemStack placed = remaining.copy();
                    placed.setCount(move);
                    sim[i] = placed;
                    remaining.shrink(move);
                }
            }

            // Commit simulated delta back to real inventory slots.
            for (int i = 0; i < size; i++) {
                if (i == selected) continue;
                if (!exactMatch(inv.items.get(i), sim[i])) {
                    inv.items.set(i, sim[i]);
                }
            }
        }

        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
        return remaining.isEmpty() ? ItemStack.EMPTY : remaining;
    }

    public record PackResult(List<ItemStack> nativeSlots, List<ItemStack> overflow) {}

    /**
     * Simulates packing {@code incoming} stacks into copies of {@code existingNative} (size {@code maxNativeSlots}),
     * respecting exact stack limits and full tag/capability equality, returning packed native copies + overflow list.
     */
    public static PackResult packIntoCopies(List<ItemStack> existingNative, List<ItemStack> incoming, int maxNativeSlots) {
        List<ItemStack> slots = new ArrayList<>(maxNativeSlots);
        for (int i = 0; i < maxNativeSlots; i++) {
            ItemStack s = i < existingNative.size() ? existingNative.get(i) : ItemStack.EMPTY;
            slots.add(s == null ? ItemStack.EMPTY : s.copy());
        }
        List<ItemStack> overflow = new ArrayList<>();

        for (ItemStack raw : incoming) {
            if (raw == null || raw.isEmpty()) continue;
            int total = raw.getCount();
            int maxStack = Math.max(1, raw.getMaxStackSize());
            ItemStack template = raw.copy();
            template.setCount(1);

            // Merge into existing compatible native slots first
            for (int i = 0; i < maxNativeSlots && total > 0; i++) {
                ItemStack existing = slots.get(i);
                if (!existing.isEmpty() && sameItemAndData(existing, template)) {
                    int room = Math.max(0, Math.min(existing.getMaxStackSize(), maxStack) - existing.getCount());
                    int move = Math.min(room, total);
                    if (move > 0) {
                        existing.grow(move);
                        total -= move;
                    }
                }
            }
            // Fill empty native slots next
            for (int i = 0; i < maxNativeSlots && total > 0; i++) {
                if (slots.get(i).isEmpty()) {
                    int move = Math.min(maxStack, total);
                    ItemStack placed = template.copy();
                    placed.setCount(move);
                    slots.set(i, placed);
                    total -= move;
                }
            }
            // Merge into existing compatible overflow entries, then append new split stacks
            for (int i = 0; i < overflow.size() && total > 0; i++) {
                ItemStack existing = overflow.get(i);
                if (sameItemAndData(existing, template)) {
                    int room = Math.max(0, Math.min(existing.getMaxStackSize(), maxStack) - existing.getCount());
                    int move = Math.min(room, total);
                    if (move > 0) {
                        existing.grow(move);
                        total -= move;
                    }
                }
            }
            while (total > 0) {
                int move = Math.min(maxStack, total);
                ItemStack chunk = template.copy();
                chunk.setCount(move);
                overflow.add(chunk);
                total -= move;
            }
        }

        return new PackResult(List.copyOf(slots), List.copyOf(overflow));
    }

    /** Full structural fingerprint string of a stack (including serialized capabilities) for server-side comparisons. */
    public static String stackFingerprint(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "EMPTY";
        return stack.serializeNBT().toString();
    }

    private StationInventory() {}
}
