# Compatibility & Platform Notes

Immersive Apotheosis is built around isolated, fail-safe integrations so optional mods can be added or removed cleanly without breaking stations or world saves.

## Platform & version availability

- **Supported platform:** **Minecraft 1.20.1** on **Forge `47+`** (built and tested against Forge `47.4.23` on **Java 17**). A full **Minecraft 1.21.1 / NeoForge** port is maintained on the `neoforge-1.21.1` branch.
- **Target build** `immersive-apotheosis-1.2.0.jar`, Forge 1.20.1 only. Use matching jars on both sides.
- **Station scope** includes Simple and Full Reforging, Salvaging, Gem Cutting, Augmenting and the Smithing Table. Adventure and station rules determine availability. Other winning smithing recipes retain ordinary handling.

![Apotheosis Reforging Table, Salvaging Table, Gem Cutting Table, and bookshelf setup on deepslate tiles](/screenshots/docs/immersive-apotheosis/apotheosis-stations-lineup.webp "Immersive Apotheosis works directly on Apotheosis's and Minecraft's existing station blocks with no duplicate blocks or items.")

## Dependencies

### Required (both client and server)

- **Apotheosis** (`[7.4.8,7.4.9)`), **Placebo** (`8.6.2+`, tested on `8.6.3`), and **Apothic Attributes** (`1.3.5+`, tested on `1.3.7`).
- Apotheosis's **Adventure module** must remain enabled in Apotheosis's config, as Immersive Apotheosis registers `LootCategory` entries, gem registry callbacks, socket floor events, and Adventure station menu hooks during setup.

### Optional sister mods

Each sister-mod bridge (`bridge.smithing`, `bridge.tanning`, `bridge.jewelry`) is loaded reflectively by class name inside `BridgeBootstrap` only after `ModList.get().isLoaded(...)` succeeds. If a sister mod is absent—or if an incompatible version throws during bridge initialization—that bridge disables gracefully with a single log warning while all performed stations and remaining bridges continue normally.

