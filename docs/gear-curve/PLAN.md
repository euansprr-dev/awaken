# A Rank You Can Feel: the gear curve, E to S

**BUILT 7 Dec 2026** (SPEC §74 is what it does now). **A correction, found while building:** armour Temper was written under one id on every piece, so on a worn suit only
one piece's Temper counted. The "today" numbers below for tempered armour are too high: the Bellguard is about 13.5 armour, not 17, and the Wildhide set at VI survives fewer than
the 30.6 blows given. The numbers after the change stand, and every piece's Temper now counts. Not done: the boss simulation for the seven Lords and four Provings outside the ten
planned on, and the hunt for other mods' weapons over 10 damage (Euan, 7 Dec: no more rounds of simulations and tests).


As planned, 7 Dec 2026, before it was built. Read at `bae45062c`. Page: `page.html` beside this file.
The sums are in `numbers/` (`dps.py`, `curve.py`, `final.py`, `elite.py`, `lords.py`; the last uses `tools/sim/combat_sim.py`
without changing it). **Every figure is calculated or simulated. None was filmed or played.**

## 1. The goal

Euan, 7 Dec: "the wild hide weapons are stronger than diamond gear [...] we need to make sure that maybe the gap between
ranks is even bigger, so you actually feel massive improvements."

It works when:
1. Vanilla and AWAKEN read as one ladder. Wildhide sits at stone, Beastbound at diamond, Gatewrought past netherite.
2. Putting on the next rank is felt in the first fight, by numbers and by something the weapon now does.
3. A fight against a monster of your own rank, in your own rank's gear, takes as long as it does today. Those fights were tuned.
4. Nothing cheap (Temper, a Lord-forged bonus) is worth a whole rank.
5. No item is lost, and the numbers on an item are the true ones.

Not goals: a harder or easier game overall, new screens, new materials, changes to stats, XP or how fast you rank up.

## 2. What was found (observed in code, data or one save, unless marked)

**2.1 Wildhide weapons.** Steady damage a second through our own combat (no stats, half the presses in rhythm):
stone sword 12.0, iron 14.5, diamond 16.9, netherite 19.3. Wildhide Longsword 15.7, Maul 22.3, Greatblade 21.7, Axe 20.7,
Scythe 19.4. Nine of sixteen beat a diamond sword; four beat a netherite one. `HunterTier`'s own comment says E sits on
stone and copper: the plain Hunter Blades do (5 a hit), the forged styles were added about a rank and a half above.
Hale gives one free (`ArmsIssue`).

**2.2 Armour is not the problem he saw.** Wildhide armour is 10, the same as copper and under iron's 15. Mattocks also sit
where they should (E 4.5, between stone 4 and iron 6).

**2.3 The ranks are too close.** Every weapon rank is +1 damage, about 13% at first and 10% at the end. A whole S weapon is
1.8 times an E one. Strength multiplies (about 4.7 times by level 118), so the stats carry the growth and the gear hardly any.
Beside that, monster health grows 65% from E to D.

**2.4 In a boss fight the weapon is nearly invisible.** One weapon rank changes a Lord's kill time by about 0 to 9%.
Finishers and Arts take a fixed share of the boss whatever you hold (`ArmsRules.capExecution`), and they are 49-72% of the
damage on E to C Lords and 77-89% in the Provings.

**2.5 Upgrades that go backwards.**
- One Temper level is +1 damage, a whole rank. A Wildhide Longsword at Temper VI hits for 12.5; a plain S one 11.5.
- A Wildhide set at Temper VI survives 30.6 blows from a level 17 monster. Plain Beastbound survives 16.0.
- The E Bell Warden Maul equals the D Beastbound Maul (11.5 each).
- Vanilla armour maths runs out: against ordinary blows A to S adds almost nothing (0 to 5%), B to A about 18% or less.

