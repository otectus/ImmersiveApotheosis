# Changelog

Notable changes to Immersive Apotheosis. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and versions follow [Semantic Versioning](https://semver.org/).

## [1.2.0] - Unreleased (NeoForge 1.21.1)

Initial Minecraft 1.21.1 / NeoForge release with full functional, behavioral, and visual parity with Immersive Apotheosis 1.2.0 on Forge 1.20.1, natively adapted to Apotheosis 8.9.1.

Work directly on six tables in eleven hands-on workflows. The gear, ingredients and tools stay in view. Check the price and consequences in one panel, use the seal when ready and take your result from the tray.

### At the workbench

- **Simple Reforging** shows where the equipment, materials and sigil belong. Pick an offer, watch heat and force, then flatten the studs to finish the seal. Reforging follows Apotheosis 8.9.1 rarity materials and spends the quoted XP in points, including exactly 208 XP for Rare II.
- **Full Reforging** adds alignment feedback. See how heat, force and missed strikes affect the portion of the roll you keep. Abandoning a bound reforge returns the original item and spends the quoted cost.
- **Salvaging** shows components separating as you work. Review the batch before sealing. Embedded gems are destroyed. For a short sever, hold on target and release on the cue.
- **Gem Cutting** separates alignment, grinding, cooling and polishing. Works natively with Apotheosis 8.9.1 `Purity` tiers (`Cracked` through `Perfect`) and data-driven `PurityUpgradeRecipe` rules, including lower-tier material conversions. Check depth and heat independently as the facets change.
- **Augmenting** keeps the chosen affix in view as you page. Follow the rising rune to upgrade for two Enhancement sigils (plus Apotheosis's configured XP level cost) or the forked rune to reroll for one sigil (plus configured XP level cost). Collect the paid result even after an interruption.
- **Smithing** lets you set a gem, add a socket, withdraw gems or remove an affix name. Each operation has its own contact marks and tools. The table rejects hidden gem data and additions that cannot grant a socket, leaves ordinary smithing, armor trims, upgrades, and Apotheosis Malice/Supremacy recipes untouched, and prevents failed setting wear from breaking the item.

### Craftsmanship bridges & Immersive Jewelry

- **Master craftsmanship socket floors** guarantee Fine (`1`) and Masterwork (`2`) minimum sockets on player-made gear from Immersive Smithing (`1.3.6+`), Immersive Tanning (`1.4.2+`), and Immersive Jewelry (`1.4.1+`), evaluated live via `GetItemSocketsEvent`.
- **Family bridges** guard socketed equipment from melting in the Smith's Forge, rewrite leather-output salvaging recipes (`apotheosis:salvaging/other/leather_armor` and `leather_horse_armor`, plus datapack additions) to yield Binding Leather, and register `apotheosis:gem_dust` in `#immersive_jewelry:polishing_dusts`.
- **Immersive Jewelry categories & affixes** register `immersive_apotheosis:ring`, `amulet`, `bracelet`, and `circlet` with 53 built-in affix JSON files covering Apotheosis 8.9.1's `stat`, `basic_effect`, and `ability` pools across all five rarities (`Common–Mythic`), runtime `Purity`-aware gem bonus borrowing, worn effects with re-entrancy protection and balance caps, and four conditional Iron's Spells 'n Spellbooks circlet affixes (`neoforge:mod_loaded`).

### Controls and recovery

- Stay in WORLD by default or opt into shoulder or cinematic framing. Remap the controls, position the cursor with the keyboard, toggle holds and use high contrast, reduced motion or narration. Contact cues follow the workpiece. Other players see the tools in use.
- Escape and Exit (Backspace by default) cancel preparation for free. After binding, release and press again within 40 ticks to confirm abandonment. Receipts distinguish a paid outcome from a failed attempt. Retrieval guidance stays with the result.
- Staged items and paid results survive ordinary interruptions, chunk unloads, reloads, and restarts. Ownership protects active work. Occupied blocks release their contents once when broken. Pick-block omits station contents.
- Live server rule updates (`RulesS2C`) immediately sync station toggles and sigil switches to connected clients. Use `/immersiveapotheosis report`, `inspect <pos>`, and `release <pos>` for diagnostics and recovery.

### Compatibility and installation

- Requires Minecraft `1.21.1`, NeoForge `21.1.235+` (tested on `21.1.268`, Java 21), Apotheosis `8.9.0+` (tested on `8.9.1`), Placebo `9.9.4+`, and Apothic Attributes `2.10.0+`. Update client and server together for protocol `3.3` (`CustomPacketPayload`).
- Optional integrations verified on 1.21.1: Immersive Smithing `1.3.6`, Immersive Tanning `1.4.2`, Immersive Jewelry `1.4.1`, Immersive Enchantment `1.3.0`, Runic Skills `2.5.4`, Curios `9.5.1+1.21.1`, Iron's Spells 'n Spellbooks `3.16.5`, Hands-On Vanilla `1.6.2` + Diegesis `1.0.0-beta.34`, JEI `19.64.0.455`, and Jade `15.11.0`.
- Dedicated-server Jade plugin scanning loads cleanly without referencing client classes.
- **ApothicCurios exception:** No 1.21.1 release of ApothicCurios exists; the optional `@Pseudo` exclusion mixin remains safely dormant (`not installed`).
- Pack makers can supply station assistance for all six hosts via `ImmersiveApotheosisAPI` (`IStationAssistSource` / IMC `"station_assist_source"`). [Read the player guide](docs/WORKSTATIONS.md) for controls, costs and recovery.

## [1.1.1] - 2026-10-12 (Forge 1.20.1)

Supersedes 1.1.0 (2026-09-28) on Forge 1.20.1 with the vanilla container workbench look and consolidates all changes since 1.0.0. See the Forge `main` branch for full 1.20.1 release history.
