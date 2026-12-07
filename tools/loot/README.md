# tools/loot: what every chest in the pack really pays

Offline, no game needed. Used for docs/loot/PLAN.md (7 Dec 2026).

- `python3 -I roll.py rolled.json` opens every loot table 4,000 times: vanilla's (`.ref/assets`), ours (`src/main/resources/data`)
  and each pack mod's (read straight from its jar in `/Volumes/MEDIA/variety-scan`, nothing unpacked). It reads tables the way
  Minecraft 26.3 does: `modifier` and `condition`, never the 1.21 `functions` and `conditions`. A table still written the old
  way is marked `oldgrammar`, and it rolls as the game would roll it: single items, no enchantments, every chance passing.
- `ROLLED=rolled.json python3 -I summ.py '<regex or src=name>' [show]` prints a table's gear, books, diamonds and top items.
- `python3 -I pace.py pace.json` is the pacing of the chest ladder in gates: gates and hours between great chests by gate
  rank, with and without the pity rules (PLAN §4.3).

- `python3 -I pack_tables.py rolled.json [--print]` grades every chest table of vanilla and the pack from what it pays and
  names the ones we mend or temper (SPEC §73.8); it writes `src/main/resources/data/awaken/loot/pack_tables.json`, ids only.
- `python3 -I graded_tables.py [check /Volumes/MEDIA/Awaken/.ref/assets]` writes our fifteen graded tables
  (`data/awaken/loot_table/graded/`), which pay in place of a mended or tempered table.

`rolled.json` is not committed: it is derived from other mods' files. Run `roll.py` and `pack_tables.py` again when the
pack's mods change.
