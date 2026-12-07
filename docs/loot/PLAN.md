# Worth Opening: the loot plan for AWAKEN and its pack

Session `loot-plan`, branch `claude/loot-plan-e6f15f`, 7 Dec 2026. Approval page: https://claude.ai/artifact/LehfnUoBcFjKx5cirnvvWU
(`docs/loot/page.html`, a private artifact). Status: **approved by Euan, 7 Dec 2026: "all yes, go ahead with the full plan"** (all twelve decisions as recommended;
decision 10, paid paintings, no). Being built on this branch in the stages of §6; SPEC §73 carries the rules as each lands.
Tools used for every number below: `tools/loot/` (`roll.py`, `summ.py`, `pace.py`).

## 1. Understanding and success contract

**What Euan asked (7 Dec, dictated).** Add Lootr and have it count for the chests inside dungeons. A gate chest should
open like a chest, so you see inside and move things to the Satchel by hand. Look at all the loot in the mod and in every
other mod of the pack. Make it possible to stumble on awesome things: weapons, parts of weapons. Give chests a rarity
ladder, with looks to match ("epic horns"), a label when you look at one, and an opening animation that hands you a
special weapon. Work out how that sits beside weapon crafting, which is its own progression, so found valuables are a
separate thing. Then go further than he has thought.

**The job.** Opening a chest should be a small event you look forward to, and now and then a big one you remember.

**Success, as things we can check.**
1. Every chest in the pack pays what its table says. Today 833 of our own tables and 69 of other mods' do not (§2.2).
2. A gate chest opens a screen. You see what is inside, take one thing or all of it, and nothing is lost by accident.
3. Two players at one chest each get their own contents, in gates and in the world.
4. You can tell a chest's grade from its shape before you reach it, and its label tells you when you look at it.
5. At hour 2, hour 10 and hour 50 there is a kind of find that matters to you (§4.2), and none of it replaces the forge.
6. The time between great chests is known and capped (§4.3), and the long gaps are written down, not hidden.
7. Nothing in existing worlds breaks, and each stage can be switched off.

**Keep.** The Satchel and its stake (die and you lose it; Story keeps half), "nothing the gate gives you is lost" (the
2 Nov gate-spoils plan), the forge as the source of weapon power, the rule that a pattern is never in a plain chest,
found-not-told, quiet stretches in the world, voxel shapes on the grid, plain speech, server authority.

**Not this.** Random stat rolls on every item, a loot filter, a shop, daily chests, sky beams over treasure.

## 2. Verified audit and diagnosis

How it was done: `tools/loot/roll.py` opens every loot table 4,000 times and counts what comes out. It reads vanilla's
tables, ours, and each pack mod's table straight from its jar (22 jars, 1,521 tables, none failing to parse but 4). Code-paid
sources were read in the source. Not measured: how often you meet each chest in the world (no census of structures per
kilometre exists yet; Stage 2 starts with one).

### 2.1 Our own loot

| Source | What it pays today | Verdict |
|---|---|---|
| Gate cache (`gates/run/Loot.cache`, `Interactions.openCache`) | 2 to 4 stacks from eight provisions (arrows, beef, bread, XP bottles, torches, golden carrots, pearls, golden apples), essence shards, 1 in 6 a theme material, 5% a Power Core. One click, no screen, straight into the Satchel. The first player to click empties it for everyone. | Boring. Every cache is the same pile. In co-op the second player gets nothing. |
| Elite, twist rewards, treasure rooms | The same table, more rolls, more shards. | Same pile, bigger. |
| Gate Lord (`Loot.boss`, `ArmsSpoils`) | Lord Heart, shards, a core at 50%, and the good part: a Marked weapon (E 60% down to A 15%, pity on the sixth) and that Lord's own forged weapon (35%, certain by the third). | The best loot in the game arrives as a line of text and items dropped into the Satchel. No moment. |
| Elites and Wardens in the world (`MarkedDrops`) | A Marked weapon at 4% and 10%, pity at 25, dropped as a glowing item. | Good idea, rarely seen. |
| Monsters (208 tables) | An essence shard, the creature's own part, theme materials. | Fine. Materials for the forge. Not touched by this plan. |
| Small finds, hoards, relic finds (30 tables) | Meant: emeralds, iron, diamonds by rank, olden building stone 14 to 36. **Really pay one of each** (§2.2). | Broken, and plain even when mended. |
| Living secrets, grotto cache, left-behind supplies (14 tables) | Meant: 3 stacks of currency by rank. **Really pay one of each.** The grotto cache does hold a rope, pitons and a lode map. | Broken. |
| Precursor vault, monolith, ocean lab, sky, spire, halo (new grammar, working) | Core shard, scrap, circuits, a frame module at 4 to 25%, a scanner at 7 to 9%, jet boots 18% in the sky. Climb caches keep a best roll behind a seal for those who climbed. | The one place our chests hold something with a name. Keep, and grade it. |
| Left chests (`LeftChests`, by key) | First unknown early pattern, else one of six old relics, else essence. Once per player. | Good. Already per player. Keep as it is. |

