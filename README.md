# Immersive Apotheosis

*NeoForge 1.21.1 (`21.1.235+`, tested on `21.1.268`, Java 21), for Apotheosis `8.9.1` (`[8.9.0,9.0)`).* Also available for Forge 1.20.1 (`main` branch). The Immersive family's home for Apotheosis.

In 1.2.0, choose a reforge offer, work the heated studs and take the finished gear from the tray. Eleven workflows across six tables put the tools and materials in the world. Check the cost before binding. Apotheosis supplies the recipes, rolls and limits.

- **Hands-on stations.** Work directly on six existing tables. Reforge equipment, salvage parts, cut gems, augment affixes and use gems or sigils at the Smithing Table.
- **Master craftsmanship leaves room for gems.** Player-made Fine and Masterwork smithing, leatherwork, and jewelry always have guaranteed socket floors.
- **Jewelry takes affixes and gems.** Immersive Jewelry pieces reforge, socket, and salvage like gear, and their affixes and gems work while worn under Jewelry's own equipment rules.
- **The family fits together.** The Smith's Forge refuses to melt gear with socketed gems, salvaging yields Binding Leather instead of vanilla leather, and Apotheosis's Gem Dust crafts Polishing Compound.

**Required on both sides** Minecraft `1.21.1`, NeoForge `21.1.235+` (tested on `21.1.268`, Java 21), Apotheosis `8.9.0+` (tested on `8.9.1`), Placebo `9.9.4+`, Apothic Attributes `2.10.0+`, plus Apotheosis's required companions (Apothic Spawners, Apothic Enchanting, Patchouli).

**Optional integrations** Immersive Smithing (`1.3.6+`), Immersive Tanning (`1.4.2+`), Immersive Jewelry (`1.4.1+`), Immersive Enchantment (`1.3.0+`), Curios (`9.5.1+1.21.1`+), Iron's Spells 'n Spellbooks (`3.16.5+`), Runic Skills (`2.5.4+`), Hands-On Vanilla (`1.6.2`) + Diegesis (`1.0.0-beta.34`), JEI (`19.64.0.455+`) and Jade (`15.11.0+`). Each integration activates automatically only when its corresponding mod is installed. *(ApothicCurios has no 1.21.1 release; its exclusion safeguard remains cleanly dormant.)*

