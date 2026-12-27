# Hands-on workstations

On NeoForge 1.21.1, Immersive Apotheosis 1.2.0 uses five Apotheosis tables and the vanilla Smithing Table. The tools appear as you work. You do not need a hammer, wheel or other tool item in your inventory.

## Your first job

1. Stand on the side you want to work from. Aim at a top mark and use the requested item in your main hand. Crouch-use transfers a stack where supported. Empty-hand use on a filled mark takes stock back. The front vertical rim returns staged inputs.
2. Check the selected job and costs. Hovering another offer lets you inspect it. Select it to change the purchase. Review warnings, especially before destroying gems. Use the seal when the quote is ready.
3. The default count-in is 40 server ticks. Wait for readiness and confirm with a fresh Enter or attack. Escape or Exit (Backspace by default) during preparation cancels for free. Retrieve your stock separately.
4. After binding, use the tools shown. **Escape and Exit now arm abandonment.** Release the key and press again within 40 ticks to confirm. Holding down a key cannot confirm twice. The job's interruption rules apply. Walking away or disconnecting cannot undo a purchase.
5. Collect the result from the tray. Check inventory and ground for withdrawn gems. Collect any remaining stock from its mark or the return rim. A remaining stack can keep a station occupied.

### Default controls

| Action | Control |
|---|---|
| Select choice or cycle batch | Left and right brackets, or modifier and wheel when enabled |
| Move between staging marks and use the selected mark | Shift with brackets, then Enter |
| Inspect details, move to next page | Left Alt, Alt with next |
| Primary and secondary tools | Left and right mouse, or R and G |
| Position without a mouse | Arrows to move, Left Control for fine steps, Home to recenter. The cursor stays until you move the mouse |
| Optional focus | V with an assisted view enabled and permitted |

Rebind station keys in Options → Controls. Tool prompts show current bindings. With toggle-hold, tap again to release. Swapping tools reverses primary and secondary. WORLD keeps your view. For reduced motion, higher contrast, fewer effects or muted tools, see [Configuration](CONFIGURATION.md).

## Simple Reforging Table

Place eligible gear in the middle, Apotheosis rarity material on the left (`Mysterious Scrap Metal`, `Timeworn Fabric`, `Luminous Crystal Shard`, etc.), and Sigils of Rebirth on the right. Check the material cap. With stock Apotheosis 8.9.1 recipes, Simple accepts up to Rare and rejects Epic. Pick one of the three offers. Compare its affixes, material, sigils, level requirement and exact XP **points**. The level check and points debit are different.

Heat each binding with secondary and release within its band. Center the hammer on the marked stud. Charge primary and release at the target force. Use secondary to reheat as needed. Watch the compressed studs and trace the seal with primary along the indicated channel.

## Reforging Table

Use the same sequence on the higher-tier table. The silver and violet fittings distinguish it from Simple. Check the live cap and price again (`Arcane Sands` for Epic, `Godforged Pearl` for Mythic). With larger patterns, center each contact before releasing. Heat, strike strength and alignment can affect the finished roll.

Both tables spend the full native price on bind. Stable or Perfect keeps the chosen roll. Frayed retains 75% of each rolled level within its rarity range by default, Weak retains 45%. Neither gives a new choice of affixes. A failed or interrupted reforge returns the original equipment with the price spent.

## Salvaging Table

Stage up to twelve eligible pieces. Cycle the selection to inspect the batch. **Salvaging destroys embedded gems.** Return your items and withdraw the gems at a Smithing Table first if you want to save them.

- **Quick sever** applies by default below four total maximum outputs. Hold primary at the center for at least 12 simulation steps (240 ms), then release inside the ring when prompted. Sliding away resets contact. A successful sever samples the native random yield once.
- **Full batch** uses primary to trace the seams, then pulls each freed part along its indicated path to the outer catch. The range covers the whole batch. Each output uses its own minimum plus the rounded fraction of its range. That fraction rises from zero at 30 points to one at 100. An interruption after binding pays the minimum.

Collect from the six output slots and follow the overflow prompt. Clear space in your inventory and check for dropped items before leaving.