Summed up: outside Gate Lords and precursor sites, **our chests pay currency and materials and nothing with a name**.
The things worth finding (Marked weapons, Lord-forged weapons, pages, patterns, relics) already exist, but they come from
kills, stands and keys, never from opening something.

### 2.2 A fault found on the way: 833 of our loot tables are written in the old grammar

Minecraft 26.3 reads `modifier` and `condition` in a loot table (`LootPool.java`, `LootPoolEntryContainer.java`,
`LootTable.java` in `.ref/src`; every vanilla 26.3 table uses them). Our generators (`tools/content/finds_content.py`
and the block-loot generators) still write 1.21's `functions` and `conditions`. The codec ignores keys it does not know,
so nothing errors: the count is never set and the condition never checked.

- 44 chest and find tables (all of `finds/`, `chests/living/`, `archaeology/living/`, the grotto cache, left-behind
  supplies): every stack is a single item. `finds/hoard_a` was written to pay olden stone 14 to 36 and pays 1.
- 789 block tables: their `conditions` are ignored. What that does to each block's drop (silk touch branches, survives
  explosion) was not traced here; it is outside loot chests and is reported to the manager as a follow-up.

This is read from the game's codec and reproduced in the roller, not yet seen in game. Stage 0 opens with one GameTest
that fails today if the reading is right.

### 2.3 Vanilla and the other mods

| Whose chests | What they really pay | Beside ours |
|---|---|---|
| Vanilla, most (dungeon, mineshaft, pyramid, shipwreck, igloo, village) | Food, ingots, a saddle, the odd enchanted book. | Plain. Enchanted books already turn into our writable pages (SPEC §45). |
| Vanilla, the big ones | End city: about 2 enchanted diamond or iron pieces a chest. Bastion treasure: 1.8 diamond gear and 2 netherite. Ancient city: 0.65 enchanted gear, 0.7 books. Buried treasure: a heart of the sea and a diamond. | Rich, but far and late. Accepted by SPEC §46.5 ("vanilla stays vanilla, quick tools"). |
| Moog's Voyager, Ocean, Bountiful | Mostly food and emeralds. Outliers: `mvs:rare` 1.0 diamond gear a chest, Bountiful `higher_quality_loot` 1.7 diamond gear and 1.3 netherite, ocean captain chests 0.5 diamond gear. | The outliers stand in the overworld near spawn and hand out more than a C-rank forge does. **These undercut us.** |
| The Graveyard | Most chests junk; `large_loot` 0.8 enchanted diamond gear, great crypt 0.4 plus netherite. | Two outliers. |
| Alex's Caves | Its own materials and gear (diving, hazmat, limestone); the witch tower secret 6 diamonds and 1.4 books. | A separate world of its own. Leave. |
| Dungeons and Taverns (ancient city, stronghold) | Close to vanilla's, slightly richer in books. | Leave. |
| Not Enough Trials | Vanilla trial rewards with more variety. | Leave. |
| Hopo ruins and portals, Explorify | Copper and iron gear, golden gear at portals, village-house loot. | Plain. Leave. |
| **Moog's Nether Structures** | 32 of 34 tables are in the old grammar. Its treasure tables list diamond gear and netherite, which now arrive as single unenchanted items with every chance passing. | **Broken in 26.3.** |
| **Formations Overworld** | 34 of 35 tables in the old grammar. | **Broken in 26.3.** |
| BetterNether | 3 tables in the old grammar; `wither_tower` 1 enchanted piece and 1.7 diamonds. | Partly broken. |
| Better Archeology, Little Joys, Naturalist, Ecologics, BOP | Digs and small drops. | Not chests. Left for a later pass. |

