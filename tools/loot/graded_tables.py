#!/usr/bin/env python3
"""Writes our graded chest tables (SPEC §73.8): data/awaken/loot_table/graded/<grade>_<theme>.json, in 26.3's grammar.

  python3 -I tools/loot/graded_tables.py            write the fifteen tables
  python3 -I tools/loot/graded_tables.py check DIR  also check every item named against DIR (.ref/assets)

A chest of another mod that we mend or temper pays one of these: materials of its land, never gear (the forge makes
power; a chest's named things are its prize, which the chest adds itself). Stacks by grade, before the essence and the
prize a graded chest adds: Worn 2 to 3, Banded 3 to 4, Gilded 4 to 6, Horned 6 to 7, Crowned 7 to 10.
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
OUT = ROOT / "src/main/resources/data/awaken/loot_table/graded"
GRADES = {1: "worn", 2: "banded", 3: "gilded", 4: "horned", 5: "crowned"}

# rolls of each pool by grade: (staples, valuables, rare); a rare roll below 1 is a chance
ROLLS = {
    1: ((2, 3), (0, 0), 0),
    2: ((2, 3), (1, 1), 0.10),
    3: ((2, 3), (2, 2), 0.35),
    4: ((2, 3), (3, 3), 1),
    5: ((3, 4), (3, 4), 2),
}
# how far a stack's count stretches with the grade
STRETCH = {1: 1.0, 2: 1.0, 3: 1.5, 4: 1.5, 5: 2.0}

# (item, weight, least, most[, from grade])
THEMES = {
    "land": {
        "staples": [
            ("minecraft:bread", 14, 2, 4), ("minecraft:apple", 8, 1, 3), ("minecraft:coal", 12, 2, 6),
            ("minecraft:iron_ingot", 12, 1, 4), ("minecraft:iron_nugget", 8, 3, 9), ("minecraft:copper_ingot", 8, 2, 6),
            ("minecraft:arrow", 10, 4, 12), ("minecraft:torch", 8, 4, 10), ("minecraft:string", 6, 2, 5),
            ("minecraft:bone", 6, 2, 5), ("minecraft:leather", 6, 1, 4), ("minecraft:paper", 5, 2, 6),
        ],
        "valuables": [
            ("minecraft:gold_ingot", 12, 1, 4), ("minecraft:emerald", 10, 1, 4), ("minecraft:lapis_lazuli", 8, 3, 8),
            ("minecraft:redstone", 8, 3, 8), ("minecraft:amethyst_shard", 6, 2, 5), ("minecraft:book", 6, 1, 3),
            ("minecraft:experience_bottle", 6, 1, 4), ("minecraft:golden_carrot", 6, 2, 5),
            ("minecraft:saddle", 3, 1, 1), ("minecraft:name_tag", 3, 1, 1), ("minecraft:ender_pearl", 3, 1, 2),
            ("awaken:olden_stone", 6, 4, 10), ("awaken:olden_bronze", 4, 2, 5),
        ],
        "rare": [
            ("minecraft:diamond", 10, 1, 2), ("minecraft:golden_apple", 8, 1, 1), ("minecraft:obsidian", 5, 2, 4),
            ("minecraft:diamond", 6, 2, 4, 4), ("minecraft:emerald_block", 3, 1, 1, 4),
        ],
    },
    "nether": {
        "staples": [
            ("minecraft:gold_nugget", 14, 4, 12), ("minecraft:quartz", 12, 3, 8), ("minecraft:nether_wart", 8, 2, 6),
            ("minecraft:cooked_porkchop", 8, 2, 4), ("minecraft:magma_cream", 6, 1, 3),
            ("minecraft:glowstone_dust", 8, 3, 8), ("minecraft:soul_sand", 5, 2, 5), ("minecraft:bone", 6, 2, 5),
            ("minecraft:coal", 8, 2, 6), ("minecraft:obsidian", 6, 1, 3), ("minecraft:spectral_arrow", 6, 4, 10),
            ("minecraft:iron_nugget", 6, 3, 9),
        ],
        "valuables": [
            ("minecraft:gold_ingot", 14, 2, 6), ("minecraft:blaze_rod", 8, 1, 3), ("minecraft:crying_obsidian", 8, 1, 3),
            ("minecraft:gilded_blackstone", 8, 2, 5), ("minecraft:ghast_tear", 4, 1, 1),
            ("minecraft:ender_pearl", 5, 1, 2), ("minecraft:golden_carrot", 6, 2, 5),
            ("minecraft:experience_bottle", 6, 1, 4), ("minecraft:gold_block", 4, 1, 1),
        ],
        "rare": [
            ("minecraft:diamond", 10, 1, 3), ("minecraft:golden_apple", 8, 1, 1), ("minecraft:netherite_scrap", 4, 1, 1, 3),
            ("minecraft:netherite_scrap", 6, 1, 2, 4), ("minecraft:ancient_debris", 4, 1, 1, 4),
        ],
    },
    "sea": {
        "staples": [
            ("minecraft:cooked_cod", 12, 2, 4), ("minecraft:dried_kelp", 8, 3, 8), ("minecraft:prismarine_shard", 10, 2, 6),
            ("minecraft:prismarine_crystals", 8, 2, 5), ("minecraft:paper", 6, 2, 6), ("minecraft:string", 6, 2, 5),
            ("minecraft:iron_nugget", 8, 3, 9), ("minecraft:iron_ingot", 10, 1, 4), ("minecraft:coal", 8, 2, 6),
            ("minecraft:ink_sac", 5, 1, 3), ("minecraft:sea_pickle", 4, 1, 3), ("minecraft:compass", 3, 1, 1),
        ],
        "valuables": [
            ("minecraft:gold_ingot", 12, 1, 4), ("minecraft:emerald", 10, 1, 4), ("minecraft:lapis_lazuli", 8, 3, 8),
            ("minecraft:nautilus_shell", 5, 1, 1), ("minecraft:turtle_scute", 4, 1, 2), ("minecraft:sponge", 4, 1, 1),
            ("minecraft:sea_lantern", 5, 1, 3), ("minecraft:experience_bottle", 6, 1, 4),
            ("minecraft:pufferfish", 3, 1, 1),
        ],
        "rare": [
            ("minecraft:diamond", 10, 1, 2), ("minecraft:golden_apple", 8, 1, 1), ("minecraft:nautilus_shell", 5, 1, 2),
            ("minecraft:diamond", 6, 2, 4, 4), ("minecraft:heart_of_the_sea", 3, 1, 1, 4),
        ],
    },
}


def count(lo, hi, stretch):
    lo, hi = max(1, round(lo * stretch)), max(1, round(hi * stretch))
    return lo if lo == hi else {"type": "minecraft:uniform", "min": lo, "max": hi}


def entries(rows, grade, stretch):
    out = []
    for row in rows:
        item, weight, lo, hi = row[:4]
        if grade < (row[4] if len(row) > 4 else 1):
            continue
        e = {"type": "minecraft:item", "name": item, "weight": weight}
        c = count(lo, hi, stretch if hi > 1 else 1.0)
        if c != 1:
            e["modifier"] = {"type": "minecraft:set_count", "count": c}
        out.append(e)
    return out


def rolls(lo, hi):
    return lo if lo == hi else {"type": "minecraft:uniform", "min": lo, "max": hi}


def table(theme, grade):
    spec, (staples, valuables, rare) = THEMES[theme], ROLLS[grade]
    stretch = STRETCH[grade]
    pools = [{"rolls": rolls(*staples), "entries": entries(spec["staples"], grade, stretch)}]
    if valuables[1] > 0:
        pools.append({"rolls": rolls(*valuables), "entries": entries(spec["valuables"], grade, stretch)})
    if rare:
        pool = {"rolls": max(1, int(rare)), "entries": entries(spec["rare"], grade, 1.0)}
        if rare < 1:
            pool["condition"] = {"type": "minecraft:random_chance", "chance": rare}
        pools.append(pool)
    return {"type": "minecraft:chest", "pools": pools}


def items():
    return sorted({row[0] for spec in THEMES.values() for rows in spec.values() for row in rows})


def main():
    if len(sys.argv) > 2 and sys.argv[1] == "check":
        ref = Path(sys.argv[2])
        missing = [i for i in items() if i.startswith("minecraft:")
                   and not (ref / "assets/minecraft/items" / (i.split(":")[1] + ".json")).exists()]
        if missing:
            raise SystemExit("not items of this Minecraft: " + ", ".join(missing))
    OUT.mkdir(parents=True, exist_ok=True)
    for theme in THEMES:
        for grade in GRADES:
            (OUT / f"{grade}_{theme}.json").write_text(json.dumps(table(theme, grade), indent=2) + "\n")
    print(f"{len(THEMES) * len(GRADES)} tables in {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
