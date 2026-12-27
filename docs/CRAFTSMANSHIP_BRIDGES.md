# Craftsmanship & Sister-Mod Bridges

When **Immersive Smithing**, **Immersive Tanning**, or **Immersive Jewelry** are installed alongside Apotheosis, Immersive Apotheosis automatically activates dedicated integration bridges connecting player craftsmanship to Apotheosis's sockets, salvage outputs, and gem dust. Every bridge isolates its sister-mod classes behind a `ModList` check and activates only when that mod is present.

## Master craftsmanship socket floors

Player-crafted high-quality equipment always leaves room for gems through guaranteed **socket floors**:

| Craft grade | Default socket floor | Qualifying sources |
|---|---|---|
| **Fine** | `1` socket (`sockets.fineFloor`) | Smithing *Fine*, Tanning *Fine*, Jewelry *Fine* and *Exceptional* |
| **Masterwork** | `2` sockets (`sockets.masterworkFloor`) | Smithing *Masterwork*, Tanning *Masterwork*, Jewelry *Masterwork* |

### What counts as "player-made"

To prevent dungeon loot drops and villager trades from receiving free craftsman sockets, each sister-mod bridge enforces strict maker checks:

- **Immersive Smithing (`sockets.smithing`):** Must carry valid `QualityData` (*Fine* or *Masterwork*), must **not** be Faulty, and must carry a player **Maker's Mark** (`MakersMark.get(stack)`).
- **Immersive Tanning (`sockets.tanning`):** Must carry bench `LeatherworkData` (*Fine* or *Masterwork*) stitched by a player at the tanning bench (`ImmersiveTanningAPI.playerMade`). Villager-crafted leather armor (including named MCA villagers) carries a crafter name string without a player bench record, so it receives no socket floor.
- **Immersive Jewelry (`sockets.jewelry`):** Must carry `JewelryData` with a non-null `maker` name, and jewelry categories must be enabled. Because Jewelry's workmanship scale has an extra tier, both *Fine* and *Exceptional* map to the Fine floor (`1`), while *Masterwork* maps to the Masterwork floor (`2`). Note that `jewelry.maxSockets` (default `1`) caps jewelry sockets after all floors run—raise `jewelry.maxSockets` in [Configuration](CONFIGURATION.md#jewelry) if you want Masterwork jewelry to keep `2` sockets.

### Key rules of socket floors

- **A minimum floor, never an additive bonus.** If an item already has `2` sockets and its craft floor is `1`, it stays at `2`.
- **Idempotent across reforging.** Apotheosis reforging writes `max(rolled, getSockets())` back to the item. Because the craft guarantee is a minimum floor rather than `+1` / `+2`, reforging an item repeatedly never inflates its socket count beyond Apotheosis's normal limits.
- **Counts toward Sigils of Socketing.** Floor sockets count toward Apotheosis's Sigil of Socketing ceiling, so forging a Masterwork weapon saves Sigils of Socketing rather than stacking past the cap.
- **Valid Apotheosis gear categories only.** Items whose Apotheosis `LootCategory` resolves to `NONE` never receive a socket floor.
- **Evaluated live, never baked into item NBT.** `SocketFloors` listens to `GetItemSocketsEvent` (`EventPriority.LOW`) without mutating item tags. Changing `fineFloor`, `masterworkFloor`, or toggling `sockets.enabled` updates every qualifying item immediately with no item migration required.

---

## Immersive Smithing: Forge melt protection

Melting equipment in Immersive Smithing's **Smith's Forge** reclaims its metal and destroys everything else—just as Apotheosis's Salvaging Table destroys socketed gems.

- When `smithing.refuseSocketedMelting` is `true` (default), `SmithingBridge` registers a melt veto via `ImmersiveSmithingAPI.registerMeltVeto` that **refuses to melt any item holding one or more valid socketed gems**, displaying:
  > *"<Item> holds socketed gems, and melting would destroy them. Pry them out first with a Sigil of Withdrawal."*
- Affixed gear **without** socketed gems (including gear with empty sockets) can still be melted normally.

---

## Immersive Tanning: Binding Leather salvaging

Immersive Tanning routes usable leather through the Tanner's Rack rather than handing out finished vanilla leather directly.

- When `tanning.bindingLeatherSalvage` is `true` (default), `LeatherSalvage` inspects loaded Apotheosis `SalvagingRecipe` entries on server start (`ServerStartedEvent`) and whole-server datapack reloads (`OnDatapackSyncEvent`, `/reload`).
- Any salvaging recipe outputting `minecraft:leather`—in default Apotheosis `7.4.8`, all four horse armor salvaging recipes (`apotheosis:salvaging/leather_horse_armor`, `iron_horse_armor`, `golden_horse_armor`, and `diamond_horse_armor`) plus any custom leather-yielding salvage recipes—is rebuilt through `SalvagingRecipe.OutputData.CODEC` to output `immersive_tanning:binding_leather` with the **exact same `[min, max]` count range** and stack NBT.
- Because the rewrite executes before datapack sync packets are sent to clients, both players and **JEI** display the Binding Leather output automatically.
- If you toggle `tanning.bindingLeatherSalvage` while a server is running, run `/reload` to apply or revert the recipe replacement, and check `/immersiveapotheosis report` to view the exact list of rewritten recipe IDs.

---

## Immersive Jewelry: Gem dust polishing

Immersive Jewelry uses `#immersive_jewelry:polishing_dusts` ingredients to craft **Polishing Compound**. Immersive Apotheosis ships `data/immersive_jewelry/tags/items/polishing_dusts.json`, adding `apotheosis:gem_dust` (marked optional with `"required": false`) to `#immersive_jewelry:polishing_dusts`.

This connects excess Apotheosis **Gem Dust** from salvaging directly back into Immersive Jewelry's lapidary and polishing loop alongside Jewelry's own Gem Grit.
