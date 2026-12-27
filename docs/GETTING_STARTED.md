# Getting Started

**Immersive Apotheosis 1.2.0** brings eleven hands-on workflows to six existing tables on NeoForge 1.21.1. Apotheosis supplies the recipes, rarity rules, purity upgrades, and costs.

## Requirements

For a minimal manual installation, place Immersive Apotheosis alongside Apotheosis 8.9.1 and Apotheosis's required NeoForge 1.21.1 dependencies (Placebo, Apothic Attributes, Apothic Spawners, Apothic Enchanting, and Patchouli) in the `mods/` folder.

Install **Immersive Apotheosis** and its required dependencies on **both the client and the server**. Clients and servers negotiate network protocol **`3.3`** (`ModNetwork.VERSION = "3.3"`, NeoForge `CustomPacketPayload`) and run identical deterministic simulations; mismatched versions or missing client/server jars are rejected during connection handshake.

| Mod | Version | Required | Side | Role |
|---|---|---|---|---|
| Minecraft | `1.21.1` (`[1.21.1,1.21.2)`) | Yes | Both | Base game |
| NeoForge | `21.1.235+` (tested on `21.1.268`, Java 21) | Yes | Both | Mod loader |
| Apotheosis | `8.9.0+` (tested on `8.9.1`, `[8.9.0,9.0)`) | Yes | Both | Affixes, gems (`Purity`), reforging, salvaging, gem cutting, augmenting |
| Placebo | `9.9.4+` (required by Apotheosis) | Yes | Both | Dynamic registry and networking framework |
| Apothic Attributes | `2.10.0+` (required by Apotheosis) | Yes | Both | Combat attributes and tooltip formatting |
| Apothic Spawners / Enchanting / Patchouli | Required by Apotheosis 8.9.1 | Yes | Both | Upstream Apotheosis companion modules |
| Immersive Smithing | `1.3.6+` | Optional | Both | Guaranteed socket floors for forged gear; Smith's Forge gem melt guard |
| Immersive Tanning | `1.4.2+` | Optional | Both | Guaranteed socket floors for bench leatherwork; Binding Leather salvaging |
| Immersive Jewelry | `1.4.1+` | Optional | Both | Ring, amulet, bracelet, and circlet categories, 53 affixes, gems, and polishing dust |
| Curios | `9.5.1+1.21.1`+ | Optional | Both | Accessory equipment slots used by Immersive Jewelry |
| Iron's Spells 'n Spellbooks | `3.16.5+` | Optional | Both | Unlocks 4 spell-casting stat affixes on circlets (`neoforge:mod_loaded`) |
| Immersive Enchantment | `1.3.0+` | Optional | Both | Handles its own enchanting-table integration alongside this mod |
| Hands-On Vanilla + Diegesis | `1.6.2` + `1.0.0-beta.34` | Optional | Client | Keep ordinary hands-on smithing alongside sockets and sigils |
| Runic Skills | `2.5.4+` (NeoForge `21.1.265+`, JEI `19.64.0.455+`) | Optional | Both | Optional actor context during smithing and skill-title placement |
| JEI / Jade | `19.64.0.455+` / `15.11.0+` | Optional | Client (server-safe) | Station guide pages (JEI) and discovery prompts (Jade) |

All six stations work standalone out of the box even when **none** of the optional companion mods are installed.

## Controls

Work directly on the table with your main hand. Place inputs on the top marks, select a job and review the price and risks. Use the seal, wait for readiness and confirm with a new Enter or attack. During the count-in, Escape or Exit (default Backspace) cancels for free. After binding, either control requires a second press within 40 ticks to abandon. Paid costs still apply.

Use primary (left mouse or R) and secondary (right mouse or G). Move with the mouse or arrows, fine-tune with Left Control and recenter with Home. Collect from the tray and return unused stock at the front rim. WORLD is the default camera. Customize station bindings under Controls and assistance in the client configuration.

## Your first 10 minutes

Try a single expendable, unsocketed salvage input. Read the yield range and cancel once during preparation. Reseal and confirm. For a quick sever, hold primary in the center until the prompt changes, then release inside. For a larger job, trace the seams and drag each piece outward. Use the tray to collect and check for spare inputs.

Next, try an eligible weapon, rarity material (`Mysterious Scrap Metal`, `Timeworn Fabric`, `Luminous Crystal Shard`, etc.) and Sigils of Rebirth on Simple Reforging. Inspect the three offers with brackets and Left Alt. Check both your required level and XP points. A confirmed reforge spends the full price even if interrupted. Read the [workstation guide](WORKSTATIONS.md) before committing.

## Next steps

- Master every station phase, meter bracket, timeout rule, and score formula in [Performed Stations](WORKSTATIONS.md).
- Explore craftsman socket floors and item bridges in [Craftsmanship & Bridges](CRAFTSMANSHIP_BRIDGES.md) and [Immersive Jewelry](JEWELRY.md).
- Customize tolerances, failure costs, and balance caps in [Configuration](CONFIGURATION.md).
