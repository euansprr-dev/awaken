#!/usr/bin/env python3
"""Grades every chest table of vanilla and the pack, and names the ones we mend or temper (SPEC §73.8).

  python3 -I tools/loot/pack_tables.py rolled.json            writes src/main/resources/data/awaken/loot/pack_tables.json
  python3 -I tools/loot/pack_tables.py rolled.json --print    also prints every table with its score

`rolled.json` is roll.py's output: what each table really pays over 4,000 openings. Only ids, grades and treatments are
written; nothing of another mod's files is copied. Run it again when the pack's mods change.

A table's grade comes from what it pays, counted in rough emeralds:
  Worn under 12, Banded 12 to 40, Gilded 40 to 140, Horned from 140. Nothing of another mod's is Crowned.
Its treatment:
  keep    (the default) the table pays what its mod wrote.
  mend    a table still in 1.21's grammar, which 26.3 rolls as single plain items with every chance passing:
          it pays our table of its grade and theme instead.
  temper  another mod's chest that hands out diamond or netherite gear (0.45 pieces a chest or more, netherite counted
          in): it is Gilded and pays our Gilded table instead, so it has a prize of ours and not a kit. Never
          Horned: how often such a place stands is not known here, and a Horned chest is an event.
          Vanilla's own, Alex's Caves' and Dungeons and Taverns' are left as they are (PLAN §2.3).
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
OUT = ROOT / "src/main/resources/data/awaken/loot/pack_tables.json"

BANDED, GILDED, HORNED = 12, 40, 140
TEMPER_GEAR = 0.45
# mods whose chests are not containers of loot, or are ours
NOT_CHESTS = {"awaken", "lootr", "cnk", "littlejoys", "naturalist", "ecologics", "biomesoplenty", "variantsandventures"}
# namespaces whose untyped tables are still chests (their structures name them straight)
STRUCTURES = {"formationsoverworld", "mvs", "mos", "mbs", "nova_structures", "explorify", "graveyard", "betternether",
              "hopo", "alexscaves", "mns", "betterarcheology"}
# first path segments that are never a chest's own table
NOT_A_CHEST = {"entities", "entity", "spawners", "dispensers", "pots", "equipment", "archaeology", "archaelogy",
               "archeology", "gameplay", "explorer_maps", "diggable_block", "vaults", "empty"}
LEFT_ALONE = {"minecraft", "alexscaves", "nova_structures"}
NETHER = {"mns", "betternether"}
SEA = re.compile(r"ocean|atlantis|sunken|ship|raft|pirate|buried|coral|prismarine|underwater|temple/ocean")

GEAR = re.compile(r"_(sword|axe|pickaxe|shovel|hoe|helmet|chestplate|leggings|boots|spear|horse_armor)$"
                  r"|:(bow|crossbow|trident|mace|shield|elytra)$")
MATERIAL = {"netherite": 120, "diamond": 36, "iron": 6, "golden": 5, "chainmail": 6, "stone": 1, "wooden": 1,
            "leather": 2, "copper": 3}
WORTH = {
    "diamond": 8, "diamond_block": 72, "netherite_ingot": 80, "netherite_scrap": 20, "ancient_debris": 20,
    "netherite_upgrade_smithing_template": 60, "emerald": 3, "emerald_block": 27, "gold_ingot": 2, "gold_block": 18,
    "iron_ingot": 1, "iron_block": 9, "enchanted_golden_apple": 60, "golden_apple": 8, "totem_of_undying": 60,
    "heart_of_the_sea": 25, "nether_star": 150, "heavy_core": 80, "saddle": 5, "name_tag": 5, "experience_bottle": 2,
    "ender_pearl": 3, "ender_eye": 6, "golden_carrot": 1, "lapis_lazuli": 0.5, "redstone": 0.3, "shulker_shell": 15,
    "dragon_breath": 6, "blaze_rod": 2, "obsidian": 1, "crying_obsidian": 2, "gilded_blackstone": 2, "quartz": 0.3,
    "amethyst_shard": 0.5, "echo_shard": 10, "disc_fragment_5": 6,
}


def name_of(key):
    base = key.split(" ")[0]
    return base, base.split(":", 1)[1] if ":" in base else base


def worth(key):
    base, name = name_of(key)
    enchanted = "[enchanted]" in key
    if GEAR.search(base):
        v = MATERIAL.get(name.split("_")[0], 8)
        if name in ("trident", "mace"):
            v = 60
        if name == "elytra":
            v = 200
        return v * (1.5 if enchanted else 1)
    if name in WORTH:
        return WORTH[name]
    if name.startswith("music_disc"):
        return 8
    if name.endswith("smithing_template"):
        return 25
    if name == "enchanted_book" or (name == "book" and enchanted):
        return 10
    return 0.15


def score(d):
    return sum(worth(k) * v["avg"] for k, v in d["items"].items())


def rich_gear(d):
    """Diamond and netherite pieces a chest, and netherite itself."""
    n = 0.0
    for k, v in d["items"].items():
        base, name = name_of(k)
        if GEAR.search(base) and name.split("_")[0] in ("diamond", "netherite"):
            n += v["avg"]
        elif name in ("netherite_ingot", "netherite_scrap", "ancient_debris"):
            n += v["avg"]
    return n


def is_chest(tid, d):
    ns, path = tid.split(":", 1)
    if ns in NOT_CHESTS or "error" in d:
        return False
    kind = d.get("kind", "")
    if kind not in ("minecraft:chest", ""):
        return False
    if path.split("/")[0] in NOT_A_CHEST or "/reward" in path or "/pools/" in path or "/vault/" in path:
        return False
    return kind != "" or ns in STRUCTURES or "chest" in path


def is_vault(tid, d):
    """A vault's own table: mended like a chest's when it is broken, never given a stowaway."""
    return d.get("kind") == "minecraft:vault" and tid.split(":", 1)[0] not in NOT_CHESTS


def grade_of(s):
    return 4 if s >= HORNED else 3 if s >= GILDED else 2 if s >= BANDED else 1


def theme_of(tid):
    ns, path = tid.split(":", 1)
    if ns in NETHER or "nether" in path:
        return "nether"
    if SEA.search(path):
        return "sea"
    return "land"


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    rolled = json.load(open(sys.argv[1]))
    show = "--print" in sys.argv
    tables = {}
    counts = {"keep": 0, "mend": 0, "temper": 0}
    for tid in sorted(rolled):
        d = rolled[tid]
        ns = tid.split(":", 1)[0]
        chest, vault = is_chest(tid, d), is_vault(tid, d)
        old = bool(d.get("oldgrammar"))
        if not chest and not (vault and old):
            continue
        s = score(d)
        e = {"grade": grade_of(s)}
        treat = "keep"
        if old:
            treat = "mend"
        elif ns not in LEFT_ALONE and rich_gear(d) >= TEMPER_GEAR:
            treat = "temper"
            e["grade"] = 3
        if treat != "keep":
            e["treat"] = treat
            e["theme"] = theme_of(tid)
        if vault:
            e["grade"] = min(3, e["grade"])
            e["loose"] = True
        # a pack mod's table in Minecraft's own namespace: only there when that mod is
        if ns == "minecraft" and d.get("src") != ["vanilla"]:
            e["pack"] = True
        counts[treat] += 1
        tables[tid] = e
        if show:
            print(f"{s:7.1f} {tid:64s} {e}")
    lines = ",\n".join(f"    {json.dumps(k)}: {json.dumps(v)}" for k, v in tables.items())
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text('{\n  "schemaVersion": 1,\n  "tables": {\n' + lines + "\n  }\n}\n")
    by_grade = [sum(1 for e in tables.values() if e["grade"] == g) for g in (1, 2, 3, 4)]
    print(f"{len(tables)} tables: {counts}; Worn {by_grade[0]}, Banded {by_grade[1]}, Gilded {by_grade[2]}, Horned {by_grade[3]}")
    for tid, e in tables.items():
        if e.get("treat") == "temper":
            print("  temper", tid, e["grade"], e["theme"])


if __name__ == "__main__":
    main()
