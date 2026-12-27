# Configuration

Client presentation lives in `config/immersive_apotheosis-client.toml`. The server determines costs, timing and eligibility.

| File | Location | Scope & Sync | Reload behavior |
|---|---|---|---|
| Server config | `<world>/serverconfig/immersive_apotheosis-server.toml` | Per-world; automatically synced by NeoForge to all connected clients | Socket floors, melt vetoes, jewelry caps/tooltips, and station settings apply on the next check or session start (`RulesS2C` pushes live station toggle changes immediately); run `/reload` after toggling `tanning.bindingLeatherSalvage` so recipes rebuild, and re-equip worn jewelry to refresh transient attributes |
| Modpack defaults | `<instance>/defaultconfigs/immersive_apotheosis-server.toml` | Copied automatically into `<world>/serverconfig/` whenever a new world is created | Ship your customized TOML here when distributing a modpack or fresh server template |

---

## Server option reference

### `[sockets]`

Controls guaranteed minimum socket floors for qualifying player-made items (`GetItemSocketsEvent`).

| Key | Type | Default | Range | Description |
|---|---|---|---|---|
| `enabled` | `boolean` | `true` | `true` / `false` | Master switch for player-made socket floors across all bridges. |
| `fineFloor` | `int` | `1` | `0`–`3` | Minimum sockets guaranteed on player-made *Fine* gear (and Immersive Jewelry *Fine* & *Exceptional*). |
| `masterworkFloor` | `int` | `2` | `0`–`3` | Minimum sockets guaranteed on player-made *Masterwork* gear. |
| `smithing` | `boolean` | `true` | `true` / `false` | Grants socket floors to **Immersive Smithing** items carrying a Maker's Mark that are not Faulty. |
| `tanning` | `boolean` | `true` | `true` / `false` | Grants socket floors to **Immersive Tanning** leatherwork stitched by a player at the bench. |
| `jewelry` | `boolean` | `true` | `true` / `false` | Grants socket floors to **Immersive Jewelry** pieces carrying a jeweler's `maker` name (requires enabled jewelry categories and remains bounded by `jewelry.maxSockets`). |

### `[smithing]`

Controls the Immersive Smithing forge integration.

| Key | Type | Default | Description |
|---|---|---|---|
| `refuseSocketedMelting` | `boolean` | `true` | When `true`, Immersive Smithing's Smith's Forge refuses to melt equipment that currently holds socketed gems until they are removed with a **Sigil of Withdrawal**. |

### `[tanning]`

Controls the Immersive Tanning salvage integration.

| Key | Type | Default | Description |
|---|---|---|---|
| `bindingLeatherSalvage` | `boolean` | `true` | When `true`, Apotheosis salvaging recipes that output `minecraft:leather` are rewritten on server start and `/reload` to output `immersive_tanning:binding_leather` with the same count range. |

### `[jewelry]`

Budgets Apotheosis affixes and socketed gems across five worn jewelry slots.

| Key | Type | Default | Range / Format | Description |
|---|---|---|---|---|
| `enabled` | `boolean` | `true` | `true` / `false` | Master switch for all four jewelry `LootCategory` predicates. When `false`, jewelry cannot roll affixes, hold sockets, or apply worn Apotheosis bonuses. |
| `rings` | `boolean` | `true` | `true` / `false` | Enables `immersive_apotheosis:ring` (`immersive_jewelry:ring`). |
| `amulets` | `boolean` | `true` | `true` / `false` | Enables `immersive_apotheosis:amulet` (`immersive_jewelry:amulet`). |
| `bracelets` | `boolean` | `true` | `true` / `false` | Enables `immersive_apotheosis:bracelet` (`immersive_jewelry:bracelet`). |
| `circlets` | `boolean` | `true` | `true` / `false` | Enables `immersive_apotheosis:circlet` (`immersive_jewelry:circlet`). |
| `maxRarity` | `String` | `"apotheosis:epic"` | Apotheosis `LootRarity` ID | Maximum effective rarity of affixes on worn jewelry (for example `"apotheosis:rare"`, `"apotheosis:epic"`, or `"apotheosis:mythic"`). Higher-rarity pieces evaluate at this rarity's value table when worn. |
| `affixValueMultiplier` | `double` | `0.5` | `0.0`–`2.0` | Multiplies attribute modifier amounts granted by active affixes on worn jewelry (`1.0` = full armor/weapon parity). |
| `gemValueMultiplier` | `double` | `0.5` | `0.0`–`2.0` | Multiplies attribute modifier amounts granted by gems socketed into worn jewelry (`1.0` = full armor/weapon parity). |
| `maxSockets` | `int` | `1` | `0`–`3` | Hard socket ceiling on enabled jewelry items (`EventPriority.LOWEST`), capping rolled sockets, Sigils of Socketing, and Masterwork socket floors alike. |
| `maxActiveAffixes` | `int` | `2` | `0`–`8` | Maximum affixes active while worn (stat affixes activate first, then alphabetically by ID; remaining affixes stay **Dormant** and appear in the tooltip). |