**Sharing the Smithing Table** Keep Hands-On Vanilla smithing enabled with a [supported Diegesis pair](docs/COMPATIBILITY.md#hands-on-vanilla-and-diegesis). Use the right mark for gems and sigils. An ordinary empty-hand click at an idle table keeps the usual smithing interaction.

## Documentation

Full player and pack-maker guides live in [the documentation index](docs/README.md):

- [Getting Started](docs/GETTING_STARTED.md) — requirements, installation, controls, and your first 10 minutes
- [Performed Stations](docs/WORKSTATIONS.md) — controls, costs and outcomes for all six tables
- [Craftsmanship & Bridges](docs/CRAFTSMANSHIP_BRIDGES.md) — socket floors, Smith's Forge melt guard, Binding Leather salvage, and Gem Dust polishing
- [Immersive Jewelry](docs/JEWELRY.md) — jewelry categories, all 53 affixes, borrowed gem bonuses, and worn balance caps
- [Commands](docs/COMMANDS.md), [Configuration](docs/CONFIGURATION.md), [Compatibility](docs/COMPATIBILITY.md), [Pack Authors](docs/PACK_AUTHORS.md), and [FAQ & Troubleshooting](docs/FAQ.md)

## Performed stations

Work directly on the table with your main hand. Place inputs on the top marks, select a job and review the price and risks. Use the seal, wait for readiness and confirm with a new Enter or attack. During the count-in, Escape or Exit (default Backspace) cancels for free. After binding, either control requires a second press within 40 ticks to abandon. Paid costs still apply.

Use primary (left mouse or R) and secondary (right mouse or G). Move with the mouse or arrows, fine-tune with Left Control and recenter with Home. Collect from the tray and return unused stock at the front rim. WORLD is the default camera. Customize station bindings under Controls and assistance in the client configuration.

[All eleven workflows](docs/WORKSTATIONS.md) cover both reforge tables, quick and batch salvage, gem cutting (`Purity` upgrades), augmenting (upgrade for 2 Enhancement sigils + XP levels, reroll for 1 Enhancement sigil + XP levels), gem setting, adding sockets, withdrawal and unnaming. Ordinary smithing, trims, upgrades, and Apotheosis Malice/Supremacy recipes remain available. Install matching client and server versions for protocol `3.3`.

## Master craftsmanship

Qualifying player-made equipment always has at least this many sockets:

| Craft Grade | Minimum Sockets | Qualifying Sources |
|---|---|---|
| **Fine** | `1` | Smithing *Fine*, Tanning *Fine*, Jewelry *Fine* & *Exceptional* |
| **Masterwork** | `2` | Smithing *Masterwork*, Tanning *Masterwork*, Jewelry *Masterwork* |

"Player-made" requires:
- **Immersive Smithing:** Carries a player Maker's Mark and is not Faulty.
- **Immersive Tanning:** Bench-stitched by a player (`ImmersiveTanningAPI.playerMade`; excludes villager-crafted leatherwork).
- **Immersive Jewelry:** Carries a jeweler's `maker` name (subject to `jewelry.maxSockets`, default `1`).

Loot drops and villager trades receive no floor. Floors are evaluated live via `GetItemSocketsEvent` (never baked into item components), remain idempotent across repeated reforges, and count toward Apotheosis's Sigil of Socketing limit.

## Immersive Jewelry and Apotheosis

Rings, amulets, bracelets, and circlets register dedicated Apotheosis `LootCategory` entries (`immersive_apotheosis:ring`, `amulet`, `bracelet`, `circlet`) with **53** built-in affix JSON files spanning Apotheosis 8.x's `stat`, `basic_effect`, and `ability` pools across all five rarities (`Common–Mythic`):
- **Rings (Offense, 13 affixes):** Critical chance, critical damage, life steal, armor/protection pierce, experience, luck, bleeding, weakness, speed, ancient knowledge, executing, thunderstruck.
- **Amulets (Defense, 13 affixes):** Max health, armor, toughness, overheal, healing received, knockback resistance, movement speed, experience, resistance/instant health when hurt, magic/physical(blockading)/explosion damage reduction.
- **Bracelets (Dexterity, 12 affixes):** Bow draw speed, arrow damage, arrow velocity, attack speed, mining speed, block interaction range, speed, haste, fall damage reduction, thunderstruck.
- **Circlets (Mind, 11 base + 4 Iron's Spellbooks):** Experience, block/entity interaction range, max health, mining speed, luck, healing received, magic damage reduction, haste, blindness retaliation, ancient knowledge — plus spell power, max mana, mana regen, and cooldown reduction when Iron's Spells 'n Spellbooks is loaded.

Every registered Apotheosis or addon gem without an explicit jewelry bonus automatically borrows a transferable bonus (`AttributeBonus`, `MultiAttrBonus`, `DamageReductionBonus`, or `MobEffectBonus`) on reload — melee for rings, ranged for bracelets, body armor for amulets, and helmet for circlets.

Worn pieces apply bonuses through Immersive Jewelry's `IJewelryEffectContributor` system (broken pieces are inert; per-form slot caps apply; `jewelry.maxRarity = "apotheosis:epic"`, `0.5` affix/gem attribute scaling, `maxSockets = 1`, and `maxActiveAffixes = 2` by default). Tooltips show exact worn values, rarity-cap notices, and dormant affixes.

## Configuration

Per-world server config at `<world>/serverconfig/immersive_apotheosis-server.toml` (seed new modpack worlds via `defaultconfigs/immersive_apotheosis-server.toml`), synced automatically to clients:

| Section | Option | Default | Notes |
|---|---|---|---|
| `sockets` | `enabled` | `true` | Master switch for player-made socket floors |
| | `fineFloor`, `masterworkFloor` | `1`, `2` | Range `0–3` |
| | `smithing`, `tanning`, `jewelry` | `true` | Per-mod socket floor toggles |
| `smithing` | `refuseSocketedMelting` | `true` | Smith's Forge refuses gear with socketed gems until withdrawn |
| `tanning` | `bindingLeatherSalvage` | `true` | Rewrites vanilla-leather salvage outputs to `immersive_tanning:binding_leather` (`/reload` to refresh) |
| `jewelry` | `enabled` | `true` | Master switch for jewelry Apotheosis categories |
| | `rings`, `amulets`, `bracelets`, `circlets` | `true` | Per-form category toggles |
| | `maxRarity` | `"apotheosis:epic"` | Maximum effective rarity of worn jewelry affixes (`common`–`mythic`) |
| | `affixValueMultiplier`, `gemValueMultiplier` | `0.5`, `0.5` | Range `0.0–2.0` (`1.0` = full gear parity) |
| | `maxSockets` | `1` | Range `0–3`; overrides higher socket floors on jewelry unless raised |
| | `maxActiveAffixes` | `2` | Range `0–8`; stat affixes activate first, remainder become dormant |
| `stations` | `salvaging`, `socketing`, `gemCutting`, `reforging`, `augmenting` | `true` | Controls hands-on routing. Simple Reforging and sigils inherit by default |

See [Configuration](docs/CONFIGURATION.md) for server economics, per-station difficulty, accessibility, camera and client controls.

## Commands & Permissions

See [operator recovery commands](docs/COMMANDS.md) for `inspect` and `release`.

- `/immersiveapotheosis report` (operator permission level `2`) — prints loaded Apotheosis & Immersive Apotheosis versions, active sister-mod bridges, jewelry categories & borrowed gem bonus counts, ApothicCurios exclusion status, performed vs. instant station modes, and rewritten Binding Leather salvaging recipes.
- `immersive_apotheosis.bypass_performances` (NeoForge boolean permission node, default `false`) — allows granted players to perform station actions instantly when `stations.allowPermissionBypass = true`.

## Java & IMC API

`com.otectus.immersiveapotheosis.api.ImmersiveApotheosisAPI`, `IStationAssistSource` (1.2.0, all six stations including Augmenting), and legacy `IPerformanceAssistSource`:
- Register via `ImmersiveApotheosisAPI.registerStationAssistSource((player, stationId) -> ...)` (or IMC `"station_assist_source"`) during mod construction or `FMLCommonSetupEvent`. Legacy `registerAssistSource` / IMC `"assist_source"` remain supported for the four original stations.
- At performance start, `ServerConfig.TIMING_WINDOW_MULTIPLIER` is multiplied by every registered source's multiplier (each clamped to `0.5–2.0`, product clamped to `0.5–2.0`; exceptions or non-finite values count as `1.0`) and sent to the client at the start of work.

## License

GPL-3.0. See `LICENSE`.
