package com.otectus.immersiveapotheosis.command;

import com.mojang.brigadier.CommandDispatcher;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.bridge.BridgeBootstrap;
import com.otectus.immersiveapotheosis.bridge.tanning.LeatherSalvage;
import com.otectus.immersiveapotheosis.category.ApothicCuriosExclusion;
import com.otectus.immersiveapotheosis.category.JewelryCategories;
import com.otectus.immersiveapotheosis.category.JewelryGemBonuses;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.config.StationPolicy;
import com.otectus.immersiveapotheosis.network.ModNetwork;
import com.otectus.immersiveapotheosis.session.ClaimManager;
import com.otectus.immersiveapotheosis.session.StationSession;
import com.otectus.immersiveapotheosis.station.StationController;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.station.StationRules;
import com.otectus.immersiveapotheosis.world.StationHost;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationIndex;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import com.otectus.immersiveapotheosis.world.StationRecovery;
import com.otectus.immersiveapotheosis.world.StationTransaction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Operator diagnostics and recovery commands (permission level 2, §4.2 & §5 5B):
 * <ul>
 *   <li>{@code /immersiveapotheosis report}</li>
 *   <li>{@code /immersiveapotheosis inspect <pos>}</li>
 *   <li>{@code /immersiveapotheosis release <pos>}</li>
 * </ul>
 * Never force-loads chunks, exposes raw item NBT or loot seeds, grants arbitrary items, or auto-releases quarantined faults.
 */
