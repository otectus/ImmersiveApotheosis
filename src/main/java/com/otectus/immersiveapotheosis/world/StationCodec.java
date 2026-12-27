package com.otectus.immersiveapotheosis.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Exact NBT codec for schema v1 {@link StationRecord} under {@code NeoForgeData["immersive_apotheosis:station"]}.
 * Preserves unknown future schemas byte-for-byte and quarantines malformed records without erasing native slots.
 */
public final class StationCodec {

    private static volatile HolderLookup.Provider fallbackRegistries;

    /** Hook for pure unit tests without a running registry. */
    public static Predicate<ResourceLocation> itemExistsCheck = id -> {
        try {
            return BuiltInRegistries.ITEM.containsKey(id);
        } catch (Throwable t) {
            return true;
        }
    };

    public static HolderLookup.Provider defaultRegistries() {
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) return server.registryAccess();
        } catch (Throwable ignored) {}
        HolderLookup.Provider fb = fallbackRegistries;
        if (fb == null) {
            fb = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
            fallbackRegistries = fb;
        }
        return fb;
    }

    public static CompoundTag save(StationRecord record) {
        return save(record, defaultRegistries());
    }

    public static CompoundTag save(StationRecord record, HolderLookup.Provider registries) {
        if (record.rawUnknown() != null && record.schema() > StationRecord.CURRENT_SCHEMA) {
            return record.rawUnknown().copy();
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("Schema", record.schema());
        tag.putString("Kind", record.kind().id);
        tag.putUUID("Incarnation", record.incarnation());
        tag.putLong("Revision", record.revision());
        tag.putLong("Order", record.order());
        if (record.nativeOrder().length > 0) {
            tag.putLongArray("NativeOrder", record.nativeOrderCopy());
        }
        tag.putString("Phase", record.phase().id);
        if (record.owner() != null) tag.putUUID("Owner", record.owner());
        tag.putLong("OwnerUntil", record.ownerUntil());
        tag.putByte("Facing", record.facing());

        ListTag rolesTag = new ListTag();
        for (StationRecord.RoleEntry e : record.roles()) {
            if (e.stack().isEmpty()) continue;
            CompoundTag rt = new CompoundTag();
            rt.putString("Role", e.role().id);
            rt.putInt("Index", e.index());
            rt.put("Stack", e.stack().save(registries));
            rt.putLong("Placed", e.placed());
            rolesTag.add(rt);
        }
        tag.put("Roles", rolesTag);

        if (record.selection() != null) {
            StationRecord.Selection sel = record.selection();
            CompoundTag st = new CompoundTag();
            st.putInt("Choice", sel.choice());
            if (sel.affix() != null) st.putString("Affix", sel.affix().toString());
            st.putString("Mode", sel.mode().id);
            if (sel.recipe() != null) st.putString("Recipe", sel.recipe().toString());
            st.putInt("Page", sel.page());
            tag.put("Selection", st);
        }

        if (record.tx() != null) {
            tag.put("Tx", saveTx(record.tx(), registries));
        }

        if (record.lastTx() != null) tag.putUUID("LastTx", record.lastTx());
        if (record.lastDisposition() != null) tag.putString("LastDisposition", record.lastDisposition());

        if (record.fault() != null) {
            CompoundTag ft = new CompoundTag();
            ft.putString("Reason", record.fault().reason());
            ft.putLong("Timestamp", record.fault().timestamp());
            if (record.fault().raw() != null) ft.put("Raw", record.fault().copyRaw());
            tag.put("Fault", ft);
        }
        return tag;
    }

    private static CompoundTag saveTx(StationRecord.TxRecord tx, HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", tx.id());
        t.putString("Op", tx.op().id);
        t.putString("Status", tx.status().id);
        t.putLong("RuleEpoch", tx.ruleEpoch());
        t.putByte("Paid", (byte) (tx.paid() ? 1 : 0));
        t.putInt("Mat", tx.mat());
        t.putInt("Sigils", tx.sigils());
        t.putInt("Dust", tx.dust());
        t.putInt("Points", tx.points());
        if (tx.recipe() != null) t.putString("Recipe", tx.recipe().toString());
        t.putInt("Choice", tx.choice());
        if (!tx.outcome().isEmpty()) t.put("Outcome", tx.outcome().save(registries));

        ListTag failList = new ListTag();
        for (StationRecord.FailureEntry fe : tx.failure()) {
            CompoundTag f = new CompoundTag();
            f.putString("Role", fe.role().id);
            f.putInt("Index", fe.index());
            f.putString("Action", fe.action().id);
            f.putInt("Count", fe.count());
            if (!fe.stack().isEmpty()) f.put("Stack", fe.stack().save(registries));
            failList.add(f);
        }
        t.put("Failure", failList);

        ListTag rangeList = new ListTag();
        for (StationRecord.SalvageRange sr : tx.ranges()) {
            CompoundTag r = new CompoundTag();
            r.put("Stack", sr.stack().save(registries));
            r.putInt("Min", sr.min());
            r.putInt("Max", sr.max());
            r.putInt("Source", sr.source());
            r.putInt("Ordinal", sr.ordinal());
            rangeList.add(r);
        }
        t.put("Ranges", rangeList);
        t.putString("HookState", tx.hookState().id);
        t.putString("FailurePolicy", tx.failurePolicy());
        t.putByte("Bypass", (byte) (tx.bypass() ? 1 : 0));
        t.putInt("ReceiptVersion", tx.receiptVersion());
        return t;
    }

    public static StationRecord load(CompoundTag tag, StationKind expectedKind, long gameTime) {
        return load(tag, expectedKind, gameTime, defaultRegistries());
    }

    /**
     * Loads and validates a saved compound against {@code expectedKind}.
     * Unknown schemas or corrupted data return a QUARANTINED record preserving the raw tag untouched.
     */
    public static StationRecord load(CompoundTag tag, StationKind expectedKind, long gameTime, HolderLookup.Provider registries) {
        if (tag == null || tag.isEmpty()) {
            return StationRecord.empty(expectedKind, (byte) 2);
        }
        if (estimateSizeBytes(tag) > StationRecord.MAX_RECORD_BYTES) {
            return StationRecord.quarantined(expectedKind, "oversized", tag, gameTime);
        }
        if (!tag.contains("Schema", Tag.TAG_INT)) {
            return StationRecord.quarantined(expectedKind, "missing_schema", tag, gameTime);
        }
        int schema = tag.getInt("Schema");
        if (schema > StationRecord.CURRENT_SCHEMA) {
            return new StationRecord(schema, expectedKind, UUID.randomUUID(), 0L, 0L,
                    new long[StationRecord.nativeSlotCount(expectedKind)], StationRecord.Phase.QUARANTINED,
                    null, 0L, (byte) 2, List.of(), null, null, null, "future_schema",
                    new StationRecord.FaultRecord("unknown_schema:" + schema, tag, gameTime), tag);
        }
        if (schema < 1) {
            return StationRecord.quarantined(expectedKind, "invalid_schema:" + schema, tag, gameTime);
        }

        StationKind savedKind = StationKind.byName(tag.getString("Kind"));
        if (savedKind != expectedKind) {
            return StationRecord.quarantined(expectedKind, "kind_mismatch:" + tag.getString("Kind"), tag, gameTime);
        }
        if (!tag.hasUUID("Incarnation")) {
            return StationRecord.quarantined(expectedKind, "missing_incarnation", tag, gameTime);
        }
        UUID incarnation = tag.getUUID("Incarnation");
        long revision = Math.max(0L, tag.getLong("Revision"));
        long order = Math.max(0L, tag.getLong("Order"));
        long[] nativeOrder = tag.contains("NativeOrder", Tag.TAG_LONG_ARRAY)
                ? tag.getLongArray("NativeOrder")
                : new long[StationRecord.nativeSlotCount(expectedKind)];

        StationRecord.Phase phase = StationRecord.Phase.byName(tag.getString("Phase"));
        if (phase == null) {
            return StationRecord.quarantined(expectedKind, "unknown_phase:" + tag.getString("Phase"), tag, gameTime);
        }
        UUID owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        long ownerUntil = Math.max(0L, tag.getLong("OwnerUntil"));
        byte facing = (byte) (tag.getByte("Facing") & 3);

        List<StationRecord.RoleEntry> roles = new ArrayList<>();
        Set<String> seenRoles = new HashSet<>();
        if (tag.contains("Roles", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Roles", Tag.TAG_COMPOUND);
            if (list.size() > StationRecord.MAX_RESULT_STACKS + 32) {
                return StationRecord.quarantined(expectedKind, "too_many_roles", tag, gameTime);
            }
            for (int i = 0; i < list.size(); i++) {
                CompoundTag rt = list.getCompound(i);
                StationRecord.Role role = StationRecord.Role.byName(rt.getString("Role"));
                int index = rt.getInt("Index");
                if (role == null || index < 0 || !rt.contains("Stack", Tag.TAG_COMPOUND)) {
                    return StationRecord.quarantined(expectedKind, "malformed_role", tag, gameTime);
                }
                String key = role.id + ":" + index;
                if (!seenRoles.add(key)) {
                    return StationRecord.quarantined(expectedKind, "duplicate_role:" + key, tag, gameTime);
                }
                CompoundTag stackTag = rt.getCompound("Stack");
                ItemStack stack = readValidatedStack(stackTag, registries);
                if (stack == null) {
                    return StationRecord.quarantined(expectedKind, "invalid_role_stack:" + key, tag, gameTime);
                }
                if (!stack.isEmpty()) {
                    if (!validRoleBounds(expectedKind, role, index, stack)) {
                        return StationRecord.quarantined(expectedKind, "role_bounds:" + key, tag, gameTime);
                    }
                    roles.add(new StationRecord.RoleEntry(role, index, stack, Math.max(0L, rt.getLong("Placed"))));
                }
            }
        }

        StationRecord.Selection selection = null;
        if (tag.contains("Selection", Tag.TAG_COMPOUND)) {
            CompoundTag st = tag.getCompound("Selection");
            StationRecord.Mode mode = StationRecord.Mode.byName(st.getString("Mode"));
            if (mode == null) mode = StationRecord.Mode.NONE;
            ResourceLocation affix = st.contains("Affix", Tag.TAG_STRING) ? ResourceLocation.tryParse(st.getString("Affix")) : null;
            ResourceLocation recipe = st.contains("Recipe", Tag.TAG_STRING) ? ResourceLocation.tryParse(st.getString("Recipe")) : null;
            selection = new StationRecord.Selection(st.getInt("Choice"), affix, mode, recipe, Math.max(0, st.getInt("Page")));
        }

        StationRecord.TxRecord tx = null;
        if (tag.contains("Tx", Tag.TAG_COMPOUND)) {
            tx = loadTx(tag.getCompound("Tx"), registries);
            if (tx == null) {
                return StationRecord.quarantined(expectedKind, "malformed_tx", tag, gameTime);
            }
        }

        UUID lastTx = tag.hasUUID("LastTx") ? tag.getUUID("LastTx") : null;
        String lastDisposition = tag.contains("LastDisposition", Tag.TAG_STRING) ? tag.getString("LastDisposition") : null;

        StationRecord.FaultRecord fault = null;
        if (tag.contains("Fault", Tag.TAG_COMPOUND)) {
            CompoundTag ft = tag.getCompound("Fault");
            fault = new StationRecord.FaultRecord(
                    ft.getString("Reason"),
                    ft.contains("Raw", Tag.TAG_COMPOUND) ? ft.getCompound("Raw") : null,
                    ft.getLong("Timestamp"));
        }

        if (phase == StationRecord.Phase.QUARANTINED && fault == null) {
            fault = new StationRecord.FaultRecord("quarantined", tag, gameTime);
        }

        return new StationRecord(schema, expectedKind, incarnation, revision, order, nativeOrder,
                phase, owner, ownerUntil, facing, roles, selection, tx, lastTx, lastDisposition, fault, null);
    }

    @Nullable
    private static StationRecord.TxRecord loadTx(CompoundTag t, HolderLookup.Provider registries) {
        if (!t.hasUUID("Id")) return null;
        StationRecord.Op op = StationRecord.Op.byName(t.getString("Op"));
        StationRecord.TxStatus status = StationRecord.TxStatus.byName(t.getString("Status"));
        StationRecord.HookState hook = StationRecord.HookState.byName(t.getString("HookState"));
        if (op == null || status == null || hook == null) return null;

        int mat = t.getInt("Mat");
        int sigils = t.getInt("Sigils");
        int dust = t.getInt("Dust");
        int points = t.getInt("Points");
        if (mat < 0 || sigils < 0 || dust < 0 || points < 0) return null;

        ResourceLocation recipe = t.contains("Recipe", Tag.TAG_STRING) ? ResourceLocation.tryParse(t.getString("Recipe")) : null;
        ItemStack outcome = ItemStack.EMPTY;
        if (t.contains("Outcome", Tag.TAG_COMPOUND)) {
            outcome = readValidatedStack(t.getCompound("Outcome"), registries);
            if (outcome == null) return null;
        }

        List<StationRecord.FailureEntry> failure = new ArrayList<>();
        if (t.contains("Failure", Tag.TAG_LIST)) {
            ListTag fl = t.getList("Failure", Tag.TAG_COMPOUND);
            if (fl.size() > StationRecord.MAX_RESULT_STACKS) return null;
            for (int i = 0; i < fl.size(); i++) {
                CompoundTag f = fl.getCompound(i);
                StationRecord.Role role = StationRecord.Role.byName(f.getString("Role"));
                StationRecord.FailureAction action = StationRecord.FailureAction.byName(f.getString("Action"));
                int index = f.getInt("Index");
                int count = f.getInt("Count");
                if (role == null || action == null || index < 0 || count < 0) return null;
                ItemStack stack = ItemStack.EMPTY;
                if (f.contains("Stack", Tag.TAG_COMPOUND)) {
                    if (action == StationRecord.FailureAction.CONSUME || action == StationRecord.FailureAction.KEEP) return null;
                    stack = readValidatedStack(f.getCompound("Stack"), registries);
                    if (stack == null) return null;
                }
                failure.add(new StationRecord.FailureEntry(role, index, action, count, stack));
            }
        }

        List<StationRecord.SalvageRange> ranges = new ArrayList<>();
        if (t.contains("Ranges", Tag.TAG_LIST)) {
            ListTag rl = t.getList("Ranges", Tag.TAG_COMPOUND);
            if (rl.size() > StationRecord.MAX_OUTPUT_DESCRIPTORS) return null;
            for (int i = 0; i < rl.size(); i++) {
                CompoundTag r = rl.getCompound(i);
                if (!r.contains("Stack", Tag.TAG_COMPOUND)) return null;
                ItemStack stack = readValidatedStack(r.getCompound("Stack"), registries);
                int min = r.getInt("Min");
                int max = r.getInt("Max");
                int source = r.getInt("Source");
                int ordinal = r.getInt("Ordinal");
                if (stack == null || stack.isEmpty() || min < 0 || max < min || source < 0 || ordinal < 0) return null;
                ranges.add(new StationRecord.SalvageRange(stack, min, max, source, ordinal));
            }
        }

        return new StationRecord.TxRecord(
                t.getUUID("Id"), op, status, t.getLong("RuleEpoch"), t.getByte("Paid") != 0,
                mat, sigils, dust, points, recipe, t.getInt("Choice"), outcome, failure, ranges,
                hook, t.contains("FailurePolicy", Tag.TAG_STRING) ? t.getString("FailurePolicy") : "FULL",
                t.getByte("Bypass") != 0, Math.max(1, t.getInt("ReceiptVersion")));
    }

    @Nullable
    public static ItemStack readValidatedStack(CompoundTag stackTag) {
        return readValidatedStack(stackTag, defaultRegistries());
    }

    /** Validates item registry presence and positive legal count before constructing ItemStack. */
    @Nullable
    public static ItemStack readValidatedStack(CompoundTag stackTag, HolderLookup.Provider registries) {
        if (!stackTag.contains("id", Tag.TAG_STRING)) return null;
        ResourceLocation itemId = ResourceLocation.tryParse(stackTag.getString("id"));
        if (itemId == null) return null;
        if ("minecraft:air".equals(itemId.toString())) return ItemStack.EMPTY;
        if (!itemExistsCheck.test(itemId)) return null;
        int rawCount = stackTag.contains("count", Tag.TAG_ANY_NUMERIC) ? stackTag.getInt("count") : 0;
        if (rawCount <= 0) return null;
        try {
            Optional<ItemStack> parsed = ItemStack.parse(registries, stackTag);
            if (parsed.isEmpty()) return null;
            ItemStack stack = parsed.get();
            if (stack.isEmpty()) return null;
            int max = Math.max(1, stack.getMaxStackSize());
            if (stack.getCount() <= 0 || stack.getCount() > max) return null;
            return stack;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean validRoleBounds(StationKind kind, StationRecord.Role role, int index, ItemStack stack) {
        return switch (role) {
            case TARGET, GEM, TWIN, BASE, ADDITION -> index == 0 && stack.getCount() == 1;
            case BATCH -> kind == StationKind.SALVAGING && index >= 0 && index < StationRecord.MAX_SALVAGE_SOURCES && stack.getCount() == 1;
            case DUST, MATERIAL -> index == 0;
            case TRAY, OVERFLOW -> index >= 0 && index < StationRecord.MAX_RESULT_STACKS;
            default -> false;
        };
    }

    /** Exact uncompressed serialized NBT byte length without allocating an output buffer. */
    public static int estimateSizeBytes(CompoundTag tag) {
        CountingOutputStream counter = new CountingOutputStream();
        try (DataOutputStream out = new DataOutputStream(counter)) {
            NbtIo.write(tag, (DataOutput) out);
        } catch (IOException e) {
            return Integer.MAX_VALUE;
        }
        return counter.count;
    }

    private static final class CountingOutputStream extends OutputStream {
        int count;
        @Override public void write(int b) { count++; }
        @Override public void write(byte[] b, int off, int len) { count += len; }
    }

    private StationCodec() {}
}
