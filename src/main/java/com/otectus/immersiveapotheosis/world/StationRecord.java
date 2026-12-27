package com.otectus.immersiveapotheosis.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable persistent record stored under {@code ForgeData["immersive_apotheosis:station"]} (schema v1).
 * Never retains a Player, Menu, Level, or mutable registry holder.
 */
public record StationRecord(
        int schema,
        StationKind kind,
        UUID incarnation,
        long revision,
        long order,
        long[] nativeOrder,
        Phase phase,
        @Nullable UUID owner,
        long ownerUntil,
        byte facing,
        List<RoleEntry> roles,
        @Nullable Selection selection,
        @Nullable TxRecord tx,
        @Nullable UUID lastTx,
        @Nullable String lastDisposition,
        @Nullable FaultRecord fault,
        @Nullable CompoundTag rawUnknown
) {
    public static final int CURRENT_SCHEMA = 1;
    public static final String NBT_KEY = "immersive_apotheosis:station";
    public static final int MAX_SALVAGE_SOURCES = 12;
    public static final int MAX_OUTPUT_DESCRIPTORS = 128;
    public static final int MAX_RESULT_STACKS = 256;
    public static final int MAX_RECORD_BYTES = 512 * 1024;
    public static final int NO_SELECTED_ENTRY = 1_000_000;

    /** Wire order 0..9 per §2.2 & §2.5. */
    public enum Phase {
        EMPTY("empty"),
        STAGED("staged"),
        READY("ready"),
        ARMING("arming"),
        BINDING("binding"),
        WORKING("working"),
        SETTLING("settling"),
        OUTPUT("output"),
        RECOVERY("recovery"),
        QUARANTINED("quarantined");

        public final String id;
        Phase(String id) { this.id = id; }
        public int wireId() { return ordinal(); }
        @Nullable public static Phase byName(@Nullable String name) {
            for (Phase p : values()) if (p.id.equals(name)) return p;
            return null;
        }
        @Nullable public static Phase byWireId(int id) {
            Phase[] all = values();
            return id >= 0 && id < all.length ? all[id] : null;
        }
    }

    /** Wire order 0..19 per §6.3 & §2.5. */
    public enum Role {
        TARGET("target"),
        MATERIAL("material"),
        REBIRTH("rebirth"),
        ENHANCEMENT("enhancement"),
        GEM("gem"),
        TWIN("twin"),
        DUST("dust"),
        BASE("base"),
        ADDITION("addition"),
        BATCH("batch"),
        TRAY("tray"),
        OVERFLOW("overflow"),
        SEAL("seal"),
        RETURN("return"),
        CHOICE("choice"),
        AFFIX("affix"),
        MODE("mode"),
        PAGE("page"),
        WHEEL("wheel"),
        SOCKET("socket");

        public final String id;
        Role(String id) { this.id = id; }
        public int wireId() { return ordinal(); }
        @Nullable public static Role byName(@Nullable String name) {
            for (Role r : values()) if (r.id.equals(name)) return r;
            return null;
        }
        @Nullable public static Role byWireId(int id) {
            Role[] all = values();
            return id >= 0 && id < all.length ? all[id] : null;
        }
    }

    /** Wire order 0..8 per §2.5. */
    public enum Op {
        REFORGE("reforge"),
        SALVAGE("salvage"),
        CUT("cut"),
        UPGRADE("upgrade"),
        REROLL("reroll"),
        SOCKET("socket"),
        ADD("add"),
        WITHDRAW("withdraw"),
        UNNAME("unname");

        public final String id;
        Op(String id) { this.id = id; }
        public int wireId() { return ordinal(); }
        @Nullable public static Op byName(@Nullable String name) {
            for (Op o : values()) if (o.id.equals(name)) return o;
            return null;
        }
        @Nullable public static Op byWireId(int id) {
            Op[] all = values();
            return id >= 0 && id < all.length ? all[id] : null;
        }
    }

    /** Wire order 0..2 per §2.5. */
    public enum Mode {
        NONE("none"),
        UPGRADE("upgrade"),
        REROLL("reroll");

        public final String id;
        Mode(String id) { this.id = id; }
        public int wireId() { return ordinal(); }
        @Nullable public static Mode byName(@Nullable String name) {
            for (Mode m : values()) if (m.id.equals(name)) return m;
            return null;
        }
        @Nullable public static Mode byWireId(int id) {
            Mode[] all = values();
            return id >= 0 && id < all.length ? all[id] : null;
        }
    }

    public enum FailureAction {
        CONSUME("consume"),
        KEEP("keep"),
        REPLACE("replace"),
        RETURN("return");

        public final String id;
        FailureAction(String id) { this.id = id; }
        @Nullable public static FailureAction byName(@Nullable String name) {
            for (FailureAction a : values()) if (a.id.equals(name)) return a;
            return null;
        }
    }

    public enum TxStatus {
        RESERVED("reserved"),
        PAID("paid"),
        SETTLED("settled"),
        FAULT("fault");

        public final String id;
        TxStatus(String id) { this.id = id; }
        @Nullable public static TxStatus byName(@Nullable String name) {
            for (TxStatus s : values()) if (s.id.equals(name)) return s;
            return null;
        }
    }

    public enum HookState {
        NONE("none"),
        ENTERED("entered"),
        RETURNED("returned"),
        UNCERTAIN("uncertain");

        public final String id;
        HookState(String id) { this.id = id; }
        @Nullable public static HookState byName(@Nullable String name) {
            for (HookState s : values()) if (s.id.equals(name)) return s;
            return null;
        }
    }

    public record RoleEntry(Role role, int index, ItemStack stack, long placed) {
        public RoleEntry {
            Objects.requireNonNull(role, "role");
            if (index < 0) throw new IllegalArgumentException("negative role index");
            stack = stack == null ? ItemStack.EMPTY : stack.copy();
        }
        public ItemStack copyStack() { return stack.copy(); }
    }

    public record Selection(int choice, @Nullable ResourceLocation affix, Mode mode,
                            @Nullable ResourceLocation recipe, int page) {
        public Selection {
            mode = mode == null ? Mode.NONE : mode;
            if (page < 0) page = 0;
        }
        public static Selection empty() {
            return new Selection(NO_SELECTED_ENTRY, null, Mode.NONE, null, 0);
        }
    }

    public record FailureEntry(Role role, int index, FailureAction action, int count, ItemStack stack) {
        public FailureEntry {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(action, "action");
            if (index < 0 || count < 0) throw new IllegalArgumentException("negative index/count");
            stack = stack == null ? ItemStack.EMPTY : stack.copy();
            if ((action == FailureAction.CONSUME || action == FailureAction.KEEP) && !stack.isEmpty()) {
                throw new IllegalArgumentException(action + " failure entry must not carry a stack");
            }
        }
        public ItemStack copyStack() { return stack.copy(); }
    }

    public record SalvageRange(ItemStack stack, int min, int max, int source, int ordinal) {
        public SalvageRange {
            stack = stack == null ? ItemStack.EMPTY : stack.copy();
            if (min < 0 || max < min || source < 0 || ordinal < 0) {
                throw new IllegalArgumentException("invalid salvage range");
            }
        }
        public ItemStack copyStack() { return stack.copy(); }
    }

    public record TxRecord(
            UUID id,
            Op op,
            TxStatus status,
            long ruleEpoch,
            boolean paid,
            int mat,
            int sigils,
            int dust,
            int points,
            @Nullable ResourceLocation recipe,
            int choice,
            ItemStack outcome,
            List<FailureEntry> failure,
            List<SalvageRange> ranges,
            HookState hookState,
            String failurePolicy,
            boolean bypass,
            int receiptVersion
    ) {
        public TxRecord {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(op, "op");
            Objects.requireNonNull(status, "status");
            hookState = hookState == null ? HookState.NONE : hookState;
            failurePolicy = failurePolicy == null ? "FULL" : failurePolicy;
            outcome = outcome == null ? ItemStack.EMPTY : outcome.copy();
            failure = failure == null ? List.of() : List.copyOf(failure);
            ranges = ranges == null ? List.of() : List.copyOf(ranges);
            if (receiptVersion <= 0) receiptVersion = 1;
        }
        public ItemStack copyOutcome() { return outcome.copy(); }
        public TxRecord withStatus(TxStatus nextStatus, HookState nextHook) {
            return new TxRecord(id, op, nextStatus, ruleEpoch, paid, mat, sigils, dust, points,
                    recipe, choice, outcome, failure, ranges, nextHook, failurePolicy, bypass, receiptVersion);
        }
        public TxRecord withOutcome(ItemStack nextOutcome, boolean nextPaid, TxStatus nextStatus, HookState nextHook) {
            return new TxRecord(id, op, nextStatus, ruleEpoch, nextPaid, mat, sigils, dust, points,
                    recipe, choice, nextOutcome, failure, ranges, nextHook, failurePolicy, bypass, receiptVersion);
        }
    }

    public record FaultRecord(String reason, @Nullable CompoundTag raw, long timestamp) {
        public FaultRecord {
            reason = reason == null ? "fault" : reason;
            raw = raw == null ? null : raw.copy();
        }
        @Nullable public CompoundTag copyRaw() { return raw == null ? null : raw.copy(); }
    }

    public StationRecord {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(incarnation, "incarnation");
        Objects.requireNonNull(phase, "phase");
        nativeOrder = nativeOrder == null ? new long[0] : nativeOrder.clone();
        roles = roles == null ? List.of() : List.copyOf(roles);
        rawUnknown = rawUnknown == null ? null : rawUnknown.copy();
        facing = (byte) (facing & 3);
    }

    public static StationRecord empty(StationKind kind, byte facing) {
        return new StationRecord(CURRENT_SCHEMA, kind, UUID.randomUUID(), 0L, 0L,
                new long[nativeSlotCount(kind)], Phase.EMPTY, null, 0L, facing,
                List.of(), null, null, null, null, null, null);
    }

    public static StationRecord quarantined(StationKind kind, String reason, CompoundTag raw, long gameTime) {
        return new StationRecord(CURRENT_SCHEMA, kind, UUID.randomUUID(), 0L, 0L,
                new long[nativeSlotCount(kind)], Phase.QUARANTINED, null, 0L, (byte) 2,
                List.of(), null, null, null, "fault", new FaultRecord(reason, raw, gameTime), raw);
    }

    public static int nativeSlotCount(StationKind kind) {
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> 2;
            case SALVAGING -> 6;
            case AUGMENTING -> 1;
            case GEM_CUTTING, SOCKETING -> 0;
        };
    }

    public long[] nativeOrderCopy() {
        return nativeOrder.clone();
    }

    public Optional<RoleEntry> findRole(Role role, int index) {
        for (RoleEntry e : roles) {
            if (e.role() == role && e.index() == index) return Optional.of(e);
        }
        return Optional.empty();
    }

    public List<RoleEntry> rolesOf(Role role) {
        List<RoleEntry> out = new ArrayList<>();
        for (RoleEntry e : roles) {
            if (e.role() == role) out.add(e);
        }
        out.sort(Comparator.comparingInt(RoleEntry::index));
        return out;
    }

    public boolean hasRole(Role role) {
        for (RoleEntry e : roles) {
            if (e.role() == role && !e.stack().isEmpty()) return true;
        }
        return false;
    }

    public boolean hasOutputTray() {
        for (RoleEntry e : roles) {
            if ((e.role() == Role.TRAY || e.role() == Role.OVERFLOW) && !e.stack().isEmpty()) return true;
        }
        return false;
    }

    public boolean isQuarantined() {
        return phase == Phase.QUARANTINED;
    }

    public boolean isLockedForWork() {
        return phase == Phase.BINDING || phase == Phase.WORKING || phase == Phase.SETTLING;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public static final class Builder {
        private int schema;
        private StationKind kind;
        private UUID incarnation;
        private long revision;
        private long order;
        private long[] nativeOrder;
        private Phase phase;
        @Nullable private UUID owner;
        private long ownerUntil;
        private byte facing;
        private final List<RoleEntry> roles;
        @Nullable private Selection selection;
        @Nullable private TxRecord tx;
        @Nullable private UUID lastTx;
        @Nullable private String lastDisposition;
        @Nullable private FaultRecord fault;
        @Nullable private CompoundTag rawUnknown;

        Builder(StationRecord r) {
            this.schema = r.schema;
            this.kind = r.kind;
            this.incarnation = r.incarnation;
            this.revision = r.revision;
            this.order = r.order;
            this.nativeOrder = r.nativeOrderCopy();
            this.phase = r.phase;
            this.owner = r.owner;
            this.ownerUntil = r.ownerUntil;
            this.facing = r.facing;
            this.roles = new ArrayList<>(r.roles);
            this.selection = r.selection;
            this.tx = r.tx;
            this.lastTx = r.lastTx;
            this.lastDisposition = r.lastDisposition;
            this.fault = r.fault;
            this.rawUnknown = r.rawUnknown;
        }

        public Builder incarnation(UUID v) { this.incarnation = v; return this; }
        public Builder bumpRevision() { this.revision++; return this; }
        public Builder revision(long v) { this.revision = v; return this; }
        public long nextOrder() { return ++this.order; }
        public Builder markNativeOrder(int slot) {
            if (slot >= 0) {
                if (nativeOrder.length <= slot) {
                    nativeOrder = java.util.Arrays.copyOf(nativeOrder, slot + 1);
                }
                nativeOrder[slot] = nextOrder();
            }
            return this;
        }
        public Builder clearNativeOrder(int slot) {
            if (slot >= 0 && slot < nativeOrder.length) nativeOrder[slot] = 0L;
            return this;
        }
        public Builder phase(Phase v) { this.phase = v; return this; }
        public Builder owner(@Nullable UUID v) { this.owner = v; return this; }
        public Builder ownerUntil(long v) { this.ownerUntil = v; return this; }
        public Builder facing(byte v) { this.facing = (byte) (v & 3); return this; }
        public Builder selection(@Nullable Selection v) { this.selection = v; return this; }
        public Builder tx(@Nullable TxRecord v) { this.tx = v; return this; }
        public Builder lastTx(@Nullable UUID id, @Nullable String disposition) {
            this.lastTx = id;
            this.lastDisposition = disposition;
            return this;
        }
        public Builder fault(@Nullable FaultRecord v) { this.fault = v; return this; }
        public Builder rawUnknown(@Nullable CompoundTag v) { this.rawUnknown = v; return this; }

        public Builder putRole(Role role, int index, ItemStack stack) {
            roles.removeIf(e -> e.role() == role && e.index() == index);
            if (stack != null && !stack.isEmpty()) {
                roles.add(new RoleEntry(role, index, stack.copy(), nextOrder()));
            }
            return this;
        }

        public Builder putRolePreservingOrder(Role role, int index, ItemStack stack, long placed) {
            roles.removeIf(e -> e.role() == role && e.index() == index);
            if (stack != null && !stack.isEmpty()) {
                roles.add(new RoleEntry(role, index, stack.copy(), placed));
            }
            return this;
        }

        public Builder removeRole(Role role, int index) {
            roles.removeIf(e -> e.role() == role && e.index() == index);
            return this;
        }

        public Builder removeAllRoles(Role role) {
            roles.removeIf(e -> e.role() == role);
            return this;
        }

        public Builder clearRoles() {
            roles.clear();
            return this;
        }

        public List<RoleEntry> rolesView() {
            return List.copyOf(roles);
        }

        public StationRecord build() {
            return new StationRecord(schema, kind, incarnation, revision, order, nativeOrder, phase,
                    owner, ownerUntil, facing, roles, selection, tx, lastTx, lastDisposition, fault, rawUnknown);
        }
    }
}