@Mod.EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID)
public final class ReportCommand {
    private static final String KEY = "command.immersive_apotheosis.report.";
    private static final String INSPECT_KEY = "command.immersive_apotheosis.inspect.";
    private static final String RELEASE_KEY = "command.immersive_apotheosis.release.";

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("immersiveapotheosis").requires(s -> s.hasPermission(2))
                .then(Commands.literal("report").executes(c -> report(c.getSource())))
                .then(Commands.literal("inspect")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> inspect(c.getSource(), BlockPosArgument.getBlockPos(c, "pos")))))
                .then(Commands.literal("release")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> release(c.getSource(), BlockPosArgument.getBlockPos(c, "pos"))))));
    }

    private static int report(CommandSourceStack source) {
        boolean adventure = ImmersiveApotheosis.adventureEnabled();
        source.sendSuccess(() -> Component.translatable(KEY + "header",
                version("apotheosis"), version(ImmersiveApotheosis.MOD_ID)), false);
        source.sendSuccess(() -> Component.translatable(KEY + "runtime",
                Component.translatable(KEY + (adventure ? "module.enabled" : "module.disabled")),
                ModNetwork.VERSION,
                StationController.ruleEpoch()), false);

        for (Map.Entry<String, BridgeBootstrap.Status> e : BridgeBootstrap.status().entrySet()) {
            String status = e.getValue().name().toLowerCase(Locale.ROOT);
            source.sendSuccess(() -> Component.translatable(KEY + "bridge", e.getKey(), version(e.getKey()),
                    Component.translatable(KEY + "status." + status)), false);
        }

        source.sendSuccess(() -> Component.translatable(KEY + "jewelry",
                JewelryCategories.categories().size(),
                JewelryGemBonuses.status(),
                Component.translatable(KEY + "curios." + ApothicCuriosExclusion.status().name().toLowerCase(Locale.ROOT))), false);

        // Configured vs effective modes for every station + sigils (localized, D17).
        MutableComponent modes = Component.empty();
        for (StationKind kind : StationKind.values()) {
            if (!modes.getSiblings().isEmpty()) modes.append(Component.literal(", "));
            boolean effective = StationRules.handsOnActive(kind);
            String configured = configuredModeLabel(kind);
            modes.append(Component.translatable(kind.translationKey()))
                    .append(Component.literal(" ("))
                    .append(Component.literal(configured))
                    .append(Component.literal(" -> "))
                    .append(Component.translatable(KEY + (effective ? "mode.hands_on" : "mode.native")))
                    .append(Component.literal(")"));
        }
        modes.append(Component.literal(", "))
                .append(Component.translatable(KEY + "sigils_label"))
                .append(Component.literal(" ("))
                .append(Component.literal(ServerConfig.get(ServerConfig.PERFORMED_SIGILS).name()))
                .append(Component.literal(" -> "))
                .append(Component.translatable(KEY + (StationRules.sigilsHandsOnActive() ? "mode.hands_on" : "mode.native")))
                .append(Component.literal(")"));
        source.sendSuccess(() -> Component.translatable(KEY + "stations", modes), false);

        // Live server counters without force-loading chunks.
        int recoveryCount = 0;
        int faultCount = 0;
        for (ServerLevel lvl : source.getServer().getAllLevels()) {
            recoveryCount += StationIndex.countInPhase(lvl, StationRecord.Phase.RECOVERY);
            faultCount += StationIndex.countInPhase(lvl, StationRecord.Phase.QUARANTINED);
        }
        int finalRecovery = recoveryCount;
        int finalFault = faultCount;
        source.sendSuccess(() -> Component.translatable(KEY + "counters",
                ClaimManager.activeCount(),
                StationIndex.totalIndexed(),
                finalRecovery,
                finalFault,
                Component.translatable(KEY + (ServerConfig.get(ServerConfig.ALLOW_OUTPUT_EXTRACTION) ? "module.enabled" : "module.disabled")),
                StationController.lastSanitizedReason()), false);

        if (StationPolicy.hasLegacyReforgeFailureCost()) {
            source.sendSuccess(() -> Component.translatable(KEY + "legacy_reforge_cost",
                    ServerConfig.get(ServerConfig.REFORGE_FAILURE_COST).name(),
                    ServerConfig.ReforgeFailureCost.FULL.name()), false);
        }

        if (BridgeBootstrap.active("immersive_tanning")) {
            source.sendSuccess(() -> Component.translatable(KEY + "salvage",
                    LeatherSalvage.rewritten().size(),
                    LeatherSalvage.generation(),
                    LeatherSalvage.rewritten().toString()), false);
        }
        return 1;
    }

    private static int inspect(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        if (!level.isLoaded(pos)) {
            source.sendFailure(Component.translatable(INSPECT_KEY + "unloaded", pos.toShortString()));
            return 0;
        }
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty()) {
            source.sendFailure(Component.translatable(INSPECT_KEY + "not_station", pos.toShortString()));
            return 0;
        }
        StationHost host = hostOpt.get();
        StationRecord rec = host.readRecord();
        Optional<StationSession> live = ClaimManager.byHost(level.dimension(), pos);

        source.sendSuccess(() -> Component.translatable(INSPECT_KEY + "summary",
                pos.toShortString(),
                Component.translatable(host.kind().translationKey()),
                Component.translatable("station.immersive_apotheosis.phase." + rec.phase().id),
                rec.revision(),
                rec.roles().size(),
                host.hasAnyNativeItems() ? 1 : 0,
                live.isPresent() ? live.get().playerId().toString() : (rec.owner() != null ? rec.owner().toString() : "-")), false);

        if (rec.tx() != null) {
            StationRecord.TxRecord tx = rec.tx();
            source.sendSuccess(() -> Component.translatable(INSPECT_KEY + "tx",
                    tx.id().toString(),
                    tx.op().id,
                    tx.status().id,
                    tx.hookState().id,
                    tx.paid() ? 1 : 0), false);
        }
        if (rec.fault() != null) {
            StationRecord.FaultRecord f = rec.fault();
            String txIdStr = rec.tx() != null ? rec.tx().id().toString() : "-";
            String hookStr = rec.tx() != null ? rec.tx().hookState().id : StationRecord.HookState.UNCERTAIN.id;
            source.sendSuccess(() -> Component.translatable(INSPECT_KEY + "fault",
                    txIdStr, hookStr, f.reason(), f.timestamp()), false);
        }
        return 1;
    }

    private static int release(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        if (!level.isLoaded(pos)) {
            source.sendFailure(Component.translatable(RELEASE_KEY + "unloaded", pos.toShortString()));
            return 0;
        }
        Optional<StationHost> hostOpt = StationHosts.resolveExisting(level, pos);
        if (hostOpt.isEmpty()) {
            source.sendFailure(Component.translatable(RELEASE_KEY + "not_station", pos.toShortString()));
            return 0;
        }
        StationHost host = hostOpt.get();
        StationRecord before = host.readRecord();

        // Quarantined faults require manual audit and MUST NOT be auto-released (§4.2).
        if (before.isQuarantined()) {
            source.sendFailure(Component.translatable(RELEASE_KEY + "fault_refused", pos.toShortString()));
            return 0;
        }

        Optional<StationSession> live = ClaimManager.byHost(level.dimension(), pos);
        if (live.isPresent()) {
            StationController.interruptSession(source.getServer(), live.get(), StationReason.INTERRUPTED);
        } else {
            StationRecord settled = StationRecovery.settleIfOrphaned(host, false);
            if (settled.owner() != null && settled.ownerUntil() == 0L) {
                StationTransaction.execute(host, ctx -> {
                    StationRecord next = ctx.before().toBuilder()
                            .bumpRevision()
                            .ownerUntil(level.getGameTime())
                            .build();
                    host.writeRecord(next);
                    return next;
                });
            }
        }

        StationRecord after = host.readRecord();
        StationController.SyncBridge bridge = StationController.syncBridge();
        if (bridge != null) {
            if (after.phase() == StationRecord.Phase.EMPTY && !host.hasAnyNativeItems()) {
                StationIndex.markEmpty(level.dimension(), pos);
                bridge.sendForget(level, pos, after, StationReason.OK);
            } else {
                bridge.broadcastView(level, pos, after, null);
            }
        }

        source.sendSuccess(() -> Component.translatable(RELEASE_KEY + "done",
                pos.toShortString(),
                Component.translatable("station.immersive_apotheosis.phase." + after.phase().id)), true);
        return 1;
    }

    private static String configuredModeLabel(StationKind kind) {
        return switch (kind) {
            case SIMPLE_REFORGING -> ServerConfig.get(ServerConfig.PERFORMED_SIMPLE_REFORGING).name();
            case REFORGING -> String.valueOf(ServerConfig.get(ServerConfig.PERFORMED_REFORGING));
            case SALVAGING -> String.valueOf(ServerConfig.get(ServerConfig.PERFORMED_SALVAGING));
            case GEM_CUTTING -> String.valueOf(ServerConfig.get(ServerConfig.PERFORMED_GEM_CUTTING));
            case AUGMENTING -> String.valueOf(ServerConfig.get(ServerConfig.PERFORMED_AUGMENTING));
            case SOCKETING -> String.valueOf(ServerConfig.get(ServerConfig.PERFORMED_SOCKETING));
        };
    }

    private static String version(String modId) {
        return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getVersion().toString()).orElse("-");
    }

    private ReportCommand() {}
}
