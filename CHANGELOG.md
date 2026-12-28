# Changelog

Notable changes to Immersive Apotheosis. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and versions follow [Semantic Versioning](https://semver.org/).

## [1.2.0] - December 27th, 2026

Work directly on six tables in eleven hands-on workflows. The gear, ingredients and tools stay in view. Check the price and consequences in one panel, use the seal when ready and take your result from the tray.

### At the workbench

- **Simple Reforging** shows where the equipment, materials and sigil belong. Pick an offer, watch heat and force, then flatten the studs to finish the seal. Reforging spends the quoted XP in points, including exactly 208 XP for Rare II.
- **Full Reforging** adds alignment feedback. See how heat, force and missed strikes affect the portion of the roll you keep. Abandoning a bound reforge returns the original item and spends the quoted cost.
- **Salvaging** shows components separating as you work. Review the batch before sealing. Embedded gems are destroyed. For a short sever, hold on target and release on the cue.
- **Gem Cutting** separates alignment, grinding, cooling and polishing. Check depth and heat independently as the facets change.
- **Augmenting** keeps the chosen affix in view as you page. Follow the rising rune to upgrade for two Enhancement sigils or the forked rune to reroll for one. Collect the paid result even after an interruption.
- **Smithing** lets you set a gem, add a socket, withdraw gems or remove an affix name. Each operation has its own contact marks and tools. The table rejects hidden gem data and additions that cannot grant a socket. Failed setting wear cannot break the item.

### Controls and recovery

- Stay in WORLD by default or opt into shoulder or cinematic framing. Remap the controls, position the cursor with the keyboard, toggle holds and use high contrast, reduced motion or narration. Contact cues follow the workpiece. Other players see the tools in use.
- Escape and Exit (Backspace by default) cancel preparation for free. After binding, release and press again within 40 ticks to confirm abandonment. Receipts distinguish a paid outcome from a failed attempt. Retrieval guidance stays with the result.
- Staged items and paid results survive ordinary interruptions. Ownership protects active work. Occupied blocks release their contents once when broken. Pick-block omits station contents.
- Server owners can tune difficulty, reach, countdowns, ownership, automation and individual station access. Use `/immersiveapotheosis inspect <pos>` and `release <pos>` for recovery. Bound reforges spend the full cost even with an older failure-cost setting.

### Compatibility and installation

- Update client and server together to 1.2.0 on Forge 1.20.1 with Apotheosis 7.4.8, Placebo 8.6.2 or later and Apothic Attributes 1.3.5 or later (also available for Minecraft 1.21.1 / NeoForge on the `neoforge-1.21.1` branch). The station protocol is now 3.3.
- Live server rule changes (`RulesS2C`) immediately update client station routing, Smithing Table suppression, HUD, and Jade discovery without reconnecting.
- Leave Hands-On Vanilla smithing enabled with 1.6.0 and Diegesis beta.31 or 1.6.2 and beta.34. Marked Apotheosis work takes priority. Ordinary smithing, trims, upgrades and other winning recipes keep their usual route.
- Runic Skills titles move into the upper-left margin, clear of the workpiece, station card and chat. Smithing uses the crafting player's context where supported. JEI adds station guides and Jade shares discovery prompts (with Jade's plugin entry isolated so dedicated servers running Jade load cleanly without client classloading errors). A known upstream JEI socketing preview issue remains documented in [Compatibility](docs/COMPATIBILITY.md#jei-jade-and-patchouli).
- Binding Leather salvage respects recipe priority and item data. Worn jewelry keeps unrelated modifiers, guards outgoing-damage triggers against recursion, removes its own effects on unequip and checks capped rarity. Apotheosis Adventure can be disabled without disabling administrative reports.
- Pack makers can supply station assistance through the public API. [Read the player guide](docs/WORKSTATIONS.md) for controls, costs and recovery.

## [1.1.1] - 2026-10-12

Supersedes 1.1.0 (2026-09-28) with the vanilla container workbench look and consolidates all changes since 1.0.0.

### Added
- **Java API** (`com.otectus.immersiveapotheosis.api`). Other mods can widen or narrow a player's crafting assistance
  with an `IPerformanceAssistSource`. Register it through `ImmersiveApotheosisAPI.registerAssistSource`, or send an
  IMC message to `immersive_apotheosis` with the method `assist_source` and a `Supplier<IPerformanceAssistSource>`
  payload. When a performance starts, the server multiplies `timingWindowMultiplier` by every source's answer. Each
  answer is clamped to 0.5–2.0 and the product is clamped again. A source that throws or answers a non-finite value
  counts as 1.0. The client receives the final window and simulates the same work.
- The verdict is written to chat if the table's menu closes before the player dismisses it. It is also written to chat
  if the verdict arrives after the menu has closed, as an abandonment charged on closing does.

### Changed
- **The verdict stays on screen until it is dismissed.** Previously it disappeared after 2.5 seconds. Dismiss it with
  Esc, Enter, the work key or a click. Enter, the work key and clicks are ignored for the first 0.75 seconds, so the
  stroke that finished the work cannot dismiss it. A key still held from the work, or its auto-repeat, never dismisses
  it.
- The workbench now uses Minecraft's own look, matching Immersive Smithing. It draws the vanilla container panel,
  slots and bars, with dark grey labels, and a resource pack that restyles vanilla containers restyles it too:
  - redrawn workpieces for each station, in a dark display;
  - a row of steps that marks each of the process's phases as it is completed;
  - a label naming the station's tool;
  - a "Prepare your tools" countdown over the darkened workpiece;
  - a verdict with the outcome band as its headline, coloured by band, and an animated score bar.
- Performed salvaging now hands outputs that the table cannot hold to Apotheosis's own `SalvagingMenu#giveItem`, as an
  instant salvage does. Mods that hook that method, such as Runic Skills' salvage bonus, now apply to performed
  salvage too.

### Fixed
- A held Esc no longer confirms an abandon through key repeat. Only a second, separate press confirms.
- The count-in and verdict panels now render above the workpiece's text and tool markings.

### Compatibility
- The network protocol is unchanged from 1.0.0. The assistance window already travelled in the start message.

## [1.0.0] - 2026-09-26

Initial release.

### Added
- **Performed stations.** Salvaging, socketing a gem at the smithing table, gem cutting and reforging become hands-on
  processes on a workbench over Apotheosis's own tables:
  - a three-second count-in that Esc cancels for free;
  - mouse work with primary and contextual tools, plus rebindable Space and Left Shift keys;
  - a score from 0 to 100 that picks an outcome band: Perfect, Stable, Frayed, Weak, Failed or Shattered.

  Apotheosis still decides every recipe, item, affix and cost. The server runs the same deterministic simulation as
  the client and judges every input.
- **Socket floors for player-made work.** Fine and Masterwork pieces from Immersive Smithing, Tanning and Jewelry
  always have at least one and two sockets respectively.
- **Apotheosis categories for Immersive Jewelry.** Rings, amulets, bracelets and circlets each have their own affix
  pool. Gems fit jewelry by borrowing a melee, ranged, body-armor or helmet bonus. Worn pieces apply affixes and gems
  under Jewelry's rules, and their tooltips show what they grant and which affixes are dormant. The jewelry affixes are
  ordinary datapack files.
- **Family integration.** The Smith's Forge refuses gear with socketed gems. Salvaging yields Binding Leather.
  Apotheosis's gem dust makes Polishing Compound.
- **ApothicCurios compatibility.** Jewelry is left out of ApothicCurios's hook-affix list, so no affix fires twice.
- The `/immersiveapotheosis report` operator command.
- A per-world server config covering socket floors, jewelry balance and the stations.
- Two station bypasses, each switchable in the config: one for creative players, off by default, and one for players
  with the `immersive_apotheosis.bypass_performances` permission, on by default.
