package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.station.SmithingRoute;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRay;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Recipe-aware diegetic first-use prompts and HUD hint glyph rendering using active bound key names (§4.3 & §6.2).
 */
public final class StationHints {
    public static final int ICON_PRIMARY = 0;
    public static final int ICON_SECONDARY = 1;
    public static final int ICON_WHEEL = 2;
    public static final int ICON_KEYBOARD = 3;
    public static final int ICON_SNEAK = 4;
    public static final int ICON_TIME = 5;
    public static final int ICON_XP = 6;
    public static final int ICON_COST = 7;

    /** Suggest a receiver only. The server still decides whether a recipe or material is legal. */
    @Nullable
    static StationRecord.Role receiver(StationKind kind, ItemStack held, @Nullable StationViewS2C view) {
        if (held.isEmpty() || !StationCache.rules().adventure()) return null;
        var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(held.getItem());
        if (item == null) return null;
        return switch (kind) {
            case SIMPLE_REFORGING, REFORGING -> {
                if (item.toString().equals("apotheosis:sigil_of_rebirth")) yield StationRecord.Role.REBIRTH;
                var rarity = dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry.getMaterialRarity(held.getItem());
                yield rarity != null && rarity.isBound() ? StationRecord.Role.MATERIAL : StationRecord.Role.TARGET;
            }
            case SALVAGING -> StationRecord.Role.BATCH;
            case AUGMENTING -> item.toString().equals("apotheosis:sigil_of_enhancement")
                    ? StationRecord.Role.ENHANCEMENT : StationRecord.Role.TARGET;
            case GEM_CUTTING -> {
                if (item.toString().equals("apotheosis:gem_dust")) yield StationRecord.Role.DUST;
                if (!(held.getItem() instanceof dev.shadowsoffire.apotheosis.adventure.socket.gem.GemItem)) yield StationRecord.Role.MATERIAL;
                yield view != null && view.views().stream().anyMatch(r -> r.role()==StationRecord.Role.GEM)
                        ? StationRecord.Role.TWIN : StationRecord.Role.GEM;
            }
            case SOCKETING -> SmithingRoute.INSTANCE.isOptInAddition(Minecraft.getInstance().level,held)
                    ? StationRecord.Role.ADDITION : StationRecord.Role.BASE;
        };
    }

    /** Returns one concrete, translated next-step action prompt using the player's actual keybindings. */
    public static Component approachPrompt(StationKind kind, @Nullable StationViewS2C publicView,
                                           @Nullable OwnerViewS2C ownerView, @Nullable StationRay.PickResult aimed) {
        Minecraft mc = Minecraft.getInstance();
        ItemStack held = mc.player != null ? mc.player.getMainHandItem() : ItemStack.EMPTY;

        if (publicView == null || publicView.phase() == StationRecord.Phase.EMPTY) {
            if (kind == StationKind.SOCKETING && mc.level != null) {
                if (!held.isEmpty() && SmithingRoute.INSTANCE.isOptInAddition(mc.level, held)) {
                    return Component.translatable("station.immersive_apotheosis.action.opt_in");
                }
                return Component.translatable(held.isEmpty() ? "station.immersive_apotheosis.action.ordinary_smithing"
                        : "station.immersive_apotheosis.guide.socketing.place");
            }
            return Component.translatable("station.immersive_apotheosis.guide." + kind.id + ".place");
        }

        if (publicView.phase() == StationRecord.Phase.QUARANTINED) {
            return Component.translatable("station.immersive_apotheosis.reason.fault");
        }
        if (publicView.phase() == StationRecord.Phase.WORKING) {
            StationClient.ActiveWork work = StationClient.activeWork();
            if (work != null && work.start.header().host().pos().equals(publicView.host().pos())) {
                return activeStageTitle(work);
            }
            if (publicView.busy() && ownerView == null) {
                return Component.translatable("station.immersive_apotheosis.reason.busy");
            }
            return Component.translatable("station.immersive_apotheosis.phase.working");
        }
        if (publicView.busy() && ownerView == null) {
            return Component.translatable("station.immersive_apotheosis.reason.busy");
        }
        if (publicView.phase() == StationRecord.Phase.RECOVERY) {
            return Component.translatable("station.immersive_apotheosis.action.recover");
        }
        if (publicView.phase() == StationRecord.Phase.OUTPUT) {
            return Component.translatable("station.immersive_apotheosis.action.collect");
        }
        if (publicView.phase() == StationRecord.Phase.READY) {
            return Component.translatable("station.immersive_apotheosis.action.confirm");
        }
        if (aimed != null && aimed.zone().role() == StationRecord.Role.RETURN) {
            return Component.translatable("station.immersive_apotheosis.action.remove");
        }
        if (ownerView != null && ownerView.reason() != com.otectus.immersiveapotheosis.station.StationReason.OK) {
            return Component.translatable(ownerView.reason().translationKey());
        }
        return Component.translatable("station.immersive_apotheosis.action.details",
                StationInput.DETAILS.getTranslatedKeyMessage());
    }

