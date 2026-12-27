# Pack Author Guide

Immersive Apotheosis ships all jewelry affixes and item tags as standard Minecraft 1.21.1 / NeoForge datapack JSON (`pack_format` `48`, singular resource folders `recipe/`, `tags/item/`, `structure/`) and exposes a clean Java/IMC API for progression and accessibility mods.

## Distributing the 1.2.0 build

Declare **Apotheosis** (`[8.9.0,9.0)`, tested on `8.9.1`), **Placebo** (`9.9.4+`), and **Apothic Attributes** (`2.10.0+`) as required dependencies on the NeoForge 1.21.1 file, along with Apotheosis's required companions (Apothic Spawners, Apothic Enchanting, Patchouli). Match [the installation table](GETTING_STARTED.md#requirements) on both ends. The other Immersive mods, Hands-On Vanilla, Diegesis, Runic Skills, Curios, Iron's Spells 'n Spellbooks, JEI, and Jade remain optional.

For [supported Hands-On Vanilla pairs](COMPATIBILITY.md#hands-on-vanilla-and-diegesis), keep the client's smithing option enabled. Test a normal trim and an addition on the right mark after changing either client mod. Check custom recipes against the actual first matching smithing recipe.

## Datapack customization paths

| Feature | Datapack path (1.21.1 singular) | Behaviour | Reload |
|---|---|---|---|
| Built-in jewelry affixes | `data/immersive_apotheosis/affixes/jewelry/<form>/<id>.json` | Override any of the 53 built-in jewelry affixes by placing a file at the same path | `/reload` |
| Additional jewelry affixes | `data/<namespace>/affixes/<path>.json` | Add new Apotheosis 8.x affix JSON files targeting `"immersive_apotheosis:ring"`, `"amulet"`, `"bracelet"`, or `"circlet"` | `/reload` |
| Explicit jewelry gem bonuses | `data/<namespace>/gems/<path>.json` | Include `"immersive_apotheosis:ring"` (etc.) in a bonus's `gem_class.types` to supersede automatic gem bonus borrowing | `/reload` |
| Polishing dusts item tag | `data/immersive_jewelry/tags/item/polishing_dusts.json` | Standard 1.21.1 singular `tags/item` JSON (`"replace": false` merges entries) | `/reload` |
| Salvaging recipes | `data/<namespace>/recipe/salvaging/**/*.json` | Any `apotheosis:salvaging` recipe outputting `minecraft:leather` is automatically rewritten to `immersive_tanning:binding_leather` while Immersive Tanning is active and `tanning.bindingLeatherSalvage = true` | `/reload` |
| Reforging & smithing recipes | `data/<namespace>/recipe/**/*.json` | Reforging overrides (`apotheosis:reforging`) and custom `apotheosis:add_sockets` recipes apply live on `/reload` | `/reload` |

> [!TIP]
> The four jewelry `LootCategory` entries (`immersive_apotheosis:ring`, `immersive_apotheosis:amulet`, `immersive_apotheosis:bracelet`, `immersive_apotheosis:circlet`) are always registered during registry setup—even when Immersive Jewelry is not installed—so datapacks referencing those categories never fail with missing-category errors in modular packs.

---

## Adding or overriding jewelry affixes

Place custom affix files under `data/<yourpack>/affixes/<path>.json` (or override a built-in affix under `data/immersive_apotheosis/affixes/jewelry/<form>/<id>.json`). Ensure every enabled jewelry form satisfies Apotheosis 8.x's loot rules across all five rarities (`apotheosis:common` through `apotheosis:mythic`) without optional mod conditions (at least 4 `stat`, 2 `basic_effect`, and 1 `ability` eligible at Mythic).

### Example 1: Stat attribute affix on rings (Apotheosis 8.x schema)

```json
{
  "type": "apotheosis:attribute",
  "attribute": "apothic_attributes:crit_chance",
  "categories": [
    "immersive_apotheosis:ring"
  ],
  "definition": {
    "affix_type": "stat",
    "exclusive_set": [],
    "weights": {
      "quality": 0.1,
      "weight": 25
    }
  },
  "operation": "add_value",
  "values": {
    "apotheosis:common": { "min": 0.05, "max": 0.10, "step": 0.01 },
    "apotheosis:uncommon": { "min": 0.08, "max": 0.14, "step": 0.01 },
    "apotheosis:rare": { "min": 0.10, "max": 0.18, "step": 0.01 },
    "apotheosis:epic": { "min": 0.15, "max": 0.25, "step": 0.01 },
    "apotheosis:mythic": { "min": 0.20, "max": 0.30, "step": 0.01 }
  }
}
```

Remember to add matching prefix and suffix translations (`"affix.<namespace>:<path>"` and `"affix.<namespace>:<path>.suffix"`) in your resource pack's `assets/<namespace>/lang/en_us.json`.

### Example 2: Mod-conditional affix on circlets

Use NeoForge's `"neoforge:conditions"` with `"neoforge:mod_loaded"` whenever an affix references attributes or mob effects from an optional mod:

```json
{
  "neoforge:conditions": [
    {
      "type": "neoforge:mod_loaded",
      "modid": "irons_spellbooks"
    }
  ],
  "type": "apotheosis:attribute",
  "attribute": "irons_spellbooks:spell_power",
  "categories": [
    "immersive_apotheosis:circlet"
  ],
  "definition": {
    "affix_type": "stat",
    "exclusive_set": [],
    "weights": {
      "quality": 0.1,
      "weight": 25
    }
  },
  "operation": "add_multiplied_base",
  "values": {
    "apotheosis:common": { "min": 0.05, "max": 0.10, "step": 0.01 },
    "apotheosis:uncommon": { "min": 0.06, "max": 0.11, "step": 0.01 },
    "apotheosis:rare": { "min": 0.08, "max": 0.13, "step": 0.01 },
    "apotheosis:epic": { "min": 0.10, "max": 0.16, "step": 0.01 },
    "apotheosis:mythic": { "min": 0.12, "max": 0.20, "step": 0.01 }
  }
}
```

### Example 3: Damage reduction or potion trigger affix on amulets

Worn jewelry dispatches five Immersive Jewelry hooks (`OUTGOING_DAMAGE`, `INCOMING_DAMAGE`, `DAMAGE_TAKEN`, `BLOCK_BREAK`, and `PROJECTILE_FIRED` for `AbstractArrow`). That means:
- `apotheosis:damage_reduction` affixes work for any Apotheosis `damage_type` (`MAGIC`, `FIRE`, `EXPLOSION`, `FALL`, `PHYSICAL`, etc.).
- `apotheosis:mob_effect` affixes (which use `"types"` instead of `"categories"`) work for `ATTACK_SELF`, `ATTACK_TARGET`, `HURT_SELF`, `HURT_ATTACKER`, `BREAK_SELF`, `ARROW_SELF`, and `ARROW_TARGET`.
- `apotheosis:executing` and `apotheosis:thunderstruck` ability affixes work cleanly with built-in outgoing-damage re-entrancy protection.

```json
{
  "type": "apotheosis:damage_reduction",
  "categories": [
    "immersive_apotheosis:amulet"
  ],
  "damage_type": "magic",
  "definition": {
    "affix_type": "ability",
    "exclusive_set": [],
    "weights": {
      "quality": 0.1,
      "weight": 25
    }
  },
  "values": {
    "apotheosis:rare": { "min": 0.05, "max": 0.10, "step": 0.01 },
    "apotheosis:epic": { "min": 0.05, "max": 0.10, "step": 0.01 },
    "apotheosis:mythic": { "min": 0.05, "max": 0.15, "step": 0.01 }
  }
}
```

---

## Customizing gem bonuses for jewelry

By default, `JewelryGemBonuses` registers a `GemRegistry` reload callback that automatically lends every gem without an explicit jewelry bonus one of its transferable bonuses (`AttributeBonus`, `MultiAttrBonus`, `DamageReductionBonus`, or `MobEffectBonus`).

To give a gem a **dedicated** bonus for one or more jewelry forms instead of borrowing one, list the jewelry category IDs inside `gem_class.types` in `data/<namespace>/gems/<gem>.json` using Apotheosis 8.x `Purity` keys (`cracked`, `chipped`, `flawed`, `normal`, `flawless`, `perfect`):

```json
{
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
      "operation": "add_value",
      "values": {
        "cracked": 0.5,
        "chipped": 1.0,
        "flawed": 1.5,
        "normal": 2.0,
        "flawless": 3.0,
        "perfect": 4.0
      }
    }
  ]
}
```

Keep in mind that worn jewelry scales gem attribute modifiers by `jewelry.gemValueMultiplier` (default `0.5`).

---

## Polishing dust tag

Built-in `data/immersive_jewelry/tags/item/polishing_dusts.json`:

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
  - `IMC_STATION_ASSIST_SOURCE = "station_assist_source"` (all six stations, including `immersive_apotheosis:augmenting`)
  - `IMC_ASSIST_SOURCE = "assist_source"` (legacy four-station source)
  - `MIN_ASSISTANCE = 0.5`, `MAX_ASSISTANCE = 2.0`
  - `registerStationAssistSource(IStationAssistSource source)` / `unregisterStationAssistSource(...)`
  - `registerAssistSource(IPerformanceAssistSource source)` / `unregisterAssistSource(...)`
  - `assistSources()` / `assistance(ServerPlayer player, ResourceLocation stationId)`
- `IStationAssistSource` (`double windowMultiplier(ServerPlayer player, ResourceLocation stationId)`)
- `IPerformanceAssistSource` (`double windowMultiplier(ServerPlayer player, Station station)`)

### Direct Java registration

Register during mod construction or `FMLCommonSetupEvent`:

```java
import com.otectus.immersiveapotheosis.api.ImmersiveApotheosisAPI;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public final class MySkillCompat {
    public static void init() {
        ImmersiveApotheosisAPI.registerStationAssistSource((ServerPlayer player, ResourceLocation stationId) -> {
            // 1.0 = neutral; > 1.0 widens tolerances; < 1.0 narrows tolerances (clamped to 0.5..2.0)
            return stationId.getPath().equals("reforging") ? 1.15 : 1.0;
        });
    }
}
```

### NeoForge InterModComms (IMC) registration

Send during `InterModEnqueueEvent` without needing a hard runtime link at startup:

```java
InterModComms.sendTo(
    "immersive_apotheosis",
    "station_assist_source",
    () -> (IStationAssistSource) (player, stationId) -> 1.15
);
```

When a performance starts on the server thread, `stations.timingWindowMultiplier` is multiplied by `ImmersiveApotheosisAPI.assistance(...)`—where every source's answer is clamped to `0.5..2.0`, the product is clamped to `0.5..2.0` again, and any source throwing a `RuntimeException` or returning `NaN`/`Infinity` counts safely as `1.0`. The final window is transmitted to the client in `StartS2C` so client prediction and server adjudication stay bit-identical.

---

## World migration, updates, and uninstalling

Back up the save and test changes on a copy. Update clients and server together for protocol `3.3`. Native hosts store station data in `BlockEntity#getPersistentData()` and the Gem Cutting and Smithing Tables use the registered station block entity. Complete or recover jobs, empty trays and return inputs before changing policy or removing the mod. Inspect any quarantined state before proceeding. Do not assume a downgrade preserves station data.