**2.6 His own save shows it** ("New World (13)", 7 Dec, read only; it may be a test world). Level 11, rank D. He fights with the E
Bell Warden Maul (320 uses) while a Beastbound Katana (2 uses) and Spear sit in his bag. His tempered E Bellguard is 17 armour
against Beastbound's 16. He is right to ignore the D gear.

**2.7 A vanilla axe ignores its own slowness here.** Attack speed only scales a move's recovery, so a stone axe does 19.7 a second:
more than a diamond sword, and more than a netherite one.

**2.8 Danger fades as you climb** (observed, not changed by this plan). Ordinary on-level blows to kill you: 9 at E, 16, 24, 30, 38, 37 at S.

**Reused:** `ItemAttributeModifierEvent` in `GearWear`, the Armoury's compare bars (`claude/cool-lamport-e3a08a`, not merged), Raise
(`ArmsRaise`), `gear_sim.py` and `combat_sim.py`, `core.api.Unlocks`.

## 3. Three ways to do it

| | What | Why not, or why |
|---|---|---|
| A. Repair | Lower Wildhide; make Temper and Lord-forged a share | Cheap and safe. Fixes "stronger than diamond". Every later rank still feels the same. |
| B. Hidden multiplier | Your gear's rank against the monster's rank multiplies damage | Big gaps, little retuning. The number on the item is then a lie, and he reads the items. |
| **C. One honest ladder** | Each rank about 40% over the last, shown on the item; monsters, powers, allies and bosses move with it | More to move together. **Recommended**: it is the only one that gives both halves of what he asked for. |

**Why 40% and not more.** At 40% a weapon a rank behind takes about 1.4 times as long. At 60% it is 1.6 times, so one rank behind is a wall:
a favourite weapon is dead the day you rank up, wandering one region too far stops being a risk and becomes a no, and a partner a rank behind
stops mattering.

**This reverses decision 11 of 27 October** (`docs/arms-progression/PLAN.md`: tiers stay one point of damage apart, nothing touches a Lord's
numbers). That was made to protect the boss tuning. §4.3 protects it another way.

## 4. The design

### 4.1 Weapons

Longsword, damage a hit: **E 5, D 7, C 10, B 14, A 19.5, S 27** (today 6.5, 7.5, 8.5, 9.5, 10.5, 11.5). The other styles are set by real
damage a second around it. A slow or exposed style earns up to 20% more; daggers 5% less (today: maul 42% more, daggers 22% less).
Rule: **every Wildhide weapon lands near a stone sword (11.6 to 14.3 a second) and below an iron one (14.5).** Damage a hit as shown on the item:

| Style | E a second, today | E | D | C | B | A | S | E a second, new | D | C |
|---|---|---|---|---|---|---|---|---|---|---|
| longsword | 15.7 | 5.0 | 7.0 | 10.0 | 14.0 | 19.5 | 27.0 | 12.0 | 16.9 | 24.1 |
| axe | 20.7 | 6.25 | 8.75 | 12.25 | 17.25 | 24.0 | 33.5 | 14.0 | 19.6 | 27.4 |
| maul | 22.3 | 6.75 | 9.5 | 13.5 | 19.0 | 26.5 | 36.75 | 14.3 | 20.2 | 28.6 |
| spear | 17.7 | 5.75 | 8.0 | 11.5 | 16.0 | 22.25 | 30.75 | 12.8 | 17.7 | 25.5 |
| greatblade | 21.7 | 6.25 | 9.0 | 12.75 | 17.75 | 24.75 | 34.25 | 14.2 | 20.5 | 29.1 |
| rapier | 15.5 | 5.0 | 7.0 | 10.25 | 14.25 | 19.75 | 27.25 | 11.9 | 16.6 | 24.4 |
| daggers | 12.2 | 4.75 | 6.5 | 9.5 | 13.25 | 18.25 | 25.25 | 11.6 | 15.9 | 23.2 |
| katana | 18.5 | 5.25 | 7.5 | 10.75 | 15.0 | 21.0 | 29.0 | 13.0 | 18.5 | 26.5 |
| twinblades | 17.6 | 5.25 | 7.25 | 10.5 | 14.75 | 20.5 | 28.5 | 13.2 | 18.2 | 26.4 |
| glaive | 17.4 | 6.25 | 9.0 | 12.75 | 17.75 | 24.75 | 34.25 | 12.5 | 17.9 | 25.4 |
| scythe | 19.4 | 6.5 | 9.25 | 13.25 | 18.5 | 25.75 | 35.5 | 13.7 | 19.5 | 27.9 |
| gauntlets | 13.9 | 5.25 | 7.25 | 10.25 | 14.5 | 20.25 | 28.0 | 12.2 | 16.8 | 23.8 |
| chainblade | 14.9 | 6.0 | 8.5 | 12.25 | 17.0 | 23.75 | 32.75 | 11.9 | 16.8 | 24.3 |
| shieldblade | 16.0 | 5.25 | 7.25 | 10.5 | 14.75 | 20.5 | 28.5 | 12.0 | 16.6 | 24.1 |
| warstaff | 14.9 | 6.0 | 8.5 | 12.25 | 17.0 | 23.75 | 32.75 | 11.9 | 16.8 | 24.3 |
| precursor | 18.4 | 5.5 | 7.5 | 10.75 | 15.25 | 21.0 | 29.25 | 13.5 | 18.4 | 26.3 |

