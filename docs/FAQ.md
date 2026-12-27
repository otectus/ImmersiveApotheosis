# FAQ & Troubleshooting

## Hands-on controls

**How do I start or cancel?** Use the top marks, select an offer and use the seal. Cancel for free during preparation with Escape or Exit. Confirm only when ready. In paid work, press Escape or Exit twice within 40 ticks to abandon. Check the [workstation guide](WORKSTATIONS.md) before binding.

**Why did the blade stop?** Release primary while still centered when the arrow changes. With toggle-hold, tap again. A short sever cannot finish by holding forever.

**Can I save embedded gems?** Return the equipment at the front rim before binding salvage. Withdraw the gems at a Smithing Table. Salvaging destroys them.

**Why did my interrupted ritual still change the item?** Upgrade spends two Enhancement sigils and reroll spends one at binding. Collect the paid result. A failed bound reforge instead returns the original item with its price spent.

**Where is normal smithing?** Use the idle table without staging a sigil or gem. Try a side or the rear strip. Clear staged items first.

**Why does another screen open when I place a gem?** Aim at the right addition mark on the top face. Check that hands-on socketing is enabled. If another screen opens, check the [supported Hands-On Vanilla pairs and fallback](COMPATIBILITY.md#runecraft-rpg-and-graphics-options). Inspect the mark before supplying another gem.

**How do I reduce effects?** Keep WORLD view, use reduced motion and set tool volume and particles to zero. Rebind controls in Options. Arrows position the tool, Control slows it and Home recenters it.

## Master craftsmanship & bridges

**Why didn't chest loot or villager-traded armor get socket floors?**
Socket floors apply strictly to **player-made** Fine and Masterwork work:
- **Immersive Smithing:** Must have a player Maker's Mark and must not be Faulty.
- **Immersive Tanning:** Must have been stitched by a player at the tanning bench (`ImmersiveTanningAPI.playerMade`; villager-made leather armor with a villager name does not qualify).
- **Immersive Jewelry:** Must carry a jeweler's `maker` name.

**Why did my Masterwork jewelry piece only get 1 socket instead of 2?**
`jewelry.maxSockets` defaults to `1` (`EventPriority.LOWEST`) to keep five worn jewelry slots balanced alongside armor and weapons. Set `jewelry.maxSockets = 2` (up to `3`) in `immersive_apotheosis-server.toml` if you want Masterwork jewelry to keep `2` sockets.

**The Smith's Forge refuses to melt my weapon or armor!**
When `smithing.refuseSocketedMelting = true` (default), the Smith's Forge blocks melting items that currently contain **socketed gems** so you do not destroy them by accident. Extract the gems first at a Smithing Table using Apotheosis's **Sigil of Withdrawal**, then melt the item normally.

**Why did salvaging horse armor produce Binding Leather instead of vanilla Leather?**
With **Immersive Tanning** installed and `tanning.bindingLeatherSalvage = true` (default), every Apotheosis salvaging recipe outputting `minecraft:leather` (including all four vanilla horse armor salvaging recipes) is rewritten to output `immersive_tanning:binding_leather` at the same `[min, max]` count range. Run `/reload` after changing `bindingLeatherSalvage` on a running server.

---

## Immersive Jewelry & Apotheosis

**Why does my jewelry tooltip say *"Dormant: <Affix>"* or *"Counts as Epic when worn"*?**
By default (`jewelry.maxActiveAffixes = 2` and `jewelry.maxRarity = "apotheosis:epic"`), only two affixes activate while worn (stat affixes prioritized ahead of potion/ability affixes) and worn affix values cap at Epic. Extra affixes remain saved on the item—raising the server config limits wakes them up immediately.

**Do gems from other mods or custom datapacks work in Immersive Jewelry?**
Yes. Every registered gem without an explicit jewelry bonus automatically borrows a melee (Ring), ranged (Bracelet), body-armor (Amulet), or helmet (Circlet) bonus—or its first transferable attribute, damage-reduction, or potion bonus—on every datapack reload and client sync.

**Do curio trigger affixes fire twice when ApothicCurios is installed?**
No. Immersive Apotheosis filters `immersive_jewelry` items out of ApothicCurios's hook loop via `ApothicCuriosMixin`, backed by a bytecode-verified fail-safe in `ApothicCuriosExclusion`. Run `/immersiveapotheosis report` to verify `ApothicCurios exclusion: applied`.

---

## Multiplayer & servers

**Can a client connect without Immersive Apotheosis installed (or with a different version)?**
No. Both client and server must run Immersive Apotheosis with matching network protocol **`3.3`** (`ModNetwork.VERSION = "3.3"`), because the client renders and predicts the exact deterministic simulation that the server judges.

**Where are the config files?**
Local settings live in `config/immersive_apotheosis-client.toml`.
Immersive Apotheosis uses a Forge `SERVER` config stored per world at `<world>/serverconfig/immersive_apotheosis-server.toml` and synced automatically to clients. To set global defaults for all newly created worlds in a modpack, copy your edited file to `<instance>/defaultconfigs/immersive_apotheosis-server.toml`.

---

## Reporting a bug

Include these three items when opening an issue so problems can be reproduced quickly:

1. Full output of `/immersiveapotheosis report` from in-game chat or the server console (requires OP level `2`).
2. Exact versions of Minecraft (`1.20.1`), Forge, Apotheosis, and Immersive Apotheosis (`1.2.0`), plus any installed Immersive sister mods, Curios, or ApothicCurios versions.
3. `logs/latest.log` (from both client and server if testing multiplayer).