Lootr (`lootr-neoforge-26.3-1.25.42.124`, already in the variety profile on the chill-side branch) turns every vanilla
chest, barrel, trapped chest, copper chest, shulker and loot minecart that still holds a loot table into a per-player
one. It can be told to skip dimensions and loot tables by id or by mod id. It does nothing for our gate cache: that is
our own block with no block entity, paid by code.

### 2.4 Diagnosis

1. **Broken tables.** Ours and two mods'. Mend first.
2. **No identity.** Our chests pay piles. The named things come from kills.
3. **No moment.** Even the Lord's weapon arrives as text.
4. **First clicker takes all.** In gates today; in the world until Lootr is in.
5. **Every chest looks the same**, so there is nothing to spot, hope for or remember.
6. **A handful of mod chests pay too much too near spawn**; most pay nothing you would cross a field for.

## 3. Alternatives and recommendation

| | A. Mend and add Lootr | B. One graded chest, named finds (recommended) | C. Our own loot game |
|---|---|---|---|
| What | Fix the grammar, add Lootr, give the gate cache a screen. One chest look. | A: plus five grades of chest with their own shapes in gates and in our places, named finds inside (Marked weapons, weapon parts, pages, heirlooms), the opening moment, the Lord's hoard as a chest, and a list that grades and mends the other mods' chests. | B: plus random properties on all gear, our own per-player system replacing Lootr, new chests in every vanilla structure. |
| Gain | Nothing lost, co-op fair. | Everything he asked for, built on systems that exist. | A loot treadmill. |
| Cost | Small. | Five playable stages. | Very large, and it fights the forge. |
| Risk | Chests stay dull. | Balance of the ladder; needs one census of the world. | Every item becomes a spreadsheet. Duplicates a maintained mod. |

**Recommended: B**, built so that A is its Stage 0 and Stage 1. C is rejected: random stats make crafted weapons feel
worse, and he said crafting is its own progression.

## 4. Behaviour and architecture

### 4.1 The chest ladder

Five grades. Each has a body name for what you see and a familiar word for what it means. The body gets taller and
gains parts with each step, all boxes on the texel grid, no bevels.

| Grade | Name | Shape near | From afar | Label when looked at |
|---|---|---|---|---|
| 1 | Worn Chest, Common | Low, grey wood, iron latch. | A chest. | Worn Chest |
| 2 | Banded Chest, Uncommon | Two bronze bands, round lock. | A chest with a glint. | Banded Chest ◆◆ |
| 3 | Gilded Chest, Rare | Arched lid, gold corners, a lit seam. | The seam shows in the dark from about 16 blocks. | Gilded Chest ◆◆◆ · Rare |
| 4 | Horned Chest, Epic | Two horns rise from the lid ends, a seam that breathes, a low hum within 8 blocks. | The horns break the outline; seam light from about 24 blocks. | Horned Chest ◆◆◆◆ · Epic |
| 5 | Crowned Chest, Legendary | A crown of five tines, a seal shard turning above it, on its own plinth. | The outline is unmistakable; light from about 32 blocks. | Crowned Chest ◆◆◆◆◆ · Legendary |

- **No sky beams, no map markers.** A great chest is seen by its outline and its light, and heard when close. That
  keeps "found, not told" and the quiet stretches.
- **The label** sits above the chest while your crosshair is on it within 5 blocks: name, grade pips, and one status
  line: "Yours to open", "Sealed: ring the bell first", "3 things left", "Emptied", and in a party "Mira has opened hers".
- **Opened is per player.** For you the lid stands ajar and the seam is dark; for a partner who has not opened it, it is
  shut and lit.
- **Great chests are earned.** Every Horned and Crowned chest is sealed by a deed in its place: the room's fight, a
  rune puzzle (today's vault), a climb (today's inner seal), a bell rung, braziers lit. The label names the deed.
- **Sound** is made from Minecraft's own recordings named in `sounds.json` (chest, copper, amethyst resonance, bell), per
  the no-synthetic-dings rule. The hum is one looped real recording, pitched down.

### 4.2 What is inside: found gives identity, the forge gives power

The forge stays the only way to raise a weapon's tier. Chests give the things a forge cannot make.