(Vanilla swords: stone 12.0, iron 14.5, diamond 16.9, netherite 19.3 a second.) Edited in `tools/art/specs/arms_weapons.py`, which writes
`ArmsData.java`. The plain Hunter Blades take the Longsword's numbers. Attack speeds do not change, so no animation does.

### 4.2 Monsters, powers and allies move with it

- **Monster health** is multiplied by new weapon over old at its level: E 0.77, D 0.93, C 1.18, B 1.47, A 1.86, S 2.35, straight lines
  between levels 5, 17, 35, 57, 85 and 118, held flat past both ends, never below vanilla health. Health over vanilla: level 5 ×1.06, 10 ×1.47, 17 ×2.12,
  35 ×4.26, 57 ×7.8, 85 ×13.7, 118 ×23.1 (today 1.38, 1.75, 2.28, 3.63, 5.28, 7.38, 9.85).
- One table, one class. Today the sum lives in two places (`MobScaling`, `MobHooks.scale`); both read the new one.
  Bodies past vanilla's 1024 health use `MobScaling.bulk`, as Lords do; elites and wardens now need it too.
- **Powers** (`PowerMath.levelScale`) get the same factor, part of it paid by the Focus. Focus bonus 6, 15, 25, 36, 48, 62% (today 6, 9, 12, 15, 18, 22), so one Focus rank
  is about 9% where it is 3%. Level factor 0.77, 0.89, 1.05, 1.25, 1.48, 1.77. With your rank's Focus, on-level power hits against health are unchanged.
  Without one you are weaker than today: 5% at D, 25% at S. Focus Temper goes from 2% to 1% a level (VI is 6%, under a rank).
- **Allies and summons** (`Moves:264`, `ShadowPowers:298`, ShadowSoldier, KinBeast, drones) read the same table.
- **Flat damage** (bows, traps, fire, thrown things, village and event scripts): Stage 0 lists every flat number against a levelled body. Each is moved or
  named as left alone. A vanilla bow has no rank, so it fades after C exactly as a vanilla sword does.

### 4.3 Bosses answer to the weapon

A finisher keeps its share of the boss, times how the weapon compares with the boss's rank: **one rank over ×1.3, two or more ×1.6; one under ×0.85,
two or more ×0.7.** Vanilla swords count by their hit (stone E, diamond D). Judged by the weapon's plain rank number, so Temper does not move it. Boss
health takes §4.2's factor. Simulated, 120 fights each, Longsword, seconds to kill (a skilled parrying player; full table from `lords.py`):

