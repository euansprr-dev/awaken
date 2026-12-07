# Heirlooms: the catalogue (Worth Opening, Stage 5)

Proposal for Euan, 7 December 2026. The loot plan (docs/loot/PLAN.md, decision 12) says the Heirlooms get their own
short page before they are built; this is its text. The page is docs/loot/heirlooms.html.

**Approved and built the same day** ("Go ahead with everything": all seven decisions as recommended). The rules as
built are SPEC §73.9. Where the build differs from this page:

- The Journal has its own HEIRLOOMS category with the twelve places. The "Finds" panel of grades and Marks was not
  built beside it.
- The Hall of Arms shelf is not built: the Hall's rooms are bespoke screens of their own, and it needs their owner.
- The Key's turn works in a gate too (a vault's runes, a room's fight), since a seal is a seal.
- The Chalk remembers a great chest you read and left whether or not you own it yet, so the day you find the Chalk your
  map already knows them.

## What an Heirloom is

- A named thing that belonged to someone of the old world. Each does one thing no forge can make, and none of it is
  weapon power.
- You find each one once. It is yours the moment it rises out of the chest: it never sits in a slot or in your bag,
  so it cannot be lost, dropped, traded or copied.
- Where: a Crowned chest always holds one you lack. A Horned chest's prize is one 1 time in 10. (Both approved with the
  plan.) When you own every Heirloom there is, that place pays a weapon with two Marks. Nothing ever rolls into "you
  already have this".
- Each player has their own. A partner's Heirloom does nothing for you.
- Found, not told: the ones you lack are empty places with no name.

## The first six

All six hook into the loot module itself, plus one call each in the gates' death path and the War Anvil.

| Heirloom | In game it says | The rule in full |
|---|---|---|
| The Old King's Key | Opens one sealed chest without its deed. A Gate Lord's fall winds it again. | One turn. Looking at a sealed chest with the Key wound, the label adds "Crouch and use: turn the Old King's Key". The chest opens for you alone; it stays sealed for everyone else. A climb cache's inner prize still wants the line. A monument's heart pays its hoard, and the monument still wants its work for its relic, Journal line and level. Found wound. |
| The Second Strap | If you fall in a gate, the best prize in your Satchel comes out with you. Once a gate. | A prize is what rose out of a Gilded chest or better. The highest grade's is kept, the latest if two tie. With no prize in the Satchel the Strap does nothing and is not spent. On Story difficulty it is on top of the half you keep. |
| The Bellfounder's Ear | You hear a great chest's hum from twice as far. | Horned and Crowned chests hum at 8 blocks today; with the Ear, 16. Still only the nearest one hums. |
| The Fitter's Awl | A Fitting you take off a weapon comes away whole. | Today a second Fitting takes the first one's place and the old Mark is lost; the anvil warns you and asks you to use it again. With the Awl the old Fitting comes back to your hand and nothing is asked twice. Crouch and use the War Anvil with a fitted weapon and an empty other hand takes its Fitting off. |
| The Surveyor's Chalk | Great chests you have found and left are marked on your map. | Gilded and better, in the overworld, once you have looked at one closely enough to read its label and walked away without opening it. The mark goes when you open it. The last 64 are kept. |
| The Twice-Asked Coin | Before you take anything from a great chest, ask again: its prize is drawn anew. A Gate Lord's fall winds it again. | One asking. A button on the chest's screen, there only while nothing is taken and the Coin is wound. Only the prize changes, never the stacks, and never a Lord's own weapon. The new prize is never the same thing again. The short moment plays for the new prize. Found wound. |

## How often

From tools/loot/pace.py (400,000 gates a rank, the plan's odds and both bad-luck rules): about one Heirloom every
16 gates (7 hours) of gate play at rank C, every 10 gates (5 and a half hours) at rank A, every 7 gates (4 and a half
hours) at rank S. Without the bad-luck rules rank C waits 25 gates, about 11 hours. The world's Horned and Crowned
chests add to that. All six: roughly 30 to 40 hours of gate play.

## Where you see them

- **The moment.** It rises out of the chest like any prize, and the first time you find each one the big UNLOCKED title
  shows its name and its line (core.api.Unlocks).
- **The Journal's Finds page** (K menu): the grades you have opened, the Marks you have seen, and twelve places for
  Heirlooms. One you own shows its picture, name, line and whether it is wound. One you lack is an empty place.
- **The Hall of Arms**: a shelf of twelve niches; what you own stands in its niche.
- No Task steps. No list to tick off.

## The later six: seeds, not designs

Each touches a system this plan did not study closely. They are shown so the catalogue has a direction; each would come
back as its own short card before it is built.

| Seed | The idea | Touches |
|---|---|---|
| The Kennel Bell | Ring it and whichever of Aya and Dubu is waiting somewhere comes to you. | The Hearth's family (SPEC 69) |
| The Ferryman's Knot | Once a day, untie it out in the overworld and you are home at your Hearth. | Travel, the Hearth |
| The Mourner's Candle | Where you fall out in the world, your things wait until you come for them. | Death in the overworld |
| The Gleaner's Sack | One more row in the Satchel. | The gates' Satchel |
| The Chandler's Stub | In your off hand it gives a torch's light without being placed. | Light, Lens |
| The Listener's Shell | At a gate's door you hear its Lord: its name and its temper. | Gates, the boss mind |

## Decisions

1. Build the first six as described. Recommended yes.
2. Heirlooms are kept, not carried: yours the moment it rises, never in the bag. Recommended yes.
3. One winding rule: a Gate Lord's fall winds the Key and the Coin; the Strap is once a gate. Recommended yes.
4. The Surveyor's Chalk marks chests on your map. This bends "no map markers" (decision 7), only for great chests you
   already found and left. Recommended yes. (No: another takes its place.)
5. The pets stay pets: drop the plan's "collar that lets Aya or Dubu fetch drops". SPEC 69 says they never do a job.
   Recommended yes.
6. Heirlooms you lack are empty places with no names. Recommended yes.
7. The later six are designed after the first six have been played, each shown to you first. Recommended yes.

## Open points

- The Hall of Arms shelf and the Journal's Finds page need their owners' eye when built.
- Pictures are drawn by the art pipeline (tools/art/specs), sounds named from Minecraft's own recordings.
- The pace is simulated from the plan's odds and its gate lengths (26 to 40 minutes a gate), not measured in play.