| Find | Exists? | What it is | Where it now also comes from |
|---|---|---|---|
| Marked weapon | Yes (SPEC §25) | A weapon carrying 1 or 2 of the 48 Marks. Raised at the Forge like any other. | The prize slot of Gilded chests and up, in the chest's place's home style. |
| **Fitting** (weapon part) | **New** | A pommel, guard or wrap carrying one Mark. Fitted at the War Anvil to a weapon you forged: it gains that Mark. One Fitting per forged weapon; fitting a new one destroys the old. Found weapons keep their edge (two Marks, three enchant Rooms). | Banded chests and up. |
| Lord-forged weapon | Yes | One per Gate Lord. Same odds as today. | Rises out of the Lord's hoard chest. |
| Enchantment page | Yes (SPEC §45) | Learned for good. | Gilded and up, as a prize. |
| Pattern | Yes | Unchanged: stands, racks and left chests only. A pattern is never in a chest that rolls. | No change. |
| Frame module, scanner, rope kit | Yes | Unchanged, graded with their chest. | Precursor and climb chests. |
| **Heirloom** | **New, Stage 5** | A named thing with one use outside weapon power, found once per player, never forged. Twelve in the catalogue, six first. Examples: the Old King's Key (opens one sealed chest without its deed, recharged by a Lord kill), the Second Strap (keep your one best Satchel item when you die in a gate, once a gate), the Bellfounder's Ear (great chests hum from twice as far), a collar that lets Aya or Dubu fetch drops. | Crowned chests; 1 in 10 Horned. |
| Currency and materials | Yes | Essence, shards, cores, theme materials, olden stone. | Every grade, growing with it. |

**What "valuable" means.**
- **Hour 2 (rank E).** Your first Marked weapon of any kind, a first Fitting, a relic that changes how you travel. A
  Gilded chest is the event. First Gilded chest is certain in your first gate with a vault.
- **Hour 10 (rank D to C).** The Fitting with the Mark you want on the style you play, a page you lack, a module, the
  Lord's own weapon from its hoard. A Horned chest is the event.
- **Hour 50 (rank A to S).** Two-Mark weapons whose Marks work together, Heirlooms you do not own yet, your first
  Crowned chest and the display of what you found in the Hall of Arms.
- **The twentieth time.** A duplicate Fitting still fits another weapon. Once you own every Heirloom a chest could give,
  its slot pays a two-Mark weapon instead. Nothing ever rolls into "you already have this, here is dust".