## Gem Cutting Table

Stage the main gem, Gem Dust, a twin of the same gem definition and `Purity` (`Cracked` through `Flawless`), and matching rarity material. Apotheosis 8.9.1 evaluates gem cutting via data-driven `PurityUpgradeRecipe` (`data/apotheosis/recipe/gem_cutting/*.json`), which accepts 1 next-tier material, 3 current-tier materials, or 9 previous-tier materials where those tiers exist. Pack recipes can differ.

Drag with secondary to align the notches. Grind with primary toward the indicated depth. The heat collar is independent of depth. Lift to cool, keep heat at or below 76% and lift near target to lock the facet. Repeat, then sweep every unfinished rim with secondary to polish. Stable or better upgrades the gem's purity. Perfect returns half the actual dust spent by default, rounded down. Failure keeps both gems and spends dust and material by default. Check remaining stock before starting over.

## Augmenting Table

Place affixed equipment and Sigils of Enhancement. Select an eligible affix and inspect its normalized roll. Paging keeps the selection. A maximum roll cannot be upgraded and reroll needs a legal alternative. In Apotheosis 8.9.1, augmenting requires both Sigils of Enhancement **and** Apotheosis's configured XP level cost (`AdventureConfig.upgradeLevelCost` / `rerollLevelCost`, shown on the live quote and checked before binding).

- **Upgrade** spends **two sigils** plus the configured upgrade XP cost to improve the selected affix. Follow the rising rune marks.
- **Reroll** spends **one sigil** plus the configured reroll XP cost for a random eligible replacement. The forked mark identifies the outgoing choice. You cannot preview the random replacement.

Hold secondary on successive nodes and release in the charge band. Bind with primary on the beat. The native change is already paid for at bind. Even if your performance is interrupted, collect the changed item. Compare the settled roll with the original where available. A roll percentage describes position in the roll range, not the numerical stat bonus.

## Smithing Table

Use an empty idle table normally for vanilla smithing, armor trims, Netherite upgrades, and Apotheosis Malice/Supremacy recipes. Side faces and the rear strip retain ordinary access where available. The front rim returns staged stock. To work hands-on, place a supported addition on its right mark or crouch-use a recognized base on its mark. The winning recipe controls eligibility. With a [supported Hands-On Vanilla installation](COMPATIBILITY.md#hands-on-vanilla-and-diegesis), leave smithing enabled. A normal empty-hand click opens its workspace. Use the marked areas for Apotheosis jobs. After withdrawal, check the inventory for both the equipment and the loose gems before using the table again.

| Job | What to stage and watch | Successful result |
|---|---|---|
| Set a gem | Gear with room and a compatible gem. Center the gem over its seat | The selected socket fills |
| Add sockets | Eligible gear and a matching socket addition (`Sigil of Socketing` or pack variants). Align the hollow die | The live recipe increases capacity up to its `max_sockets` |
| Withdraw | Socketed gear and a Sigil of Withdrawal. Follow the outward jaws | The cleaned item and recovered valid gems |
| Unname | Eligible named gear and a Sigil of Unnaming. Align the stamp and watch the nameplate | Name removed, affixes retained |

Move with primary, rotate with secondary and hold centered for 80 steps. Work opposing jaws in the order shown. Release in each pressure bracket. Early release retains partial pressure. Avoid overpress and tilt. Weak or better with the required work complete succeeds. Failure leaves the addition unspent. Configured failure wear can apply to gem setting.

## Timing, ownership and recovery

The six band thresholds are Perfect 90, Stable 80, Frayed 65, Weak 50, Failed 35 and Shattered 0. Work uses 20 ms simulation steps, generally up to 3,000 steps. A score alone cannot skip required stages. Salvage yield and paid augmentation follow their own rules above.

One player owns a job. On interruption, return to the same station and check the tray and input marks. Wait for protection to expire before another player collects. Clear the line of sight to the tray, move within reach and free an inventory slot. A blocked click leaves the result in place. If collection remains blocked, ask an operator to [inspect the station](COMMANDS.md) before removing it. Preserve the save and logs for quarantined faults.
