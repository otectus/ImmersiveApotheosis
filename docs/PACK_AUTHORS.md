# Pack Author Guide

Immersive Apotheosis ships all jewelry affixes and item tags as standard Forge 1.20.1 datapack JSON (`pack_format` `15`, plural resource folders) and exposes a clean Java/IMC API for progression and accessibility mods.

## Distributing the 1.2.0 build

Declare [Apotheosis](https://www.curseforge.com/minecraft/mc-mods/apotheosis) (project 313970) as a **required dependency** on the Forge 1.20.1 file. Select Apotheosis 7.4.8. Its required libraries are Placebo 8.6.2+ and Apothic Attributes 1.3.5+. A project relation alone does not constrain versions. Match [the installation table](GETTING_STARTED.md#requirements) on both ends. The other Immersive mods, Hands-On Vanilla, Diegesis, Patchouli, JEI and Jade remain optional.

For [supported Hands-On Vanilla pairs](COMPATIBILITY.md#runecraft-rpg-and-graphics-options), keep the client's smithing option enabled. No Runecraft Core patch or configuration migration is required. Test a normal trim and an addition on the right mark after changing either client mod. Check custom recipes against the actual first matching smithing recipe.

## Datapack customization paths

| Feature | Datapack path | Behaviour | Reload |
|---|---|---|---|
| Built-in jewelry affixes | `data/immersive_apotheosis/affixes/jewelry/<form>/<id>.json` | Override any of the 50 built-in jewelry affixes by placing a file at the same path | `/reload` |
| Additional jewelry affixes | `data/<namespace>/affixes/<path>.json` | Add new Apotheosis affix JSON files targeting `"immersive_apotheosis:ring"`, `"amulet"`, `"bracelet"`, or `"circlet"` | `/reload` |
| Explicit jewelry gem bonuses | `data/<namespace>/gems/<path>.json` | Include `"immersive_apotheosis:ring"` (etc.) in a bonus's `gem_class.types` to supersede automatic gem bonus borrowing | `/reload` |
| Polishing dusts item tag | `data/immersive_jewelry/tags/items/polishing_dusts.json` | Standard 1.20.1 plural `tags/items` JSON (`"replace": false` merges entries) | `/reload` |
| Salvaging recipes | `data/<namespace>/recipes/salvaging/*.json` | Any `apotheosis:salvaging` recipe outputting `minecraft:leather` is automatically rewritten to `immersive_tanning:binding_leather` while Immersive Tanning is active and `tanning.bindingLeatherSalvage = true` | `/reload` |

> [!TIP]
> The four jewelry `LootCategory` entries (`immersive_apotheosis:ring`, `immersive_apotheosis:amulet`, `immersive_apotheosis:bracelet`, `immersive_apotheosis:circlet`) are always registered during `FMLCommonSetupEvent`—even when Immersive Jewelry is not installed—so datapacks referencing those categories never fail with missing-category errors in modular packs.

---

## Adding or overriding jewelry affixes

Place custom affix files under `data/<yourpack>/affixes/<path>.json` (or override a built-in affix under `data/immersive_apotheosis/affixes/jewelry/<form>/<id>.json`). Ensure every enabled jewelry form retains at least **three** stat (`apotheosis:attribute`) affixes at every rarity (`common` through `ancient`) without optional mod conditions so Apotheosis's rarity roller can always populate affix slots.

### Example 1: Stat attribute affix on rings

```json
{
  "type": "apotheosis:attribute",
  "attribute": "attributeslib:crit_chance",
  "operation": "ADDITION",
  "values": {
    "common": { "min": 0.05, "steps": 5, "step": 0.01 },
    "uncommon": { "min": 0.08, "steps": 6, "step": 0.01 },
    "rare": { "min": 0.10, "steps": 8, "step": 0.01 },
    "epic": { "min": 0.15, "steps": 10, "step": 0.01 },
    "mythic": { "min": 0.20, "steps": 10, "step": 0.01 },
    "ancient": { "min": 0.25, "steps": 12, "step": 0.01 }
  },
  "types": [
    "immersive_apotheosis:ring"
  ]
}
```

Remember to add matching prefix and suffix translations (`"affix.<namespace>:<path>"` and `"affix.<namespace>:<path>.suffix"`) in your resource pack's `assets/<namespace>/lang/en_us.json`.

### Example 2: Mod-conditional affix on circlets

Use Forge's `forge:mod_loaded` condition whenever an affix references attributes or mob effects from an optional mod:

```json
{
  "conditions": [
    {
      "type": "forge:mod_loaded",
      "modid": "irons_spellbooks"
    }
  ],
  "type": "apotheosis:attribute",
  "attribute": "irons_spellbooks:spell_power",
  "operation": "MULTIPLY_BASE",
  "values": {
    "common": { "min": 0.05, "steps": 5, "step": 0.01 },
    "uncommon": { "min": 0.06, "steps": 5, "step": 0.01 },
    "rare": { "min": 0.08, "steps": 5, "step": 0.01 },
    "epic": { "min": 0.10, "steps": 6, "step": 0.01 },
    "mythic": { "min": 0.12, "steps": 8, "step": 0.01 },
    "ancient": { "min": 0.15, "steps": 10, "step": 0.01 }
  },
  "types": [
    "immersive_apotheosis:circlet"
  ]
}
```

### Example 3: Damage reduction or potion trigger affix on amulets

Worn jewelry dispatches five Immersive Jewelry hooks (`OUTGOING_DAMAGE`, `INCOMING_DAMAGE`, `DAMAGE_TAKEN`, `BLOCK_BREAK`, and `PROJECTILE_FIRED` for `AbstractArrow`). That means:
- `apotheosis:damage_reduction` affixes work for any Apotheosis `damage_type` (`MAGIC`, `FIRE`, `EXPLOSION`, `FALL`, `PHYSICAL`, etc.).
- `apotheosis:mob_effect` affixes work for `ATTACK_SELF`, `ATTACK_TARGET`, `HURT_SELF`, `HURT_ATTACKER`, `BREAK_SELF`, `ARROW_SELF`, and `ARROW_TARGET`. (Shield-only targets `BLOCK_SELF` and `BLOCK_ATTACKER` do not fire on jewelry.)

```json
{
  "type": "apotheosis:damage_reduction",
  "damage_type": "MAGIC",
  "values": {
    "rare": { "min": 0.05, "steps": 5, "step": 0.01 },
    "epic": { "min": 0.05, "steps": 5, "step": 0.01 },
    "mythic": { "min": 0.05, "steps": 10, "step": 0.01 },
    "ancient": { "min": 0.15, "steps": 5, "step": 0.01 }
  },
  "types": [
    "immersive_apotheosis:amulet"
  ]
}
```

---

## Customizing gem bonuses for jewelry

By default, `JewelryGemBonuses` registers a `GemRegistry` reload callback that automatically lends every gem without an explicit jewelry bonus one of its transferable bonuses (`AttributeBonus`, `MultiAttrBonus`, `DamageReductionBonus`, or `PotionBonus`).

To give a gem a **dedicated** bonus for one or more jewelry forms instead of borrowing one, list the jewelry category IDs inside `gem_class.types` in `data/<namespace>/gems/<gem>.json`:

```json
{
  "variant": "example_ruby",
  "weight": 10,
  "quality": 0,
  "dimensions": [],
  "bonuses": [
    {
      "type": "apotheosis:attribute",
      "gem_class": {
        "key": "jewelry_ring",
        "types": [
          "immersive_apotheosis:ring"
        ]
      },
      "attribute": "minecraft:generic.attack_damage",
      "operation": "ADDITION",
      "values": {
        "common": 1.0,
        "uncommon": 1.5,
        "rare": 2.0,
        "epic": 3.0,
        "mythic": 4.0,
        "ancient": 5.0
      }
    }
  ]
}
```

Keep in mind that worn jewelry scales gem attribute modifiers by `jewelry.gemValueMultiplier` (default `0.5`).

---

## Polishing dust tag

Built-in `data/immersive_jewelry/tags/items/polishing_dusts.json`:

```json
{
  "replace": false,
  "values": [
    {
      "id": "apotheosis:gem_dust",
      "required": false
    }
  ]
}
```

Add extra dusts to `#immersive_jewelry:polishing_dusts` with `"replace": false`, or override with `"replace": true` if your pack restricts Polishing Compound recipes.

---

## Resource packs & UI styling

- Replace station models under `assets/immersive_apotheosis/models/station/`, their atlas sprites and direct sheets under `textures/station/` as indicated by the model references. Keep the tool pivots, the hollow die opening and the burnished support texture readable. Check light and dark materials and all facings after reload. Keep the physical contact unobstructed.

- **Localization:** All workbench titles, stage names, tool plaques, meter labels, chat verdicts, `/immersiveapotheosis report` lines, and jewelry affix names live in `assets/immersive_apotheosis/lang/en_us.json` and can be translated or customized via resource pack.

---

## Java and IMC API

Public package: `com.otectus.immersiveapotheosis.api`
- `ImmersiveApotheosisAPI`
  - `IMC_ASSIST_SOURCE = "assist_source"`
  - `MIN_ASSISTANCE = 0.5`, `MAX_ASSISTANCE = 2.0`
  - `registerAssistSource(IPerformanceAssistSource source)`
  - `unregisterAssistSource(IPerformanceAssistSource source)`
  - `assistSources()` / `assistance(ServerPlayer player, Station station)`
- `IPerformanceAssistSource` (`double windowMultiplier(ServerPlayer player, Station station)`)
- `Station` (`Station.REFORGING`, `Station.SALVAGING`, `Station.SOCKETING`, `Station.GEM_CUTTING`)

For all six hosts, implement `IStationAssistSource.windowMultiplier(ServerPlayer, ResourceLocation)` and use `registerStationAssistSource` or IMC `"station_assist_source"`. The key is the exact station kind. Augmenting uses this API exclusively. The four legacy families also accept legacy sources. Avoid registering the same assistance twice.

### Direct Java registration

Register during mod construction or `FMLCommonSetupEvent`:

```java
import com.otectus.immersiveapotheosis.api.ImmersiveApotheosisAPI;
import com.otectus.immersiveapotheosis.minigame.Station;
import net.minecraft.server.level.ServerPlayer;

public final class MySkillCompat {
    public static void init() {
        ImmersiveApotheosisAPI.registerAssistSource((ServerPlayer player, Station station) -> {
            // 1.0 = neutral; > 1.0 widens tolerances; < 1.0 narrows tolerances (clamped to 0.5..2.0)
            return station == Station.REFORGING ? 1.15 : 1.0;
        });
    }
}
```

### Forge InterModComms (IMC) registration

Send during `InterModEnqueueEvent` without needing a hard runtime link at startup:

```java
InterModComms.sendTo(
    "immersive_apotheosis",
    "assist_source",
    () -> (IPerformanceAssistSource) (player, station) -> 1.15
);
```

When a performance starts on the server thread, `stations.timingWindowMultiplier` is multiplied by `ImmersiveApotheosisAPI.assistance(player, station)`—where every source's answer is clamped to `0.5..2.0`, the product is clamped to `0.5..2.0` again, and any source throwing a `RuntimeException` or returning `NaN`/`Infinity` counts safely as `1.0`. The final window is transmitted to the client in `StartS2C` so client prediction and server adjudication stay bit-identical.

---

## World migration, updates, and uninstalling

Back up the save and test changes on a copy. Update clients and server together for protocol 3.3. Native hosts store station data and the Gem Cutting and Smithing Tables use the registered station block entity. Complete or recover jobs, empty trays and return inputs before changing policy or removing the mod. Inspect any quarantined state before proceeding. Do not assume a downgrade preserves station data.