- **Immersive Smithing (`[1.0,)`):** Enables Fine/Masterwork socket floors (requires a player Maker's Mark and non-Faulty quality) and the Smith's Forge gem melt guard (`smithing.refuseSocketedMelting`). Apotheosis's `SmithingTransformRecipe` recipes (Gem Socketing and Sigils of Socketing, Withdrawal, and Unnaming) remain functional alongside Immersive Smithing.
- **Immersive Tanning (`[1.0,)`):** Enables Fine/Masterwork socket floors for player bench-stitched leatherwork (`ImmersiveTanningAPI.playerMade`) and rewrites vanilla-leather salvaging recipes to output `immersive_tanning:binding_leather`.
- **Immersive Jewelry (`[1.0,)`):** Activates the four jewelry categories (`ring`, `amulet`, `bracelet`, `circlet`), 50 built-in jewelry affixes, runtime gem bonus borrowing, balanced worn effects via `IJewelryEffectContributor`, jeweler socket floors, custom worn tooltips, and `#immersive_jewelry:polishing_dusts` support for `apotheosis:gem_dust`.

---

## Third-party mod interactions

### ApothicCurios

When **Curios** and **ApothicCurios** (`[1.0,)`) are installed alongside Immersive Jewelry, ApothicCurios normally fires hook affixes (`doPostAttack`, `doPostHurt`, `onHurt`, `onBlockBreak`, `onArrowFired`) on every equipped curio regardless of its `LootCategory`. Because Immersive Jewelry pieces already execute their affixes and gem triggers through Immersive Jewelry's own worn-effect contributor (respecting broken jewelry and per-form slot caps), running ApothicCurios unmodified would trigger hook affixes twice.

- **How duplication is prevented:** An optional mixin (`ApothicCuriosMixin`, `require = 0`) filters `immersive_jewelry` stacks out of `ApothicCuriosMod#getEquippedCurios`.
- **Bytecode-verified fail-safe:** `MixinPlugin` inspects the transformed method bytecode at load time and records `immersive_apotheosis.apothiccurios_exclusion = applied`. If a modified build of ApothicCurios changes that method signature and the mixin does not attach, `ApothicCuriosExclusion` automatically disables Immersive Jewelry's own hook dispatch (`Status.FAILED`) so **hooks still never fire twice**.
- **Attributes never double:** ApothicCurios applies attribute affixes only for its own `curios:<slot>` categories, whereas Immersive Jewelry items match `immersive_apotheosis:<form>` categories registered ahead of `curios:*`.
- **Verification:** Run `/immersiveapotheosis report` to confirm `ApothicCurios exclusion: applied` (or `absent` when ApothicCurios is not installed).

### Curios (`5.14.1+1.20.1`+, without ApothicCurios)

Works seamlessly with Immersive Jewelry. Note that `immersive_apotheosis:<form>` predicates match only Immersive Jewelry's items (`immersive_jewelry:ring`, `amulet`, `bracelet`, `circlet`); generic Curios accessories from other mods remain untouched unless ApothicCurios or a custom datapack targets them.

### Iron's Spells 'n Spellbooks (`irons_spellbooks`)

Unlocks four conditional stat affixes for Immersive Jewelry circlets (**Arcane**, **Deep-Welled**, **Replenishing**, and **Quickened**), gated behind `forge:mod_loaded` (`irons_spellbooks`) so packs without Iron's Spellbooks load cleanly with zero missing-attribute errors.

### Immersive Enchanting & EasyMagic

- **Immersive Enchanting** handles its own Apotheosis enchanting-table integration; Immersive Apotheosis makes zero changes to enchanting tables or enchanting menus.
- **EasyMagic** yields enchanting table ownership when Apotheosis's enchanting tile entity is active.

### Runic Skills & progression mods

The optional Runic Skills bridge supplies the crafting actor during smithing match and assembly when supported. Check bridge status on the installed version. Test bonus hooks with your pack before rollout. Assistance sources can supply per-player tolerances through the [API](PACK_AUTHORS.md#java-and-imc-api).

An active bridge can coexist with a skill lock. In the Runic Skills 2.5.4 default test profile, Simple Reforging required Magic 14 and Wisdom 12, and Full Reforging required Magic 18 and Wisdom 16. Check the installed pack’s `config/RunicSkills/runicskills.lockItems.json5` and the character’s skills if a station refuses interaction before the owner panel appears. Pack authors can change these requirements.

### Runecraft RPG and graphics options

Use the Forge version pinned by the pack. The local Runecraft RPG snapshot uses 47.4.29. Three other mods in that snapshot require at least 47.4.28. The standalone Immersive Apotheosis test target remains 47.4.23.

**Hands-On Vanilla can share the Smithing Table.** Leave `smithing_table=true` on clients with either of these Forge 1.20.1 combinations.

| Hands-On Vanilla | Diegesis |
|---|---|
| 1.6.0 | 1.0.0-beta.31 |
| 1.6.2 | 1.0.0-beta.34 |

Use a compatible gem or sigil on the right mark, or crouch-use eligible equipment on the left mark. Immersive Apotheosis handles that job, including the seal, return rim and tray. This applies to gem setting, adding sockets, withdrawal and unnaming. Use an idle table with an empty hand for ordinary Hands-On Vanilla smithing. The rear strip and ordinary side faces stay available. Finish or return a staged job before changing activities. The winning recipe still determines what can be made.

This optional client integration checks the version pair and both Diegesis hooks, and follows live server config reloads (`stations.socketing` and `stations.sigils`) via `RulesS2C`. It leaves other tables and all configuration files alone. Without Hands-On Vanilla, ordinary smithing opens the normal menu. Hands-On Vanilla and Diegesis are unnecessary on a dedicated server.

**Fallback for an unsupported pair with a conflict.** If the Diegesis focus screen still opens on a valid mark, close it and check for staged stock before supplying another item. Check the versions and the Immersive Apotheosis startup log. If selective routing is unavailable, close the game, set `smithing_table=false` in the affected client's `config/handson_vanilla.properties` and restart. This trades Hands-On Vanilla smithing for the normal menu. Leave `smithing_table_blocks` and unrelated settings unchanged. To restore Hands-On Vanilla smithing with a supported pair, set the option back to true and restart.

If Jupiter omits the camera or discovery selector, close the game and edit `config/immersive_apotheosis-client.toml` directly. The defaults are `camera = "WORLD"` and `discovery = "AUTO"`. The named Runic Skills title overlay moves to the upper-left margin (below the station card and above chat) during station use or when aiming at an enabled station. Its queue still advances. Look away after finishing to restore its normal placement.

A separate installation with Runic Skills 2.5.4, Embeddium 0.3.31, Oculus 1.8.0, Complementary Unbound r5.10.1 and Excalibur V1.20 completed one scripted operation per workstation on a qualified character. Other shaders, resource packs and aspect ratios may change visibility.

### JEI, Jade and Patchouli

JEI provides station guides and examples. Live eligibility and prices come from the table. There is no automatic recipe transfer. Jade uses cached discovery information. AUTO avoids duplicate idle hints. The station card takes priority over Jade’s block label during work and confirmation. Private quotes and bind warnings remain on the operator's display. `StationJadePlugin` isolates all client-only types inside `StationJadeClient` so dedicated servers running Jade load plugins cleanly. Apotheosis supplies its own Patchouli guide.

**Known viewer limitation.** JEI 15.20.0.135 logged an index error while assembling the native Apotheosis 7.4.8 socketing preview in its vanilla smithing category. The same preview error occurred with Immersive Apotheosis absent. The hands-on socketing operation completed with it installed. Use the station guide and live table to check inputs if that preview is missing.

## Multiplayer and dedicated servers

Install matching builds on the server and all clients. Protocol 3.3 carries public workpiece views, owner-only quotes, bounded inputs and settlement messages. The server validates claims and recipes, simulates work and settles transactions. A remote observer sees cosmetic roles and tool motion. An addition's visible type distinguishes the press, die, puller and stamp. The owner alone receives the detailed quote.

Settings in `<world>/serverconfig/immersive_apotheosis-server.toml` govern the world. The optional `immersive_apotheosis.bypass_performances` permission skips the gesture where enabled. See [recovery commands](COMMANDS.md) for interrupted jobs.
