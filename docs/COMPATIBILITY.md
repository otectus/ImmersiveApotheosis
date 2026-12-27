# Compatibility & Platform Notes

Immersive Apotheosis is built around isolated, fail-safe integrations so optional mods can be added or removed cleanly without breaking stations or world saves.

## Platform & version availability

- **Supported platform:** **Minecraft 1.21.1** on **NeoForge `21.1.235+`** (built and tested against NeoForge `21.1.268` and dedicated server `21.1.250` on **Java 21**). Forge 1.20.1 continues to be maintained on `main`.
- **Target build:** `immersive-apotheosis-neoforge-1.21.1-1.2.0.jar`, NeoForge 1.21.1 only. Use matching jars on both sides.
- **Station scope:** Simple and Full Reforging, Salvaging, Gem Cutting, Augmenting, and the Smithing Table. Other winning smithing recipes (vanilla upgrades, armor trims, Apotheosis Malice/Supremacy, and third-party recipes) retain ordinary handling.

![Apotheosis Reforging Table, Salvaging Table, Gem Cutting Table, and bookshelf setup on deepslate tiles](/screenshots/docs/immersive-apotheosis/apotheosis-stations-lineup.webp "Immersive Apotheosis works directly on Apotheosis's and Minecraft's existing station blocks with no duplicate blocks or items.")

## Dependencies

### Required (both client and server)

- **Apotheosis** (`[8.9.0,9.0)`, tested on `8.9.1`), **Placebo** (`9.9.4+`), and **Apothic Attributes** (`2.10.0+`).
- Apotheosis 8.9.1's own required NeoForge companions: **Apothic Spawners**, **Apothic Enchanting**, and **Patchouli** (`1.21.1-93-NEOFORGE`).

### Optional sister mods

Each sister-mod bridge (`bridge.smithing`, `bridge.tanning`, `bridge.jewelry`, `bridge.runicskills`) is loaded reflectively by class name inside `BridgeBootstrap` only after `ModList.get().isLoaded(...)` succeeds. If a sister mod is absent—or if an incompatible version throws during bridge initialization—that bridge disables gracefully with a single log warning while all performed stations and remaining bridges continue normally.