    /** Returns the localized title of the active work stage (e.g. "1 · Soften the bindings"). */
    public static Component activeStageTitle(StationClient.ActiveWork work) {
        if (work.sim.customState() instanceof com.otectus.immersiveapotheosis.minigame.ShortSeverSimulation) {
            return Component.translatable("station.immersive_apotheosis.action.short_sever");
        }
        if (work.sim.customState() instanceof com.otectus.immersiveapotheosis.minigame.AugmentState aug) {
            return Component.translatable(stageTitleKey(aug.stage()));
        }
        com.otectus.immersiveapotheosis.minigame.WorkState ws = work.sim.legacyState();
        if (ws != null) {
            return Component.translatable(stageTitleKey(ws.stage()));
        }
        return Component.translatable(work.start.kind().translationKey());
    }

    /** Returns the localized contextual instruction for the current stage & operation. */
    public static Component activeStageGuide(StationClient.ActiveWork work) {
        return StationPresentation.guide(work);
    }

    /** Returns the primary/secondary hint icon index (row 0 of station_hints.png) matching the current work stage. */
    public static int activeStageInputIcon(StationClient.ActiveWork work) {
        if (work.sim.customState() instanceof com.otectus.immersiveapotheosis.minigame.AugmentState aug) {
            return aug.stage() == com.otectus.immersiveapotheosis.minigame.WorkStage.ATTUNE ? ICON_SECONDARY : ICON_PRIMARY;
        }
        com.otectus.immersiveapotheosis.minigame.WorkState ws = work.sim.legacyState();
        if (ws != null) {
            return switch (ws.stage()) {
                case HEAT_BINDINGS, ALIGN_FACETS, POLISH_FACETS -> ICON_SECONDARY;
                default -> ICON_PRIMARY;
            };
        }
        return ICON_PRIMARY;
    }

    private static String stageTitleKey(com.otectus.immersiveapotheosis.minigame.WorkStage stage) {
        return "performance.immersive_apotheosis.stage." + stage.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Draws a 16×16 glyph from {@code textures/gui/station_hints.png} (128×64 sheet). */
    public static void drawHintIcon(GuiGraphics gfx, int x, int y, int col, int row) {
        gfx.blit(StationArt.SHEET_HINTS, x, y, col * 16, row * 16, 16, 16, 128, 64);
    }

    /** Draws the color-independent outcome band glyph from row 1 of {@code station_hints.png}. */
    public static void drawBandGlyph(GuiGraphics gfx, int x, int y, OutcomeBand band) {
        int col = switch (band) {
            case PERFECT -> 0;
            case STABLE -> 1;
            case FRAYED -> 2;
            case WEAK -> 3;
            case FAILED -> 4;
            case SHATTERED -> 5;
        };
        drawHintIcon(gfx, x, y, col, 1);
    }

    private StationHints() {}
}