| Boss | Rank | Today: rank under / own / over | Proposed: under / own / over |
|---|---|---|---|
| Ember Tyrant | E | – / 92 / 87 | – / 90 / 73 |
| Bell Warden | E | – / 78 / 73 | – / 78 / 59 |
| Gearwright Colossus | D | 84 / 81 / 82 | 101 / 82 / 64 |
| Drowned Archivist | D | 83 / 80 / 75 | 96 / 80 / 61 |
| Mirror Knight | C | 80 / 79 / 74 | 96 / 79 / 60 |
| Abbot of Frost | C | 83 / 76 / 74 | 97 / 77 / 58 |
| Sky Leviathan | B | 84 / 81 / 76 | 99 / 81 / 62 |
| Hollow Herald | A | 88 / 83 / 80 | 108 / 83 / 65 |
| Proving: Ringer | E | – / 110 / 106 | – / 110 / 86 |
| Proving: Examiner | D | 102 / 100 / 99 | 117 / 100 / 80 |

Own rank stays within 5% for every row. For a middling player (the sim's "hunter") the win chance moves more: Gearwright 43 / 45 / 55% today,
22 / 47 / 82% proposed. A rank over is a real answer to a boss you are stuck on; a rank under is a real handicap. Seven Lords were not run with the
change; Stage 2 runs all fifteen and every Proving. The sim does not model §4.4's hearts and damage.

### 4.4 Armour: the armour number stops at C, so health takes over

Armour totals stay (10, 16, 20, 21, 22, 24). From C up a full set also adds health: **C +2 hearts, B +6, A +10, S +20**, a quarter on each piece, shown on it.
Beastbound keeps its +2 from the set. Monster damage rises to match: D ×1.0, C ×1.08, B ×1.18, A ×1.26, S ×1.48. Our health bar is a bar, not rows of hearts, so
it holds any amount. Ordinary blows to kill you, at the rank's level:

| Level of | Today: set under / own / over | Proposed |
|---|---|---|
| E (5) | – / 9.3 / 17.8 | – / 9.3 / 17.8 |
| D (17) | 8.8 / 16.0 / 24.8 | 8.8 / 16.0 / 28.3 |
| C (35) | 15.2 / 24.1 / 29.4 | 13.8 / 24.1 / 34.9 |
| B (57) | 24.9 / 30.3 / 34.1 | 21.8 / 30.3 / 40.5 |
| A (85) | 32.2 / 38.1 / 38.1 | 27.8 / 38.1 / 48.6 |
| S (118) | 35.6 / 37.3 / – | 24.8 / 37.3 / – |

Heavy blows on level (a warden's): 3.8, 6.2, 8.7, 10.4, 13.1, 16.0 today; 3.8, 6.2, 8.6, 10.1, 11.8, 11.5 proposed. So late heavy blows hurt more: this is the one place on-level
fights get harder. The armour sets' archetype bonuses (§44.3) stay. Boss blows use the same factor and are checked one by one.
(As built: checked, S Lords broke the fair-damage budget at ×1.48, so a Lord's factor at S is ×1.28, which keeps their blows at the share they took before.)

### 4.5 What must not be worth a rank

| Thing | Today | Proposed | Result |
|---|---|---|---|
| Temper, weapon | +1 a level | +4% of the weapon's own damage a level (VI +24%) | Always under the next rank (+38 to 43%) |
| Temper, armour | +0.5 armour, +0.25 toughness a level a piece | 0.75% less damage taken a level a piece (full set at VI 18%) | Under the next rank's plain set at every rank |
| Lord-forged weapon | +1, and +1 a Raise | +10% of its rank; a Raise gives the next rank's number +10% | Always the best of its rank; with Temper VI (+36%) still under the next |
| Lord-forged armour | +1 on the chest | unchanged | small |
| Bane inscriptions | 8% a level, one family | unchanged | a share already |
| Wards | 2.5% a level, capped | unchanged | a share already |
| Sharpness, Protection | can't be written on anything (SPEC §45.3) | unchanged | only old items carry them |
| Marks, Fittings (SPEC §73), attunement, Weaves | shares of the blow, at most 2 or 3% of a Lord | unchanged | grow with the weapon by themselves |
| Heirlooms | carry no weapon power | unchanged | |
| Stats (STR, VIT, AGI, PER) | as built | unchanged | Your build still matters as much |

### 4.6 What each rank *does* (proposal; none exists today)

A 40% stronger weapon is still only about one swing fewer on a small monster. So from D up each rank adds one thing every weapon of that rank does,
whatever its style, and higher ranks keep the earlier ones. They reward where you stand and what you hit, never a new timing. None of them works on Lords, Provings
or duels, so boss tuning holds. Names are working names.

| Rank | Name | What you see |
|---|---|---|
| D Beastbound | **Throw** | The last blow of a chain throws an ordinary monster back. Anything it hits takes a quarter of that blow. Big bodies and elites only stagger. |
| C Gatewrought | **Reach** | The last blow of a chain runs on four blocks past the blade along the ground and cuts what stands there for 40%. |
| B Veilwoven | **Hanging cut** | That cut stays in the air for a second and a half. The first three monsters to walk into it take 40% of the blow. |
| A Lordscale | **Follow-through** | When a blow kills, the damage left over goes into the nearest monster within four blocks, once. |
| S Sovereign | **Judgement** | The last blow of a chain ends any ordinary monster of a lower rank outright. |

Not the same as: Mastery (your hands with one style: longer chain, wider Slipcut, earlier Art), Marks (what one weapon carries), attunement (a Force),
Weaves (a power in an opening), armour set effects. Each shows its name the first few times, then goes quiet. Each needs its own look and a sound that starts from a
Minecraft recording. Vanilla weapons get none. They cost nothing to run: one check at a chain's last blow or a kill, existing hit code, at most eight bodies.

### 4.7 Vanilla and the first hour

- Hale's free Wildhide weapon stays. Its gift is the moves. It hits like a stone sword.
- Stone sword against a level 5 monster: 3.3 hits (today 4.3). Iron 2.8 (3.6). Diamond 2.4 (3.1). Vanilla swords get better early, because early monsters get lighter.
- Each metal then makes the next rank, as today's recipes already ask: iron for Beastbound, diamond for Gatewrought, netherite for Lordscale.
  So you mine iron, carry an iron sword (14.5 a second, better than any Wildhide), then make Beastbound (15.9 to 20.5).
- Vanilla axes: one over the sword of the same metal. Wood 5, stone 6, iron 7, diamond 8, netherite 9 (today 7, 9, 9, 9, 10); copper and gold by the same rule.
  Still 7 to 9% ahead of the same metal's sword a second, no longer ahead of two metals above.
- Vanilla armour keeps its numbers: iron (15) beats Wildhide (10), diamond (20) equals Gatewrought's armour without its health. At level 5 a full diamond set still survives about 27 blows.

### 4.8 What happens to the gear and worlds you have

- **Numbers are worked out live** from the item's kind, its Temper level, its Raises and whether it's Lord-forged, in the event `GearWear` already uses. Today Temper writes finished
  numbers onto the item, so an old tempered one would keep old numbers. On first load an item's written list is cleared of *our* modifiers only and a `curve` version is set. Other mods' modifiers, names,
  Marks, attunement, enchantments, wear and Temper level stay. (`Lasting.raiseOld` on the compare branch does this but never lowers; it needs this rule.)
- Items in chests, stands, the Armoury and item frames convert when read, since the live number never depends on the conversion.
- **Loaded monsters** rescale once by a version mark and keep their share of health. Never in the middle of a Lord fight; that one finishes on the old numbers.
- **One message, once:** "Weapons and armour have new numbers. Each rank is now a big step up. Nothing was taken from you."
- **His character, told straight** (level 11): the Bell Warden Maul goes from 2.2 swings an ordinary monster to 2.9. A Beastbound Maul takes 2.3. His Bellguard goes from surviving 17.5 blows to about 12;
  Beastbound survives 17.6. His E gear feels weaker and his D gear becomes the upgrade it should have been.
- **One free Raise** at Hale's for any character made before the change, for one weapon, if the character meets the next rank's level.
- **Rollback:** a server setting `gearCurve` (on). Off gives the old numbers back, because nothing finished is written onto items. Old Temper is worked out from its level.

## 5. How it fails, and what then

| Risk | Answer |
|---|---|
| One damage source is forgotten and fades or explodes late | Stage 0's list; a test hits a levelled body with each listed source at the six ranks and compares with today's share |
| Co-op: a partner a rank behind falls further behind (1.4 times slower, not 1.13) | Party XP keeps ranks together; the easier setting stays per player. Watch in the first two-player evening |
| Wandering one region too far is harder (D monster with E weapon: 5.0 hits, was 4.1) | Intended. The land names its level already. Vanilla gear and powers also help |
| Slow styles lose their big lead (Wildhide Maul 42% over a Longsword to 20%) | Intended: they were carrying people past a rank. One number each to turn back |
| A mod's weapon (variety pack) has its own damage | It sits on the ladder by its own number; Stage 0 lists any over 10 |
| Veteran feels robbed | Free Raise, plain message, nothing removed |

Nothing is sent anywhere, nothing runs each tick, saves gain one small number an item.

## 6. Building it (order; one build, tested once at the end)

0. **Pin today.** Put today's on-level hits to kill and die, power shares and fifteen Lord times in a test file. List every flat damage source and every modded weapon. *Gate: the list is complete.*
1. **The table and the ladder.** One curve class; weapons, monster health, powers, Focus, allies, Temper, Lord-forged, live numbers, conversion. These ship together or not at all.
2. **Bosses.** Finishers by rank; sim for all fifteen Lords and every Proving. *Gate: own rank within 5% of today, a rank over 15 to 30% quicker.*
3. **Armour.** Health on pieces, monster damage, boss blows. *Gate: on-level ordinary blows within 5%.*
4. **Vanilla axes, the message, the free Raise, SPEC, the Journal and tooltip words.** The Armoury's compare must be merged first.
5. **The five gifts,** D first, looked at in a tour before the other four.

Tests: `curve_ladder` (every rank 35 to 45% over the last, every style; every Wildhide weapon from 11.5 a second up to under iron), `curve_no_shortcut` (Temper VI plus Lord-forged under the next rank; armour the same),
`curve_on_level` (hits to kill and die within 5% of the pinned), `curve_convert` (a tempered, raised, marked Lord-forged stack before and after, twice, and with the setting off), `curve_powers`, `curve_allies`, one test a gift.
What only he can judge: whether the first swing with a new rank feels big, and whether the gifts look right.

Depends on: `claude/cool-lamport-e3a08a` (D helm 3, compare bars) merged first. Touches the same files as `claude/loot-plan-e6f15f` at the War Anvil (words only).

## 7. Decisions

1. **The ladder:** each weapon rank about 40% over the last; Wildhide at stone, Beastbound at diamond; monsters, powers and allies move with it. Reverses 27 Oct's decision 11. *Yes.*
2. **Each rank does something new:** the five gifts of §4.6, D proved first. *Yes.*
3. **Bosses answer to your weapon's rank** (§4.3). *Yes.*
4. **Armour adds health from C up,** and monsters hit harder to match (§4.4). *Yes.*
5. **Temper and Lord-forged become shares,** never worth a whole rank (§4.5). *Yes.*
6. **Focus steps three times as big** (§4.2). *Yes.*
7. **Vanilla axes cut to one over their sword** (§4.7). *Yes.*
8. **Hale still gives a free Wildhide weapon,** now at a stone sword's strength. *Yes, keep it.*
9. **Old characters:** all gear converts, plus one free Raise (§4.8). *Yes.*
10. **The late game getting safer (§2.8) is left alone for now.** Change the gaps first, play, then decide. *Yes, leave it.*