**Contents by grade (gate chests; world chests use the same shape with the place's materials).** The prize sits in its
own slot.

| Grade | Stacks | Prize slot |
|---|---|---|
| Worn | 2 to 3 (today's cache roll) | none |
| Banded | 3 to 4, shards doubled | 8% a Fitting |
| Gilded | 4 to 5, core shard chance | always one: Fitting 45%, page 20%, Marked weapon with one Mark 20%, module or relic 15% |
| Horned | 5 to 6, a Power Core at 15% | always one: two-Mark weapon 35%, two Fittings 25%, page 15%, Power Core 15%, Heirloom 10% |
| Crowned | 6 to 8 | two: an Heirloom you lack (else a two-Mark weapon), and one Horned prize |

Today's perks still count: Fortune doubles the stack rolls, the Loot Bonus perk adds one.

### 4.3 Where chests stand, and how long between great ones

A chest's grade is fixed when its place is made, so it looks its part from the start. What is inside is rolled for each
player when they open it, at the place's rank.

**In gates.** Each cache room rolls its grade by gate rank. A vault cache (behind the rune puzzle) is at least Gilded. The
**Lord's hoard is a chest**: when the Lord falls it rises in the arena, Gilded at least, and it holds the Marked
weapon and the Lord's weapon that today drop silently.

| Gate rank | Worn | Banded | Gilded | Horned | Crowned | Hoard Horned | Hoard Crowned |
|---|---|---|---|---|---|---|---|
| E | 70 | 24.7 | 5 | 0.3 | 0 | 12 | 0 |
| D | 65 | 27.5 | 7 | 0.5 | 0 | 14 | 0.5 |
| C | 60 | 29.65 | 9.5 | 0.8 | 0.05 | 16 | 1 |
| B | 55 | 31.8 | 12 | 1.1 | 0.1 | 18 | 1.5 |
| A | 50 | 33.3 | 15 | 1.5 | 0.2 | 20 | 2.5 |
| S | 45 | 34.65 | 18 | 2.0 | 0.35 | 24 | 4 |

(Percent per chest.) **Two quiet rules against bad luck:** after five gates with no Horned or Crowned chest, the sixth
gate's hoard is Horned; after forty gates from rank C with no Crowned chest, the next hoard is Crowned. Neither is
shown to the player.

Simulated over 200,000 gates a rank (`tools/loot/pace.py`), with gate lengths of 18 to 40 minutes by rank:

| Gate rank | Chests a gate | Gilded a gate | A Horned or better: usual wait | Unlucky (1 in 10) | Worst, dice only | Worst with the rule | A Crowned: usual wait | Unlucky | Worst with the rule |
|---|---|---|---|---|---|---|---|---|---|
| E | 9.7 | 1.2 | 5 gates, 1.5 h | 6 gates, 1.8 h | 61 gates | 6 gates | none at E | | |
| D | 9.8 | 1.4 | 4 gates, 1.5 h | 6 gates, 2.2 h | 60 gates | 6 gates | 134 gates, 49 h | 418 gates | no cap at D |
| C | 12.3 | 1.8 | 3 gates, 1.3 h | 6 gates, 2.6 h | 38 gates | 6 gates | 41 gates, 18 h | 41 gates | 41 gates, 18 h |
| B | 12.3 | 2.1 | 2 gates, 1 h | 6 gates, 3 h | 31 gates | 6 gates | 27 gates, 13.5 h | 41 gates, 20 h | 41 gates |
| A | 14.8 | 2.8 | 2 gates, 1.1 h | 5 gates, 2.8 h | 22 gates | 6 gates | 13 gates, 7 h | 41 gates, 23 h | 41 gates |
| S | 14.8 | 3.2 | 2 gates, 1.3 h | 4 gates, 2.7 h | 16 gates | 6 gates | 8 gates, 5 h | 26 gates, 17 h | 41 gates |

The long gaps, said plainly: with dice alone one player in ten at rank E would wait 16 gates (nearly five hours) for a
Horned chest, and somebody would wait 61. The rule caps that at six. A Crowned chest is meant to be rare: about one
every 18 hours of gate play at rank C, and a first one before rank C is a story you tell.

**In the world.** Grade follows the place, and the place's rank follows the region and its distance as today.

| Place | Grade |
|---|---|
| Small finds, left-behind supplies, landmark outer chests | Worn or Banded |
| Living secrets (rank 0 to 5) | Worn up to Gilded |
| Builder's hoards (olden stone) | Banded |
| Grotto cache, precursor vault, monolith, ocean lab | Gilded |
| Sky platform and spire crown: the chest | Gilded; its inner seal (opens to a climb, as today) becomes a Horned prize |
| Halo cache | Horned |
| A monument's heart (60 monuments, 640 blocks apart) | Gilded or Horned by family, each sealed by that monument's own deed; 1 in 12 beyond 3,000 blocks is Crowned |
| Left chests (by key) | Unchanged, their own thing |

Not measured yet: how many of each you pass in an hour of travel. Stage 2 starts with a census over generated land on
CI (`/awaken loot census`), and placement is tuned to these targets: a Gilded chest about every 30 minutes of travel, a
Horned one every 2 to 3 hours, with the longest dry walk reported per seed.

### 4.4 The gate chest screen

Evidence: one click, no screen, first clicker takes all, toast "Cache: N items into your Satchel". Change: a chest
screen in the house glass style (`storage/client` look), with the chest above and your Satchel below.

```
┌──────────────── Gilded Chest ◆◆◆ · Rare ────────────────┐
│                    ┌────┐                               │
│                    │ ★  │  Marked Glaive                │   prize slot (Gilded and up)
│                    └────┘  Thornbite                    │
│  ┌──┬──┬──┬──┬──┬──┬──┬──┬──┐                           │
│  │  │  │  │  │  │  │  │  │  │   the chest: 9 by 2       │
│  ├──┼──┼──┼──┼──┼──┼──┼──┼──┤                           │
│  │  │  │  │  │  │  │  │  │  │                           │
│  └──┴──┴──┴──┴──┴──┴──┴──┴──┘        [ Take all  Space ]│
│  Satchel · 23 stacks            Dying loses the Satchel │
│  ┌──┬──┬──┬──┬──┬──┬──┬──┬──┐                           │
│  │  │  │  │  │  │  │  │  │  │   the last nine you took  │
│  └──┴──┴──┴──┴──┴──┴──┴──┴──┘                           │
└─────────────────────────────────────────────────────────┘
```

176 units wide, 150 tall: it fits the 427 by 240 screen of GUI scale 9 with room on both sides, and every line of text
is measured against 176 (the `ui_text_never_cut` test). The world stays in view, as with the glass chest.

| Trigger | You see | What changes | If it goes wrong | Returns to |
|---|---|---|---|---|
| Use a chest you have not opened | Worn and Banded: the lid swings, the screen is there in a quarter second. Gilded and up: the opening moment (§4.5), then the screen. | Your contents are rolled once from the run's seed, the chest's place and your id, and saved. | Sealed: the label's deed line pulses, the chest answers with a held note, nothing opens. | The screen. |
| Left-click a stack | It flies to the Satchel strip; the slot empties. | Moved on the server in the same tick. | The server refuses a slot that is already empty; the screen redraws from the server's list. | The screen. |
| Right-click a stack | One item goes. | As above. | | The screen. |
| Space, or the Take all button | Everything flies in order, the prize last. | All moved. | | The screen closes itself after the last flight. |
| Hover a slot | The slot lifts, its tooltip opens; a weapon's tooltip compares with the one in your hand. | Nothing. | | |
| E or Escape with things left | The screen closes. The label reads "3 things left". | Nothing. Leftovers stay yours in that chest. | | The world. |
| You are hit while the screen is open | The screen closes at once. | Nothing taken is lost; leftovers stay. | | The fight. |
| You are hit during an opening moment | The moment breaks off, the chest stays shut. | Nothing rolled yet. | | The fight. |
| Use a chest you already opened | The screen at once, no moment. | | | |
| Use a chest you emptied | Label "Emptied"; a soft knock. | | | |
| Two or more players at one chest | Each has their own screen and contents. The lid animates for all on the first open. | Per player. | | |
| You walk out alive (shrine, exit, clear) | The Spoils card lists "From chests you left: 3 things". | **Leftovers in chests you opened are fetched into the payout.** | Full pockets: they are held for you, as the gate-spoils rules already do. | |
| You die | The stake as today. | Leftovers are lost with the Satchel (Story keeps half of both). | | |
| You disconnect | | Rolled contents and what you took are in the run's saved state. | The run ends while you are away: the same rule as walking out or dying, whichever ended it. | On return: the chest as you left it. |

Taking by hand is a pleasure, not a puzzle: the Satchel never refuses (the 2 Nov rule), so Space is always safe.
Unopened chests are simply never seen. Twist rewards and elite rolls keep going straight to the Satchel.

Keep / change / consolidate / remove. Keep: the Satchel, the stake, Held and Claims, the vault puzzle, Fortune and the
Loot Bonus perk, drops flying to the Satchel. Change: one click becomes a screen; first-come becomes per player.
Consolidate: world chests of ours use the same screen with your pockets below instead of the Satchel. Remove: the
"Cache: N items" toast and the Lord's silent hoard.

Reviewed as four people. A new player: the label says what to do, the first Take all is shown once ("Space takes
everything", then never again). A veteran: Space, done in under a second. A partner: her own prize, no race. Someone at
GUI scale 9: nothing cut off, all hover states present.

### 4.5 The moment of a great find

First person, your own arm at its own size, the view held still (`FirstPerson.holdView`), no camera shake.

| Beat | Horned chest, full (2.4 s) | From the fourth of that grade on (0.9 s) |
|---|---|---|
| 1 | Your hand comes down on the lid. The seam's light gathers under it. | Hand and light together. |
| 2 | The horns unlock: each turns outward one step, with a held note built from the chest, copper and amethyst recordings. | The horns snap out. |
| 3 | The lid lifts. Light in the grade's colour spills over your arm. The view eases in a little. | The lid lifts. |
| 4 | The prize rises half a block out of the chest and turns once. Its name is written beside it: "Marked Glaive · Thornbite". | The same. This beat is never cut: it is the point. |
| 5 | The screen opens with the prize in its slot. | The same. |

Gilded: beats 1, 3, 4 in 1.2 s. Crowned: the seal shard above breaks first, the tines open one after another, 3.2 s, and
for the first Heirloom of each kind the big UNLOCKED title (`core.api.Unlocks`). Pressing use again skips to beat 4. A
setting offers Full, Short or Off. In a party the others see the lid, the light and your arm; each has their own moment.

### 4.6 Lootr and the other mods' chests

- **Lootr stays, for every plain chest of vanilla and the other mods.** Decay and refresh off (its defaults). It is told
  to skip the gate dimensions (dimension mod id `awaken`) and, from Stage 2, our own tables (loot table mod id `awaken`),
  which our graded chest handles itself. Until Stage 2 it should skip only `awaken:chests/precursor_spire` and
  `awaken:chests/precursor_sky`, whose inner seal reads the chest's own table; whether Lootr and that seal can share a
  chest is unverified.
- **A list grades and mends the pack** (`data/awaken/loot/pack_tables.json`, made by the audit tool, read at load, ids
  only, none of their files copied). Each table of another mod gets a grade and one treatment:
  - *keep* (the default): untouched.
  - *mend* (69 tables: Moog's Nether, Formations Overworld, three of BetterNether): replaced by a table of ours of the
    same grade and theme, written in the 26.3 grammar. Done with a NeoForge global loot modifier, which exists in 26.3
    (`IGlobalLootModifier`).
  - *temper* (about 12 tables near spawn that hand out diamond or netherite gear by the armful: `mvs:rare`, Bountiful
    `higher_quality_loot`, three ocean captain chests, Graveyard `large_loot`, Moog's Nether treasure): replaced the same
    way, so the chest becomes a Gilded or Horned one of ours with a prize slot, not a free C-rank kit.
- **The stowaway.** Any chest anywhere, vanilla or modded, can carry one thing of ours on top of its own loot: essence
  always likely, a Fitting at 2% in a plain chest up to 15% in a rich one. So a mineshaft cart can surprise you too.
- **Stage 4 gives the rich ones our look.** A chest whose table is graded Gilded or better is swapped for our graded
  chest when its chunk first loads (the same moment Lootr converts), so a tower's treasure room shows its grade from the
  door. Those tables are added to Lootr's skip list by the same generated file, so the two never race.

### 4.7 Existing worlds

- Gates are built per run: every new gate has the new chests from the day a stage ships.
- World chests of ours and promoted mod chests change only where a chest has never been opened; opened ones stay as they
  are. Chunks already generated get their unopened chests swapped when next loaded; a chunk is stamped once scanned.
- New placements (monument hearts, Crowned plinths) appear in new land only.
- Mended tables apply to any chest not yet rolled.
- Nothing a player already owns changes.

### 4.8 Architecture

- **A new module `dev.awaken.loot`** (`LootModule`, `LootClient`), with a public `core.api.LootApi`: `Grade`,
  `placeChest(level, pos, grade, table, facing, deed)`, `contents(player, chest)`, `gradeOf(tableId)`,
  `prize(player, grade, rank, style)`. Gates, finds, monuments and precursor sites call it; it calls `ArmsApi` for
  weapons and Marks and the Satchel through `Spoils`.
- **Blocks.** `awaken:graded_chest` with `grade` 1 to 5 and `facing`; a block entity that does not tick. Light level by
  grade from the block state (0, 0, 3, 6, 9), so Lens and the day lightmap pick it up for free. A renderer draws the lid,
  horns, seam and shard for Gilded and up within 48 blocks; Worn and Banded are plain block models. Unbreakable while
  unopened by anyone in a party's run; in the world it breaks like a chest and drops nothing it has not paid.
- **In gates** the cache keeps its place in the floor plan; `GatePainter` sets a graded chest where it set
  `gate_cache`. The old block and `Loot.cache` stay in code for twist rewards and as the switch-off path.
- **Menu.** A server menu with the chest's per-player list and the Satchel's last nine; every take is checked on the
  server; the client never decides. Payloads with `StreamCodec`s registered by the module.
- **Saved data, all with `schemaVersion` 1.** Chest block entity: grade, table, seed, deed, and per player the rolled
  stacks and a taken bitset. Gate run state: the same per chest position. Player attachment `awaken:loot_record`: gates
  since a Horned chest, gates since a Crowned one, openings seen per grade (for the short moment and the one-time
  hint), Heirlooms owned. Chunk attachment `awaken:loot_scanned`.
- **Loot tables** for every grade in the 26.3 grammar under `data/awaken/loot_table/graded/`, prizes through one loot
  function `awaken:prize`. The generators are fixed to write `modifier` and `condition`.
- **Performance.** No ticking. The chunk scan walks the chunk's block-entity map once (no block scan). Contents are
  rolled on first open, never ahead. The label reuses the crosshair hit the client already has. The hum is one
  positional loop per Horned or Crowned chest in earshot, at most three.
- **Multiplayer.** Per-player contents everywhere, no shared state to race, takes are single-tick moves on the server.
  Party XP and Gentle fights are untouched.
- **Tasks.** Three steps register on the K menu (`core.api.Goals`): open a Gilded chest, fit a Fitting, open a Lord's
  hoard. A Finds page in the Journal lists the grades you have opened, Marks seen and Heirlooms owned. No lists of
  chests to tick off.
- **Commands.** `/awaken loot give|chest <grade>|roll <table>|record|census`.

### 4.9 Tests

One per mechanism, run once at merge: `loot_grammar` (every table of ours parses with its counts; fails today),
`loot_chest_per_player`, `loot_take_one_and_all`, `loot_left_fetched_on_exit`, `loot_lost_on_death`,
`loot_reopen_same_after_relog`, `loot_sealed_until_deed`, `loot_pity_horned`, `loot_pack_tables` (every id in the list
exists when its mod is present), `loot_stowaway`, `loot_scan_once`, `ui_text_never_cut` for the screen at 427 by 240.
The offline roller runs in CI and fails if any table of ours is marked old grammar. Looks: one CI tour with the five
chests in a row by day and night, the screen, and the opening moment frame by frame.

## 5. Concrete demonstrations

On the approval page: the five chests drawn on the pixel grid, near and as far outlines; a gate chest screen you can
click (take one, take all, close with things left, a partner's view); the opening moment as a playable storyboard; the
audit and pacing tables. All outside `src/main`. No paid image generation was used; whether to commission paintings is
decision 10.

## 6. Evaluation and delivery

| Stage | What you can play | Switch |
|---|---|---|
| 0. Mend | Our 833 tables rewritten in the right grammar, the test that guards it, Lootr's skip list, the mend list for the two broken mods. Finds and hoards pay what they were written to pay. | Data only. |
| 1. The gate chest | Graded chests in gates with their shapes and labels, per-player contents, the screen, leftovers fetched, the opening moment, the Lord's hoard chest, Marked weapons and pages as prizes, the bad-luck rules. | `loot.gate_chests` |
| 2. The world's chests | The census, then our own places get graded chests and deeds; the world chest screen. | `loot.world_chests` |
| 3. Fittings | The weapon parts, fitting at the War Anvil, added to the prize tables. | `loot.fittings` |
| 4. The pack's chests | Temper list, the stowaway, promoted looks for rich mod chests. | `loot.pack_tables` |
| 5. Heirlooms | The first six, the Finds page, Hall of Arms display. Its catalogue gets its own short page first. | `loot.heirlooms` |

Each stage is coded whole and tested once at the end. With a switch off the game behaves as before that stage. A graded
chest whose stage is switched off opens as a plain chest holding what it had rolled.

**Risks and unknowns.** The grammar fault is read from the codec, not seen in game (Stage 0's first test settles it).
Lootr beside our climb caches is unverified. Whether a global loot modifier runs on Lootr's rolls is unverified (it
should, since Lootr rolls the table). World pacing has no numbers until the census. Fittings touch the War Anvil's hilt
step and need the Arms owner's eye. Sounds are unheard until played.

## 7. Decisions for Euan

1. **Scope: B, the graded chest with named finds.** Recommended yes.
2. **Five grades named Worn, Banded, Gilded, Horned, Crowned, with Common to Legendary beside them.** Recommended yes.
3. **Take by hand or Space for all; what you leave is fetched when you walk out alive.** Recommended yes. (Other way: left means lost.)
4. **Every player gets their own contents and their own prize**, in gates and in the world. Recommended yes.
5. **Weapon parts are Fittings: one Mark, fitted to a weapon you forged, one per weapon.** Recommended yes.
6. **Horned and Crowned chests are always sealed by a deed.** Recommended yes.
7. **No beams or markers; outline, light and a hum only.** Recommended yes.
8. **The Lord's hoard becomes a chest that rises in the arena.** Recommended yes.
9. **Other mods: mend the broken, temper about twelve that pay too much near spawn, leave the rest, add the stowaway.** Recommended yes.
10. **Paintings of the five chests before building (costs image credits).** Recommended no: the grid drawings on the page set the shapes, and the build's own tour shows them in game.
11. **Opening moment: full the first three times a grade, short after, with a setting.** Recommended yes.
12. **Heirlooms as Stage 5 with their own short page first.** Recommended yes.
