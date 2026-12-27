# Immersive Jewelry & Apotheosis

With **Immersive Jewelry** installed, **Rings**, **Amulets**, **Bracelets**, and **Circlets** join Apotheosis as full Adventure equipment categories. They can be reforged at Simple and full Reforging Tables, socketed with gems (and Sigils) at a Smithing Table, and salvaged at a Salvaging Table.

## Loot categories

Immersive Apotheosis registers four `LootCategory` entries into Apotheosis's `LOOT_CATEGORY` registry via `DeferredRegister`:

- `immersive_apotheosis:ring` (matches `immersive_jewelry:ring`)
- `immersive_apotheosis:amulet` (matches `immersive_jewelry:amulet`)
- `immersive_apotheosis:bracelet` (matches `immersive_jewelry:bracelet`)
- `immersive_apotheosis:circlet` (matches `immersive_jewelry:circlet`)

Each category checks its config toggle live in [Configuration](CONFIGURATION.md#jewelry) (`jewelry.enabled` and `rings` / `amulets` / `bracelets` / `circlets`).

## Worn rules, balance caps, and tooltips

Equipping up to five affixed, socketed jewelry pieces on top of four armor pieces and held weapons would quickly overwhelm Apotheosis's combat curve at full gear values. By default, worn jewelry uses conservative balance defaults budgeted across five accessory slots:

| Rule | Config key & default | Behaviour |
|---|---|---|
| **Rarity cap** | `maxRarity = "apotheosis:epic"` | Mythic jewelry can still be rolled and traded, but while worn its affixes evaluate at Epic values at most. |
| **Affix scaling** | `affixValueMultiplier = 0.5` | Scales all worn jewelry affix attribute modifiers (`1.0` = full gear parity). |
| **Gem scaling** | `gemValueMultiplier = 0.5` | Scales all attribute modifiers from gems socketed in worn jewelry (`1.0` = full gear parity). |
| **Socket cap** | `maxSockets = 1` | Caps total sockets on any jewelry piece (`0–3`), overriding Masterwork `2`-socket floors unless raised. |
| **Active affix limit** | `maxActiveAffixes = 2` | Only the top `N` affixes activate when worn (`0–8`); extra rolled affixes stay **Dormant**. |

### Active vs. dormant affixes

Because Immersive Jewelry pieces already gain unique abilities from their crafted metals and gemstones, `WornAffixes` sorts rolled affixes by Apotheosis 8.x `AffixType` ordinal first—activating **stat affixes** (`stat` / `apotheosis:attribute`) ahead of **basic_effect** (`apotheosis:mob_effect` and minor `apotheosis:damage_reduction`) and **ability** (`apotheosis:executing`, `apotheosis:thunderstruck`, and major `apotheosis:damage_reduction`) affixes, with ties broken alphabetically by affix ID. Affixes beyond `jewelry.maxActiveAffixes` remain stored on the item as **Dormant** and wake up automatically if a pack raises `maxActiveAffixes`.

### Immersive Jewelry equipment rules

Worn affixes and socketed gems execute as a single contributed Immersive Jewelry effect (`immersive_apotheosis:apotheosis` via `IJewelryEffectContributor`), so Jewelry's native equipment rules govern them automatically:

- **Broken pieces are inert:** A broken jewelry piece grants neither Apotheosis attributes nor affix/gem trigger hooks until repaired.
- **Per-form slot caps apply:** Pieces equipped beyond Immersive Jewelry's allowed count for that form do not apply Apotheosis stats or triggers.
- **Prism isolation:** Contributed effects register with `1.0` prism weight isolation so Jewelry prism amplification does not multiply Apotheosis bonuses.
- **Re-entrancy protection:** Outgoing-damage triggers (`Executing`, `Thunderstruck`, or custom datapack affixes that deal secondary attack damage) are guarded against recursive re-entry.

### Tooltips

Because Apotheosis `LootCategory` requires an `EntitySlotGroup`, `JewelryModifierMixin` omits unused armor-slot modifiers on jewelry items and `JewelryAffixTooltip` renders an accurate **When worn (Apotheosis):** section directly from the live `WornAffixes` resolution:

- Exact post-cap, post-multiplier attribute values granted by active stat affixes and socketed gems.
- `Counts as <Rarity> when worn` whenever the piece's rolled rarity exceeds `jewelry.maxRarity`.
- `Dormant: <Affix Name>` in dark gray for every affix beyond `jewelry.maxActiveAffixes`.

---

## How gems fit jewelry

Gems do not need special jewelry-only JSON rewrites. After every gem datapack reload on the server and registry sync on the client, `JewelryGemBonuses` inspects every registered gem (from Apotheosis, third-party addons, or custom datapacks) and borrows one of its existing transferable bonuses for any jewelry form it does not already target explicitly:

| Jewelry form | Preferred `gem_class` key search order |
|---|---|
| **Ring** | `light_weapon` → `melee_weapon` → `sword` → `melee` → `heavy_weapon` → `weapon` |
| **Bracelet** | `ranged_weapon` → `ranged` → `bow` → `crossbow` → `light_weapon` → `weapon` |
| **Amulet** | `core_armor` → `chestplate` → `armor` → `shield` |
| **Circlet** | `helmet` → `armor` → `core_armor` |

If none of the preferred `gem_class` keys appear on a gem, it falls back to that gem's first transferable bonus.

- **Transferable bonus types:** `AttributeBonus`, `MultiAttrBonus`, `DamageReductionBonus`, and `MobEffectBonus` (mob effects on attack, hurt, block break, or arrow impact), preserving `Purity` (`Cracked–Perfect`) scaling natively.
- **Non-transferable bonus types:** Special one-off gem bonuses, durability bonuses, and enchantment-level bonuses never transfer (jewelry does not use vanilla durability, enchantments, or special armor/shield triggers).
- **Explicit datapack priority:** If a gem JSON explicitly lists `immersive_apotheosis:ring` (or `amulet`, `bracelet`, `circlet`) in a bonus's `gem_class.types`, that dedicated bonus is preserved untouched.

---

## Built-in affix pools by jewelry form (`53` affixes)

Each jewelry form rolls from its own themed pool generated directly from Apotheosis `8.9.1`'s value tables across all five rarities (`Common–Mythic`), covering `stat`, `basic_effect`, and `ability` pools so every rarity—including Mythic—rolls with zero loot-rule errors.

### Rings — Offense (`13` affixes)

| Affix | Pool (`affix_type`) | Effect |
|---|---|---|
| **Intricate** / *of Critical Thinking* | `stat` | Critical Strike Chance (`apothic_attributes:crit_chance`) |
| **Lacerating** / *of Surgical Precision* | `stat` | Critical Damage (`apothic_attributes:crit_damage`) |
| **Vampiric** / *of Bloodletting* | `stat` | Life Steal (`apothic_attributes:life_steal`) |
| **Piercing** / *of the Sunderer* | `stat` | Armor Pierce (`apothic_attributes:armor_pierce`) |
| **Experienced** / *of the Scholar* | `stat` | Experience Gained (`apothic_attributes:experience_gained`) |
| **Fortunate** / *of the Four-Leaf Clover* | `stat` | Luck (`minecraft:generic.luck`) |
| **Runebreaking** / *of the Petricite Golem* | `stat` | Protection Pierce (`apothic_attributes:prot_pierce`) |
| **Bloodletting** (`bloodletting`) | `basic_effect` | Inflicts Bleeding (`apothic_attributes:bleeding`) on `ATTACK_TARGET` |
| **Elusive** / *of Evasion* | `basic_effect` | Grants Speed (`minecraft:speed`) to `ATTACK_SELF` |
| **Weakening** / *of Weakness* | `basic_effect` | Inflicts Weakness (`minecraft:weakness`) on `ATTACK_TARGET` |
| **Sophisticated** / *of the Ancient Library* | `basic_effect` | Grants Ancient Knowledge (`apothic_attributes:knowledge`) to `ATTACK_SELF` |
| **Executing** | `ability` | Executes low-health targets (`apotheosis:executing`) |
| **Thunderstruck** | `ability` | Chain-lightning strike on attack (`apotheosis:thunderstruck`) |

### Amulets — Defense (`13` affixes)

| Affix | Pool (`affix_type`) | Effect |
|---|---|---|
| **Blessed** / *of Health* | `stat` | Max Health (`minecraft:generic.max_health`) |
| **Ironforged** / *of Iron* | `stat` | Armor (`minecraft:generic.armor`) |
| **Berserking** / *of the Berserker* | `stat` | Overheal (`apothic_attributes:overheal`) |
| **Windswept** / *of the Current* | `stat` | Movement Speed (`minecraft:generic.movement_speed`) |
| **Experienced** / *of the Scholar* | `stat` | Experience Gained (`apothic_attributes:experience_gained`) |
| **Stalwart** / *of Stubbornness* | `stat` | Knockback Resistance (`minecraft:generic.knockback_resistance`) |
| **Spiritual** / *of the Witch Doctor* | `stat` | Healing Received (`apothic_attributes:healing_received`) |
| **Steel Touched** / *of the Defender* | `stat` | Armor Toughness (`minecraft:generic.armor_toughness`) |
| **Bolstering** / *of Fortitude* | `basic_effect` | Grants Resistance (`minecraft:resistance`) to `HURT_SELF` |
| **Blast-Forged** / *of the Forge God* | `basic_effect` | Explosion Damage Reduction (`EXPLOSION`) |
| **Revitalizing** / *of the Wellspring* | `basic_effect` | Grants Instant Health (`minecraft:instant_health`) to `HURT_SELF` |
| **Runed** / *of the Spellwarden* | `ability` | Magic Damage Reduction (`MAGIC`) |
| **Blockading** | `ability` | Physical Damage Reduction (`PHYSICAL`) |

### Bracelets — Dexterity (`12` affixes)

| Affix | Pool (`affix_type`) | Effect |
|---|---|---|
| **Agile** / *of Dexterity* | `stat` | Bow Draw Speed (`apothic_attributes:draw_speed`) |
| **Elven** / *of the First Archer* | `stat` | Arrow Damage (`apothic_attributes:arrow_damage`) |
| **Streamlined** / *of the Sniper* | `stat` | Arrow Velocity (`apothic_attributes:arrow_velocity`) |
| **Graceful** / *of the Duelist* | `stat` | Attack Speed (`minecraft:generic.attack_speed`) |
| **Destructive** / *of Quarrying* | `stat` | Mining Speed (`apothic_attributes:mining_speed`) |
| **Lengthy** / *of Grasping* | `stat` | Block Interaction Range (`minecraft:player.block_interaction_range`) |
| **Elusive** / *of Evasion* | `basic_effect` | Grants Speed (`minecraft:speed`) to `ATTACK_SELF` |
| **Nimble** / *of the Fox* | `basic_effect` | Grants Speed (`minecraft:speed`) to `HURT_SELF` |
| **Spelunker's** / *of Cave Exploration* | `basic_effect` | Grants Speed (`minecraft:speed`) to `BREAK_SELF` |
| **Swift** / *of Smashing* | `basic_effect` | Grants Haste (`minecraft:haste`) to `BREAK_SELF` |
| **Feathery** / *of the Eagle* | `basic_effect` | Fall Damage Reduction (`FALL`) |
| **Thunderstruck** | `ability` | Chain-lightning strike on attack (`apotheosis:thunderstruck`) |

### Circlets — Mind (`11` base + `4` Iron's Spellbooks)

| Affix | Pool (`affix_type`) | Effect |
|---|---|---|
| **Experienced** / *of the Scholar* | `stat` | Experience Gained (`apothic_attributes:experience_gained`) |
| **Lengthy** / *of Grasping* | `stat` | Block Interaction Range (`minecraft:player.block_interaction_range`) |
| **Elongated** / *of Distant Battles* | `stat` | Entity Interaction Range (`minecraft:player.entity_interaction_range`) |
| **Blessed** / *of Health* | `stat` | Max Health (`minecraft:generic.max_health`) |
| **Destructive** / *of Quarrying* | `stat` | Mining Speed (`apothic_attributes:mining_speed`) |
| **Lucky** / *of the Serendipitous* | `stat` | Luck (`minecraft:generic.luck`) |
| **Spiritual** / *of the Witch Doctor* | `stat` | Healing Received (`apothic_attributes:healing_received`) |
| **Swift** / *of Smashing* | `basic_effect` | Grants Haste (`minecraft:haste`) to `BREAK_SELF` |
| **Blinding** / *of Darkness* | `basic_effect` | Inflicts Blindness (`minecraft:blindness`) on `HURT_ATTACKER` |
| **Sophisticated** / *of the Ancient Library* | `basic_effect` | Grants Ancient Knowledge (`apothic_attributes:knowledge`) to `ATTACK_SELF` |
| **Runed** / *of the Spellwarden* | `ability` | Magic Damage Reduction (`MAGIC`) |

When **Iron's Spells 'n Spellbooks** (`irons_spellbooks`) is installed, four additional stat affixes load onto circlets (`Common–Mythic`, gated by `"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "irons_spellbooks"}]`):

| Affix | Attribute & Operation | Unscaled roll range (Common min → Mythic max, before `maxRarity` & `affixValueMultiplier`) |
|---|---|---|
| **Arcane** / *of the Magus* | `irons_spellbooks:spell_power` (`add_multiplied_base`) | `+5%` Common min (`+10%` max) up to `+20%` Mythic max |
| **Deep-Welled** / *of the Wellspring* | `irons_spellbooks:max_mana` (`add_value`) | `+25` Common min (`+50` max) up to `+115` Mythic max |
| **Replenishing** / *of Flowing Thought* | `irons_spellbooks:mana_regen` (`add_multiplied_base`) | `+5%` Common min (`+10%` max) up to `+20%` Mythic max |
| **Quickened** / *of the Swift Tongue* | `irons_spellbooks:cooldown_reduction` (`add_multiplied_base`) | `+2%` Common min (`+5%` max) up to `+11%` Mythic max |

## ApothicCurios note

ApothicCurios has no Minecraft 1.21.1 release. The optional `@Pseudo` exclusion mixin (`ApothicCuriosMixin`) and bytecode fail-safe remain cleanly isolated and report `ApothicCurios exclusion: not installed` in `/immersiveapotheosis report`.
