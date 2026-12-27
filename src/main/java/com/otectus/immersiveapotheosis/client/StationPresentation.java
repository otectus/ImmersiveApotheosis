package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.config.ServerConfig;
import com.otectus.immersiveapotheosis.minigame.*;
import com.otectus.immersiveapotheosis.network.OwnerViewS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.station.Quote;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationRecord.Op;
import com.otectus.immersiveapotheosis.world.StationRecord.Role;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only vocabulary for the HUD, discovery integrations and narration. No recipe execution. */
public final class StationPresentation {
    private StationPresentation() {}

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("station.immersive_apotheosis.panel." + key, args);
    }

    static Component operation(Op op) {
        return Component.translatable("station.immersive_apotheosis.op." + op.id);
    }

    private static Component affix(ResourceLocation id) {
        return Component.translatableWithFallback("affix." + id, id.getPath().replace('_', ' '));
    }

    static int pct(double n) { return (int) Math.round(n * 100); }

    static Quote.Entry selected(OwnerViewS2C view) {
        for (var entry : view.entries()) if (entry.index() == view.selectedIndex()) return entry;
        return null;
    }

    static boolean augment(Op op) { return op == Op.UPGRADE || op == Op.REROLL; }

    private static String shortTierPath(ResourceLocation id) {
        String p = id.getPath();
        return p.startsWith("purity/") ? p.substring("purity/".length()) : p;
    }

    private static Component price(OwnerViewS2C v, Quote.Entry e) {
        return switch (v.op()) {
            case REFORGE -> text("forge", e.index() + 1, e.matCost(), e.sigilCost(), e.requiredLevel(), e.pointsCost());
            case CUT -> e.rarity() == null ? text("custom") : text("cut", e.dustCost(), e.matCost(), shortTierPath(e.rarity()));
            case SALVAGE -> text(StationCache.rules().shortSalvage() && e.maxYield() < ServerConfig.get(ServerConfig.SALVAGE_MIN_OUTPUTS)
                    ? "random" : "yield", e.index() + 1, e.alternatives(), e.minYield(), e.maxYield());
            case UPGRADE, REROLL -> e.requiredLevel() > 0
                    ? text("sigils", e.sigilCost()).append(" · L" + e.requiredLevel())
                    : text("sigils", e.sigilCost());
            case ADD -> text("add", e.maxYield(), e.sockets());
            case SOCKET -> text("socket", e.minYield(), e.alternatives(), e.sockets());
            case WITHDRAW -> text("withdraw", e.alternatives(), e.sockets());
            case UNNAME -> text("unname");
        };
    }

    static Component risk(OwnerViewS2C v) {
        if (v.op() != Op.SALVAGE || v.entries().isEmpty()) return null;
        int count = v.entries().get(0).sockets();
        return count > 0 ? text("destroy", count==16 ? "16+" : count) : null;
    }

    public static List<Component> quote(OwnerViewS2C v, boolean binding, boolean details, int hover) {
        List<Component> rows = new ArrayList<>();
        Quote.Entry chosen = selected(v);
        Component risk = risk(v);
        if (risk != null) rows.add(risk);
        boolean cost = binding || details || ClientConfig.get(ClientConfig.SHOW_COSTS);
        if (augment(v.op()) && !v.entries().isEmpty()) {
            var title = operation(v.op()).copy();
            if (chosen != null) {
                title.append(" · ").append(affix(chosen.key()));
                if (!chosen.details().isEmpty()) title.append(" ").append(text("roll", chosen.details().get(0).valuePermille()/10));
                if (v.op() == Op.REROLL) title.append(" · ").append(text("alternatives", chosen.alternatives()));
            } else if (v.selectedIndex() >= 0 && v.selectedIndex() < v.totalEntries()) {
                var pinned = pinned(v);
                if (pinned != null) title.append(" · ").append(affix(pinned.id())).append(" ").append(text("roll",pinned.valuePermille()/10));
                title.append(" · ").append(text("pinned", v.selectedIndex()+1, v.selectedIndex()/3+1));
            }
            if (cost) title.append(" · ").append(price(v, v.entries().get(0)));
            rows.add(title);
            if (details || chosen == null && !binding) {
                rows.add(text("page", v.page()+1, (v.totalEntries()+2)/3));
                for (var e : v.entries()) {
                    var row = Component.literal(e.index() == v.selectedIndex() ? "▶ " : e.available() ? "· " : "× ");
                    row.append(affix(e.key()));
                    if (!e.details().isEmpty()) row.append(" ").append(text("roll", e.details().get(0).valuePermille()/10));
                    if (!e.available()) row.append(" ×");
                    rows.add(row);
                }
            }
        } else if (cost) {
            if (chosen != null) rows.add(price(v, chosen));
            if (!binding && v.op() == Op.REFORGE) {
                for (var e : v.entries()) if (e.index() == hover && e != chosen)
                    rows.add(text("preview", price(v, e)).append(e.available() ? "" : " ×"));
            }
            if (details && chosen != null) {
                for (var d : chosen.details()) {
                    switch (v.op()) {
                        case REFORGE -> rows.add(affix(d.id()).copy().append(" · ").append(text("roll", d.valuePermille()/10)));
                        case SALVAGE -> rows.add(text("max", d.id().getPath(), d.valuePermille()));
                        case WITHDRAW -> { if (!d.id().equals(chosen.key())) rows.add(text("slot", d.valuePermille()+1, d.id().getPath())); }
                        default -> { }
                    }
                }
            }
        }
        if (v.op()==Op.CUT && (details || binding || chosen == null)) {
            var host = v.header().host();
            var live = StationCache.getPublicView(host.dimension(),host.pos());
            if (live != null) cuttingStock(live,rows,chosen);
        }
        if (binding) rows.add(consequence(v.op()));
        if (Minecraft.getInstance().player != null && Minecraft.getInstance().player.getAbilities().instabuild
                && (augment(v.op()) || v.op()==Op.REFORGE)) rows.add(text("creative"));
        return rows;
    }

    private static void cuttingStock(StationViewS2C live, List<Component> rows, Quote.Entry quote) {
        if (quote != null && quote.rarity() == null) return;
        for (var gem : live.views()) {
            if (gem.role() != Role.GEM || gem.rarity() == null) continue;
            var purity = StationCache.parsePurity(gem.rarity());
            if (purity == null || purity == dev.shadowsoffire.apotheosis.socket.gem.Purity.PERFECT) return;
            var stock = text("materials");
            if (purity.ordinal() > 0) stock.append(text("lower"));
            int dust = 0, material = 0;
            for (var r : live.views()) {
                if (r.role() == Role.DUST) dust = r.count();
                if (r.role() == Role.MATERIAL) material = r.count();
            }
            rows.add(stock.append(" · ").append(text("held", dust, material)));
            return;
        }
    }

    private static Component consequence(Op op) {
        return switch (op) {
            case UPGRADE, REROLL -> text("paid");
            case SALVAGE -> text("minimum");
            case REFORGE -> text("original");
            case CUT -> text("keep", ServerConfig.get(ServerConfig.CUTTING_FAILURE_COST).name());
            default -> text("both");
        };
    }

    static Component abandon(StationClient.ActiveWork w) {
        return text("again", StationInput.EXIT.getTranslatedKeyMessage()).append(" · ").append(consequence(w.start.op()));
    }

    static Component guide(StationClient.ActiveWork w) {
        boolean swap = ClientConfig.get(ClientConfig.SWAP_BUTTONS);
        var p = (swap ? StationInput.CONTEXT : StationInput.PERFORM).getTranslatedKeyMessage();
        var s = (swap ? StationInput.PERFORM : StationInput.CONTEXT).getTranslatedKeyMessage();
        if (w.sim.customState() instanceof ShortSeverSimulation quick)
            return text(quick.holdSteps() >= ShortSeverSimulation.REQUIRED_HOLD_STEPS ? "release" : "hold", p);
        if (w.sim.customState() instanceof AugmentState a) {
            if (a.stage() == WorkStage.BIND_RUNE) return text("beat", p);
            return text(a.activeCharge() >= AugmentSimulation.ATTUNE_MIN && a.activeCharge() <= AugmentSimulation.ATTUNE_MAX
                    ? "letgo" : "attune", s, pct(a.activeCharge()));
        }
        WorkState state = w.sim.legacyState();
        if (state == null) return Component.empty();
        if (state instanceof ReforgeState r && r.activeAnchor() >= 0 && r.activeAnchor() < r.anchors().size()) {
            var a = r.anchors().get(r.activeAnchor());
            if (r.stage() == WorkStage.HEAT_BINDINGS)
                return text(r.heat() >= r.heatLow() && r.heat() <= r.heatHigh() ? "letgo" : "heat",
                        s, pct(r.heat()), pct(r.heatLow()), pct(r.heatHigh()));
            if (r.stage() == WorkStage.STRIKE_ANCHORS)
                return text(Math.abs(r.hammerCharge()-a.targetForce()) <= r.forceTolerance() ? "hit" : "strike",
                        p, pct(r.hammerCharge()), pct(a.targetForce()), pct(r.forceTolerance()), s, pct(a.heat()));
        }
        if (state instanceof CuttingState c && c.stage() == WorkStage.GRIND_FACETS) {
            var f = c.facets().get(c.activeFacet());
            double depth = f.depth()/f.targetDepth();
            return text(depth >= .9 ? "lock" : c.heat() > .76 ? "cool" : "grind", p, pct(depth), pct(c.heat()));
        }
        if (state instanceof SocketState socket) {
            if (socket.stage() == WorkStage.POSITION_GEM) return text("seat", p, s, pct(socket.seating()));
            if (socket.stage() == WorkStage.BEND_PRONGS) {
                var prong = socket.prongs().get(socket.activeProng());
                return text(prong.pressure() >= socket.pressureLow() ? "open" : socket.withdraw() ? "pull" : "press",
                        p, prong.index()+1, pct(prong.pressure()), pct(socket.pressureLow()), pct(socket.pressureHigh()));
            }
        }
        return switch (state.stage()) {
            case CUT_SEAMS -> text("seam", p);
            case EXTRACT_COMPONENTS -> text("extract", p);
            case TRACE_SEAL -> text("trace", p);
            case ALIGN_FACETS -> text("align", s);
            case POLISH_FACETS -> text("polish", s);
            default -> Component.translatable(state.guidance());
        };
    }

    static Component selectedAffix(OwnerViewS2C view) {
        var choice = pinned(view);
        return choice == null ? null : affix(choice.id()).copy().append(" · ").append(text("roll", choice.valuePermille()/10));
    }

    private static Quote.Detail pinned(OwnerViewS2C v) {
        if (v.entries().isEmpty()) return null;
        for (var d : v.entries().get(0).details()) if ((d.flags() & Quote.Detail.FLAG_SELECTED) != 0) return d;
        return null;
    }

    static Component comparison(StationCache.AnchoredVerdict av, OwnerViewS2C after) {
        var before = av.before();
        if (before == null || after == null || !augment(av.op()) || after.entries().isEmpty()
                || !after.header().host().equals(av.resolved().host()) || after.header().revision()!=av.resolved().revision()) return null;
        var old = pinned(before);
        if (old == null) return null;
        var known = before.entries().get(0).details();
        var actual = after.entries().get(0).details();
        if (known.size()!=before.totalEntries() || actual.size()!=after.totalEntries()) return null;
        var changed = actual.stream().filter(d -> av.op()==Op.UPGRADE ? d.id().equals(old.id())
                : known.stream().noneMatch(k -> k.id().equals(d.id()))).toList();
        if (changed.size()!=1) return null;
        var now = changed.get(0);
        return text("compare",affix(old.id()),old.valuePermille()/10,affix(now.id()),now.valuePermille()/10);
    }

    static Component retrieval(StationViewS2C v) {
        var out = Component.empty();
        int count = 0;
        boolean overflow = false;
        for (var item : v.views()) {
            if (item.role() == Role.TRAY) {
                if (count++ > 0) out.append(" · ");
                var type = net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(item.item())
                        ? net.minecraft.core.registries.BuiltInRegistries.ITEM.get(item.item()) : null;
                out.append(item.count() + "× ");
                if (item.gem() != null) {
                    out.append(Component.translatableWithFallback("gem." + item.gem(), item.gem().getPath().replace('_', ' ')));
                    if (item.rarity() != null) out.append(" (" + shortTierPath(item.rarity()) + ")");
                } else out.append(type == null ? Component.literal(item.item().getPath()) : type.getDescription());
            }
            overflow |= item.role() == Role.OVERFLOW;
        }
        if (overflow) out.append(" · ").append(Component.translatable("station.immersive_apotheosis.action.send_overflow"));
        return count > 0 ? text("tray", out) : overflow ? out : text("rim");
    }

    static Component receipt(ResolvedS2C r, Op op) {
        if (r.disposition() == ResolvedS2C.DISP_FAULT || r.disposition() == ResolvedS2C.DISP_REJECTED || op == null)
            return Component.translatable(r.reason().translationKey());
        boolean interrupted = r.disposition() == ResolvedS2C.DISP_INTERRUPTED;
        if (augment(op)) return text(interrupted ? "kept" : "applied", operation(op), r.spentCounts()[1]);
        var band = r.band();
        if (band == null) return Component.translatable(r.reason().translationKey());
        if (op == Op.CUT && (interrupted || !band.grantsFull() || r.reason() != StationReason.OK))
            return text("uncut", r.spentCounts()[2], r.spentCounts()[0]);
        if (op == Op.REFORGE) {
            if (interrupted || band.isFailure() || r.reason() != StationReason.OK) return text("returned");
            if (!band.grantsFull()) return text("partial", Component.translatable("performance.immersive_apotheosis.band." + band.id),
                    pct(band == OutcomeBand.FRAYED ? ServerConfig.get(ServerConfig.REFORGE_FRAYED_RETENTION) : ServerConfig.effectiveWeakRetention()));
        }
        if (op == Op.SALVAGE && (interrupted || band.isFailure())) return text("salvaged");
        if (interrupted || band.isFailure() || r.reason() != StationReason.OK) return text("unchanged");
        return text("done", operation(op), Component.translatable("performance.immersive_apotheosis.band." + band.id),
                String.format(Locale.ROOT, "%.1f", r.score()));
    }
}
