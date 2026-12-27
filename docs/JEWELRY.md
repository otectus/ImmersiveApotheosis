# Immersive Jewelry & Apotheosis

With **Immersive Jewelry** installed, **Rings**, **Amulets**, **Bracelets**, and **Circlets** join Apotheosis as full Adventure equipment categories. They can be reforged at Simple and full Reforging Tables, socketed with gems (and Sigils) at a Smithing Table, and salvaged at a Salvaging Table.

## Loot categories

Immersive Apotheosis registers four `LootCategory` entries during `FMLCommonSetupEvent` (before any affix or gem JSON loads):

- `immersive_apotheosis:ring` (matches `immersive_jewelry:ring`)
- `immersive_apotheosis:amulet` (matches `immersive_jewelry:amulet`)
- `immersive_apotheosis:bracelet` (matches `immersive_jewelry:bracelet`)
- `immersive_apotheosis:circlet` (matches `immersive_jewelry:circlet`)

Each category checks its config toggle live in [Configuration](CONFIGURATION.md#jewelry) (`jewelry.enabled` and `rings` / `amulets` / `bracelets` / `circlets`).

## Worn rules, balance caps, and tooltips

Equipping up to five affixed, socketed jewelry pieces on top of four armor pieces and held weapons would quickly overwhelm Apotheosis's combat curve at full gear values. By default, worn jewelry uses conservative balance defaults budgeted across five accessory slots:

| Rule | Config key & default | Behaviour |
|---|---|---|
| **Rarity cap** | `maxRarity = "apotheosis:epic"` | Mythic and Ancient jewelry can still be rolled and traded, but while worn its affixes evaluate at Epic values at most. |
| **Affix scaling** | `affixValueMultiplier = 0.5` | Scales all worn jewelry affix attribute modifiers (`1.0` = full gear parity). |
| **Gem scaling** | `gemValueMultiplier = 0.5` | Scales all attribute modifiers from gems socketed in worn jewelry (`1.0` = full gear parity). |
| **Socket cap** | `maxSockets = 1` | Caps total sockets on any jewelry piece (`0–3`), overriding Masterwork `2`-socket floors unless raised. |
| **Active affix limit** | `maxActiveAffixes = 2` | Only the top `N` affixes activate when worn (`0–8`); extra rolled affixes stay **Dormant**. |

### Active vs. dormant affixes

Because Immersive Jewelry pieces already gain unique abilities from their crafted metals and gemstones, `WornAffixes` sorts rolled affixes by Apotheosis `AffixType` ordinal first—activating **stat affixes** (`STAT` / `apotheosis:attribute`) ahead of **potion** (`POTION` / `apotheosis:mob_effect`) and **ability** (`ABILITY` / `apotheosis:damage_reduction`) affixes, with ties broken alphabetically by affix ID. Affixes beyond `jewelry.maxActiveAffixes` remain stored on the item as **Dormant** and wake up automatically if a pack raises `maxActiveAffixes`.

### Immersive Jewelry equipment rules

Worn affixes and socketed gems execute as a single contributed Immersive Jewelry effect (`immersive_apotheosis:apotheosis` via `IJewelryEffectContributor`), so Jewelry's native equipment rules govern them automatically:

- **Broken pieces are inert:** A broken jewelry piece grants neither Apotheosis attributes nor affix/gem trigger hooks until repaired.
- **Per-form slot caps apply:** Pieces equipped beyond Immersive Jewelry's allowed count for that form do not apply Apotheosis stats or triggers.
- **Prism isolation:** Contributed effects register with `1.0` prism weight isolation so Jewelry prism amplification does not multiply Apotheosis bonuses.

### Tooltips

Because Apotheosis `LootCategory` requires a vanilla `EquipmentSlot` key (`EquipmentSlot.LEGS` by accessory convention), `JewelryRules` clears the unused legs-slot modifier listing (`When on Legs`) and `JewelryAffixTooltip` renders an accurate **When worn (Apotheosis):** section directly from the live `WornAffixes` resolution:

- Exact post-cap, post-multiplier attribute values granted by active stat affixes and socketed gems.
- `Counts as <Rarity> when worn` whenever the piece's rolled rarity exceeds `jewelry.maxRarity`.
- `Dormant: <Affix Name>` in dark gray for every affix beyond `jewelry.maxActiveAffixes`.

---

## How gems fit jewelry

Gems do not need special jewelry-only JSON rewrites. After every gem datapack reload on the server and registry sync on the client, `JewelryGemBonuses` inspects every registered gem (from Apotheosis, third-party addons, or custom datapacks) and borrows one of its existing transferable bonuses for any jewelry form it does not already target explicitly:

| Jewelry form | Preferred `gem_class` key search order |
|---|---|
| **Ring** | `light_weapon` → `sword` → `melee` → `heavy_weapon` → `weapon` |
| **Bracelet** | `ranged` → `bow` → `crossbow` → `light_weapon` → `weapon` |
| **Amulet** | `core_armor` → `chestplate` → `armor` → `shield` |
| **Circlet** | `helmet` → `armor` → `core_armor` |

If none of the preferred `gem_class` keys appear on a gem, it falls back to that gem's first transferable bonus.

- **Transferable bonus types:** `AttributeBonus`, `MultiAttrBonus`, `DamageReductionBonus`, and `PotionBonus` (mob effects on attack, hurt, block break, or arrow impact).
- **Non-transferable bonus types:** Special one-off gem bonuses, durability bonuses, and enchantment-level bonuses never transfer (jewelry does not use vanilla durability, enchantments, or special armor/shield triggers).
- **Explicit datapack priority:** If a gem JSON explicitly lists `immersive_apotheosis:ring` (or `amulet`, `bracelet`, `circlet`) in a bonus's `gem_class.types`, that dedicated bonus is preserved untouched.

---

## Built-in affix pools by jewelry form (`50` affixes)

Each jewelry form rolls from its own themed pool generated from Apotheosis's value tables (with at least five stat affixes valid from `Common` upward on every form so rarity rolling always succeeds).

### Rings — Offense (`11` affixes)

| Affix | Type | Effect | Rarities |
|---|---|---|---|
| **Intricate** / *of Critical Thinking* | Stat | Critical Strike Chance (`attributeslib:crit_chance`) | Common–Ancient |
| **Lacerating** / *of Surgical Precision* | Stat | Critical Damage (`attributeslib:crit_damage`) | Common–Ancient |
| **Vampiric** / *of Bloodletting* | Stat | Life Steal (`attributeslib:life_steal`) | Common–Ancient |
| **Piercing** / *of the Sunderer* | Stat | Armor Pierce (`attributeslib:armor_pierce`) | Common–Ancient |
| **Experienced** / *of the Scholar* | Stat | Experience Gained (`attributeslib:experience_gained`) | Common–Ancient |
| **Fortunate** / *of the Four-Leaf Clover* | Stat | Luck (`minecraft:generic.luck`) | Rare–Ancient |
| **Spellbreaking** / *of the Petricite Golem* | Stat | Protection Pierce (`attributeslib:prot_pierce`) | Rare–Ancient |
| **Caustic** / *of the Slayer* (`bloodletting`) | Ability | Inflicts Bleeding (`attributeslib:bleeding`) on `ATTACK_TARGET` | Rare–Ancient |
| **Elusive** / *of Evasion* | Ability | Grants Speed (`minecraft:speed`) to `ATTACK_SELF` | Rare–Ancient |
| **Weakening** / *of Weakness* | Ability | Inflicts Weakness (`minecraft:weakness`) on `ATTACK_TARGET` | Rare–Ancient |
| **Sophisticated** / *of the Ancient Library* | Ability | Grants Ancient Knowledge (`attributeslib:knowledge`) to `ATTACK_SELF` | Epic–Ancient |

### Amulets — Defense (`13` affixes)

| Affix | Type | Effect | Rarities |
|---|---|---|---|
| **Blessed** / *of Health* | Stat | Max Health (`minecraft:generic.max_health`) | Common–Ancient |
| **Ironforged** / *of Iron* | Stat | Armor (`minecraft:generic.armor`) | Common–Ancient |
| **Berserking** / *of the Berserker* | Stat | Overheal (`attributeslib:overheal`) | Common–Ancient |
| **Windswept** / *of the Current* | Stat | Movement Speed (`minecraft:generic.movement_speed`) | Common–Ancient |
| **Experienced** / *of the Scholar* | Stat | Experience Gained (`attributeslib:experience_gained`) | Common–Ancient |
| **Stalwart** / *of Stubbornness* | Stat | Knockback Resistance (`minecraft:generic.knockback_resistance`) | Uncommon–Ancient |
| **Spiritual** / *of the Witch Doctor* | Stat | Healing Received (`attributeslib:healing_received`) | Rare–Ancient |
| **Steel Touched** / *of the Defender* | Stat | Armor Toughness (`minecraft:generic.armor_toughness`) | Rare–Ancient |
| **Bolstering** / *of Fortitude* | Ability | Grants Resistance (`minecraft:resistance`) to `HURT_SELF` | Rare–Ancient |
| **Runed** / *of the Spellwarden* | Ability | Magic Damage Reduction (`MAGIC`) | Rare–Ancient |
| **Dwarven** / *of the Volcano* | Ability | Fire Damage Reduction (`FIRE`) | Rare–Ancient |
| **Blast-Forged** / *of the Forge God* | Ability | Explosion Damage Reduction (`EXPLOSION`) | Rare–Ancient |
| **Revitalizing** / *of the Wellspring* | Ability | Grants Instant Health (`minecraft:instant_health`) to `HURT_SELF` | Epic–Ancient |

### Bracelets — Dexterity (`11` affixes)

| Affix | Type | Effect | Rarities |
|---|---|---|---|
| **Agile** / *of Dexterity* | Stat | Bow Draw Speed (`attributeslib:draw_speed`) | Common–Ancient |
| **Elven** / *of the First Archer* | Stat | Arrow Damage (`attributeslib:arrow_damage`) | Common–Ancient |
| **Streamlined** / *of the Sniper* | Stat | Arrow Velocity (`attributeslib:arrow_velocity`) | Common–Ancient |
| **Graceful** / *of the Duelist* | Stat | Attack Speed (`minecraft:generic.attack_speed`) | Common–Ancient |
| **Destructive** / *of Quarrying* | Stat | Mining Speed (`attributeslib:mining_speed`) | Common–Ancient |
| **Lengthy** / *of Grasping* | Stat | Block Reach (`forge:block_reach`) | Common–Ancient |
| **Elusive** / *of Evasion* | Ability | Grants Speed (`minecraft:speed`) to `ATTACK_SELF` | Rare–Ancient |
| **Nimble** / *of the Fox* | Ability | Grants Speed (`minecraft:speed`) to `HURT_SELF` | Rare–Ancient |
| **Spelunker's** / *of Cave Exploration* | Ability | Grants Speed (`minecraft:speed`) to `BREAK_SELF` | Rare–Ancient |
| **Swift** / *of Smashing* | Ability | Grants Haste (`minecraft:haste`) to `BREAK_SELF` | Rare–Ancient |
| **Feathery** / *of the Eagle* | Ability | Fall Damage Reduction (`FALL`) | Rare–Ancient |

### Circlets — Mind (`11` base + `4` Iron's Spellbooks)

| Affix | Type | Effect | Rarities |
|---|---|---|---|
| **Experienced** / *of the Scholar* | Stat | Experience Gained (`attributeslib:experience_gained`) | Common–Ancient |
| **Lengthy** / *of Grasping* | Stat | Block Reach (`forge:block_reach`) | Common–Ancient |
| **Elongated** / *of Distant Battles* | Stat | Entity Reach (`forge:entity_reach`) | Common–Ancient |
| **Blessed** / *of Health* | Stat | Max Health (`minecraft:generic.max_health`) | Common–Ancient |
| **Destructive** / *of Quarrying* | Stat | Mining Speed (`attributeslib:mining_speed`) | Common–Ancient |
| **Lucky** / *of the Serendipitous* | Stat | Luck (`minecraft:generic.luck`) | Rare–Ancient |
| **Spiritual** / *of the Witch Doctor* | Stat | Healing Received (`attributeslib:healing_received`) | Rare–Ancient |
| **Runed** / *of the Spellwarden* | Ability | Magic Damage Reduction (`MAGIC`) | Rare–Ancient |
| **Swift** / *of Smashing* | Ability | Grants Haste (`minecraft:haste`) to `BREAK_SELF` | Rare–Ancient |
| **Blinding** / *of Darkness* | Ability | Inflicts Blindness (`minecraft:blindness`) on `HURT_ATTACKER` | Rare–Ancient |
| **Sophisticated** / *of the Ancient Library* | Ability | Grants Ancient Knowledge (`attributeslib:knowledge`) to `ATTACK_SELF` | Epic–Ancient |

When **Iron's Spells 'n Spellbooks** (`irons_spellbooks`) is installed, four additional stat affixes load onto circlets (`Common–Ancient`):

| Affix | Attribute & Operation | Unscaled roll range (Common min → Ancient max, before `maxRarity` & `affixValueMultiplier`) |
|---|---|---|
| **Arcane** / *of the Magus* | `irons_spellbooks:spell_power` (`MULTIPLY_BASE`) | `+5%` Common min (`+10%` max) up to `+25%` Ancient max |
| **Deep-Welled** / *of the Wellspring* | `irons_spellbooks:max_mana` (`ADDITION`) | `+25` Common min (`+50` max) up to `+150` Ancient max |
| **Replenishing** / *of Flowing Thought* | `irons_spellbooks:mana_regen` (`MULTIPLY_BASE`) | `+5%` Common min (`+10%` max) up to `+25%` Ancient max |
| **Quickened** / *of the Swift Tongue* | `irons_spellbooks:cooldown_reduction` (`MULTIPLY_BASE`) | `+2%` Common min (`+5%` max) up to `+14%` Ancient max |

## With ApothicCurios

If **ApothicCurios** is installed alongside Curios and Immersive Jewelry, Immersive Apotheosis automatically filters `immersive_jewelry` stacks out of ApothicCurios's hook-affix loop (with a bytecode-verified fail-safe) so trigger affixes never fire twice. See [Compatibility](COMPATIBILITY.md#apothiccurios) for details.