- **Immersive Smithing (`1.3.6+`):** Enables Fine/Masterwork socket floors (requires a player Maker's Mark and non-Faulty quality) and the Smith's Forge gem melt guard (`smithing.refuseSocketedMelting`).
- **Immersive Tanning (`1.4.2+`):** Enables Fine/Masterwork socket floors for player bench-stitched leatherwork (`ImmersiveTanningAPI.playerMade`) and rewrites vanilla-leather salvaging recipes (`apotheosis:salvaging/other/leather_armor`, `leather_horse_armor`, plus custom datapack recipes) to output `immersive_tanning:binding_leather`.
- **Immersive Jewelry (`1.4.1+`):** Activates the four jewelry categories (`ring`, `amulet`, `bracelet`, `circlet`), 53 built-in jewelry affixes, runtime `Purity`-aware gem bonus borrowing, balanced worn effects via `IJewelryEffectContributor`, jeweler socket floors, custom worn tooltips, and `#immersive_jewelry:polishing_dusts` support for `apotheosis:gem_dust`.
- **Immersive Enchantment (`1.3.0+`):** Coexists cleanly alongside Immersive Apotheosis and Apothic Enchanting; Immersive Apotheosis makes zero changes to enchanting tables or enchanting menus.

---

## Third-party mod interactions

### ApothicCurios (unavailable on 1.21.1)

No Minecraft 1.21.1 release of **ApothicCurios** exists at this time. The optional `@Pseudo` exclusion mixin (`ApothicCuriosMixin`, `require = 0`) and `ApothicCuriosExclusion` guard remain safely isolated and stand down automatically (`Status.ABSENT`, reported as `ApothicCurios exclusion: not installed` in `/immersiveapotheosis report`).

### Curios (`9.5.1+1.21.1`+)

Works seamlessly with Immersive Jewelry. Note that `immersive_apotheosis:<form>` predicates match only Immersive Jewelry's items (`immersive_jewelry:ring`, `amulet`, `bracelet`, `circlet`); generic Curios accessories from other mods remain untouched unless a custom datapack targets them.

### Iron's Spells 'n Spellbooks (`3.16.5+`)

Unlocks four conditional stat affixes for Immersive Jewelry circlets (**Arcane**, **Deep-Welled**, **Replenishing**, and **Quickened**), gated behind `"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "irons_spellbooks"}]` so packs without Iron's Spellbooks load cleanly with zero missing-attribute errors.

### Runic Skills (`2.5.4+`) & progression mods

- Requires NeoForge `21.1.265+` and JEI `19.64.0.455+` per Runic Skills 2.5.4's own mod constraints.
- The optional Runic Skills bridge supplies the crafting actor during smithing match and assembly when supported.
- Skill locks in Runic Skills (`InteractionEventHandler`) run before `StationRouter` (`EventPriority.LOWEST`), so locked equipment or tables are respected cleanly.
- The Runic Skills `runicskills:title_overlay` HUD layer shifts into the upper-left margin (below the station card and above chat) via non-canceling `RenderGuiLayerEvent.Pre/Post` transforms while aiming at or working on an enabled station.
- Assistance sources can supply per-player tolerances through the [API](PACK_AUTHORS.md#java-and-imc-api).

### Hands-On Vanilla and Diegesis

**Hands-On Vanilla can share the Smithing Table.** Leave `smithing_table=true` on clients with a supported NeoForge 1.21.1 pair:

| Hands-On Vanilla | Diegesis |
|---|---|
| `1.6.2` | `1.0.0-beta.34` |
| `1.6.0` | `1.0.0-beta.31` |

Use a compatible gem or sigil on the right mark, or crouch-use eligible equipment on the left mark. Immersive Apotheosis handles that job, including the seal, return rim and tray. This applies to gem setting, adding sockets, withdrawal and unnaming. Use an idle table with an empty hand for ordinary Hands-On Vanilla smithing. The rear strip and ordinary side faces stay available. Finish or return a staged job before changing activities. The winning recipe still determines what can be made.

This optional client integration checks the version pair and both Diegesis hooks, and follows live server config reloads (`stations.socketing` and `stations.sigils`) via `RulesS2C`. Without Hands-On Vanilla, ordinary smithing opens the normal menu. Hands-On Vanilla and Diegesis are unnecessary on a dedicated server.

**Fallback for an unsupported pair with a conflict.** If the Diegesis focus screen still opens on a valid mark, close it and check for staged stock before supplying another item. Check the versions and the Immersive Apotheosis startup log. If selective routing is unavailable, close the game, set `smithing_table=false` in the affected client's `config/handson_vanilla.properties` and restart.

### JEI (`19.64.0.455+`), Jade (`15.11.0+`), and Patchouli

- **JEI** provides station guide pages and example inputs with no automatic recipe transfer.
- **Jade** uses cached discovery information; `AUTO` avoids duplicate idle hints, and the station card takes priority over Jade's block label during work and confirmation. `StationJadePlugin` isolates all client classes inside `StationJadeClient` so servers running Jade load plugins cleanly with zero client classloading errors.
- **Patchouli** supplies Apotheosis's own Chronicle of Shadows guidebook.

## Multiplayer and dedicated servers

Install matching builds on the server and all clients. Protocol `3.3` (`CustomPacketPayload`) carries public workpiece views, owner-only quotes, bounded inputs and settlement messages. The server validates claims and recipes, simulates work and settles transactions. A remote observer sees cosmetic roles and tool motion. An addition's visible type distinguishes the press, die, puller and stamp. The owner alone receives the detailed quote.

Settings in `<world>/serverconfig/immersive_apotheosis-server.toml` govern the world. The optional `immersive_apotheosis.bypass_performances` permission skips the gesture where enabled. See [recovery commands](COMMANDS.md) for interrupted jobs.
