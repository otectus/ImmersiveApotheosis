# Getting Started

**Immersive Apotheosis 1.2.0** brings eleven hands-on workflows to six existing tables on Forge 1.20.1. Apotheosis supplies the recipes, rarity rules and costs.

## Requirements

For a minimal manual installation, put the four Forge JARs for Immersive Apotheosis, Apotheosis, Placebo and Apothic Attributes in the mods folder. Use the versions below and keep Apotheosis Adventure enabled. Patchouli is optional for these workflows. Update both ends together when upgrading from 1.1.1.

Install **Immersive Apotheosis** and its required dependencies on **both the client and the server**. Clients and servers negotiate network protocol **`3.3`** (`ModNetwork.VERSION = "3.3"`) and run identical deterministic simulations; mismatched versions or missing client/server jars are rejected during connection handshake.

| Mod | Version | Required | Side | Role |
|---|---|---|---|---|
| Minecraft | `1.20.1` (`[1.20.1,1.20.2)`) | Yes | Both | Base game |
| Minecraft Forge | `47+` (tested on `47.4.23`, Java 17) | Yes | Both | Mod loader |
| Apotheosis | `7.4.8` (`[7.4.8,7.4.9)`) | Yes | Both | Adventure module affixes, gems, reforging, salvaging, gem cutting |
| Placebo | `8.6.2+` (tested on `8.6.3`, required by Apotheosis) | Yes | Both | Networking and dynamic registry framework |
| Apothic Attributes | `1.3.5+` (tested on `1.3.7`, required by Apotheosis) | Yes | Both | Combat attributes and tooltip formatting |
| Immersive Smithing | `1.0+` | Optional | Both | Guaranteed socket floors for forged gear; Smith's Forge gem melt guard |
| Immersive Tanning | `1.0+` | Optional | Both | Guaranteed socket floors for bench leatherwork; Binding Leather salvaging |
| Immersive Jewelry | `1.0+` | Optional | Both | Ring, amulet, bracelet, and circlet categories, affixes, gems, and polishing dust |
| Curios | `5.14.1+1.20.1`+ | Optional | Both | Accessory equipment slots used by Immersive Jewelry |
| ApothicCurios | `1.0+` | Optional | Both | Coexists safely without doubling curio hook affixes |
| Iron's Spells 'n Spellbooks | 1.20.1 Forge | Optional | Both | Unlocks 4 spell-casting stat affixes on circlets |
| Immersive Enchanting | `1.0+` | Optional | Both | Handles its own Apotheosis enchanting-table integration alongside this mod |
| Hands-On Vanilla + Diegesis | [Supported pairs](COMPATIBILITY.md#runecraft-rpg-and-graphics-options) | Optional | Client | Keep ordinary hands-on smithing alongside sockets and sigils |
| Runic Skills | 1.20.1 Forge | Optional | Both | Optional actor context during smithing |

All six stations work standalone out of the box even when **none** of the optional companion mods are installed.

## Controls

Work directly on the table with your main hand. Place inputs on the top marks, select a job and review the price and risks. Use the seal, wait for readiness and confirm with a new Enter or attack. During the count-in, Escape or Exit (default Backspace) cancels for free. After binding, either control requires a second press within 40 ticks to abandon. Paid costs still apply.

Use primary (left mouse or R) and secondary (right mouse or G). Move with the mouse or arrows, fine-tune with Left Control and recenter with Home. Collect from the tray and return unused stock at the front rim. WORLD is the default camera. Customize station bindings under Controls and assistance in the client configuration.

## Your first 10 minutes

Try a single expendable, unsocketed salvage input. Read the yield range and cancel once during preparation. Reseal and confirm. For a quick sever, hold primary in the center until the prompt changes, then release inside. For a larger job, trace the seams and drag each piece outward. Use the tray to collect and check for spare inputs.

Next, try an eligible weapon, rarity material and Sigils of Rebirth on Simple Reforging. Inspect the three offers with brackets and Left Alt. Check both your required level and XP points. A confirmed reforge spends the full price even if interrupted. Read the [workstation guide](WORKSTATIONS.md) before committing.

## Next steps

- Master every station phase, meter bracket, timeout rule, and score formula in [Performed Stations](WORKSTATIONS.md).
- Explore craftsman socket floors and item bridges in [Craftsmanship & Bridges](CRAFTSMANSHIP_BRIDGES.md) and [Immersive Jewelry](JEWELRY.md).
- Customize tolerances, failure costs, and balance caps in [Configuration](CONFIGURATION.md).