### `[stations]`

All keys below belong under `[stations]` unless otherwise indicated.

| Keys | Default | Effect |
|---|---|---|
| `reforging`, `salvaging`, `socketing`, `gemCutting`, `augmenting` | true | Enable hands-on routing. Disable for native routing. Recover existing stock first |
| `simpleReforging`, `sigils` | INHERIT | Follow reforging or socketing respectively. ON and OFF override independently |
| `creativeBypass`, `allowPermissionBypass` | false, true | Skip gestures for creative or authorized players. Recipe and payment checks still apply |
| `timingWindowMultiplier`, `sessionGraceSeconds` | 1.0, 5 | Global assistance (0.5–2.0) and grace for final input packets (1–30 seconds) |
| `allowFocus`, `allowToggleHold` | true | Permit assisted camera views and toggle controls |
| `maxReach`, `countInTicks` | 4.5, 40 | Reach in blocks (1–8) and preparation ticks (0–100) |
| `idleSeconds`, `ownerProtectionSeconds` | 30, 60 | Staging lease (5–300 seconds) and recovery protection (0–3600 seconds) |
| `allowOutputExtraction` | false | Allow automation to extract unlocked settled salvage outputs only |
| `salvageMinOutputs`, `shortSalvage` | 4, true | Below this summed maximum (0–64), use quick sever. Disable for full salvage at every size |
| `reforgeFrayedRetention`, `reforgeWeakRetention` | 0.75, 0.45 | Fractions of rolled affix levels retained (0–1). Weak cannot exceed Frayed |
| `reforgeFailureCost` | FULL | Bound reforges always pay the full cost. Legacy NONE and DUST_AND_LEVELS remain readable |
| `gemCuttingFailureCost` | BOTH | Spend DUST, MATERIALS, BOTH or NONE on failure. Keep both gems |
| `gemCuttingPerfectDustRefund` | 0.5 | Fraction (0–1) of actual dust spent to return on Perfect, rounded down |
| `socketingFailureDurability` | 0 | Failed setting wear (0–1000) |

### `[difficulty]`

`simpleReforging`, `reforging`, `salvaging`, `gemCutting`, `augmenting` and `socketing` each default to 1.0 (0.5–2.0). Higher values widen tolerances without increasing rewards or changing costs.

## Client settings

[Hands-On Vanilla compatibility](COMPATIBILITY.md#hands-on-vanilla-and-diegesis) activates automatically for supported pairs. No extra Immersive Apotheosis switch is needed. Keep Hands-On Vanilla's `smithing_table=true` to retain its ordinary smithing interaction. The server's `stations.socketing` and `stations.sigils` control the two types of immersive work. Recover any staged items after a rule change.

| Section | Keys and defaults | Use |
|---|---|---|
| view | camera = WORLD, transitionTicks = 8 | SHOULDER and CINEMATIC are optional. Transition range 0–20 ticks |
| view | reducedMotion = false, highContrast = false, colorIndependent = true | Stay in WORLD with less motion, improve contrast, or supplement color with shapes |
| view | narrate = false, compact = false, showHints = true, showCosts = true, chatVerdict = true | Narration needs a working system narrator. Compact hides secondary guidance. Bind prices and destructive warnings stay visible |
| view | hudScale = 1.0, particles = 1.0, toolVolume = 0.7 | HUD scale 0.6–1.5. Particles and local tools 0–1. Zero disables the respective effect |
| view | discovery = AUTO | HUD or JADE selects a discovery surface. AUTO avoids repeating station hints with Jade |
| controls | toggleHold = false, swapButtons = false | Tap again to release or exchange primary and secondary |
| controls | wheelSelection = true, keyboardCursor = true, sensitivity = 1.0 | Modifier-wheel selection, keyboard positioning and focus sensitivity (0.25–3) |

## Example modpack presets

### Forgiving server

```toml
[stations]
allowToggleHold = true
timingWindowMultiplier = 1.25
gemCuttingFailureCost = "DUST"
```

### Uncapped / high-power jewelry preset

Allows Masterwork jewelry to keep its `2`-socket floor, unlocks Mythic worn affix scaling, and raises active affixes to `3`:

```toml
[jewelry]
	maxRarity = "apotheosis:mythic"
	affixValueMultiplier = 0.75
	gemValueMultiplier = 0.75
	maxSockets = 2
	maxActiveAffixes = 3
```
