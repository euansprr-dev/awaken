#!/usr/bin/env python3
"""The variety mods' data (docs/SPEC.md §14.2): where their lands lie, how many of their places a square kilometre holds,
and which of their creatures stay out.

    python3 -I tools/terrain/variety.py write    writes every file below from the tables (and removes stale ones)
    python3 -I tools/terrain/variety.py check    exits 1 if a written file is stale
    python3 -I tools/terrain/variety.py shares   prints the share of each host land that each new biome takes

Two packs:
    datapacks/variety           always on (dev.awaken.variety.VarietyPacks registers it when one of the mods is there):
                                the creatures that stay out and the places' densities. Its biome tags are the biome
                                table's (tools/terrain/biomes.py, MODDED).
    datapacks/awakened_variety  behind the flag awaken:awakened_variety, so only new worlds change: Lithostitched biome
                                injectors that lay Biomes O' Plenty's and Nyctophobia's lands inside the vanilla land the
                                Awakened Lands leave. Both mods' own placement is off (pack/configs), so the Awakened
                                biomes keep their share.
Stdlib only, deterministic.
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../.."))
PACKS = os.path.join(ROOT, "src/main/resources/datapacks")
ALWAYS, NEW = "variety", "awakened_variety"
BOP, NYCTO = "biomesoplenty", "nyctophobia"

# ---------------------------------------------------------------------------------------------------------------------
# Where the new lands lie. Two noises, each as broad as the Awakened Lands' own (about a kilometre): `land` says where new
# land appears at all, `pick` which of a host's lands it is. A host gives up `share` of what the Awakened Lands left of it;
# its choices are laid along `pick` in the order written, so neighbours in a list are neighbours in the world: keep alike
# lands side by side. An Awakened injector goes first (priority 1000; ours 2000), so it always has its ground.

NOISE = {"amplitude_modifiers": [1.0, 1.0, 0.5], "base_amplitude": 1.0, "base_octave": -10, "octave_count": 3}
# The noise's value at each twentieth of its spread (40 seeds of 24 km; symmetric to 0.001)
QUANTILE = [-9.0, -0.505, -0.396, -0.322, -0.262, -0.210, -0.164, -0.121, -0.079, -0.039, 0.0,
            0.039, 0.079, 0.121, 0.164, 0.210, 0.262, 0.322, 0.396, 0.505, 9.0]
PRIORITY = 2000

# host biomes -> (share, [(biome, weight)])
LANDS = {
    "plains": (["plains", "sunflower_plains"], 0.72, [
        (BOP, "rocky_shrubland", 4), (BOP, "shrubland", 7), (BOP, "prairie", 8), (BOP, "pasture", 9), (BOP, "field", 8),
        (BOP, "overgrown_greens", 8), (BOP, "lavender_field", 9), (BOP, "orchard", 9), (BOP, "mystic_grove", 6), (BOP, "woodland", 8),
        (BOP, "seasonal_forest", 8), (BOP, "pumpkin_patch", 6), (BOP, "maple_woods", 8), (BOP, "origin_valley", 2)]),
    "forest": (["forest", "flower_forest", "birch_forest", "old_growth_birch_forest"], 0.7, [
        (BOP, "mediterranean_forest", 14), (BOP, "woodland", 14), (BOP, "old_growth_woodland", 18), (BOP, "redwood_forest", 18),
        (BOP, "mystic_grove", 10), (BOP, "seasonal_forest", 14), (BOP, "maple_woods", 12)]),
    "dark_forest": (["dark_forest"], 0.7, [
        (BOP, "ominous_woods", 26), (NYCTO, "deep_dark_forest", 24), (NYCTO, "haunted_forest", 24), (BOP, "dead_forest", 14),
        (BOP, "old_growth_dead_forest", 12)]),
    "taiga": (["taiga"], 0.6, [
        (BOP, "forested_field", 16), (BOP, "fir_clearing", 18), (BOP, "coniferous_forest", 20), (BOP, "hot_springs", 10),
        (BOP, "redwood_forest", 16), (NYCTO, "haunted_forest", 10), (BOP, "dead_forest", 10)]),
    "old_taiga": (["old_growth_pine_taiga", "old_growth_spruce_taiga"], 0.55, [
        (BOP, "coniferous_forest", 20), (BOP, "redwood_forest", 45), (BOP, "old_growth_dead_forest", 15), (NYCTO, "burnt_forest", 20)]),
    "snowy_taiga": (["snowy_taiga"], 0.7, [
        (BOP, "snowy_coniferous_forest", 40), (BOP, "auroral_garden", 25), (BOP, "snowy_maple_woods", 35)]),
    "snowy_plains": (["snowy_plains"], 0.65, [
        (BOP, "cold_desert", 14), (BOP, "tundra", 18), (BOP, "muskeg", 16), (BOP, "snowy_fir_clearing", 26), (BOP, "snowblossom_grove", 22),
        (BOP, "wintry_origin_valley", 4)]),
    "savanna": (["savanna", "savanna_plateau"], 0.7, [
        (BOP, "subtropics", 14), (BOP, "lush_savanna", 34), (BOP, "scrubland", 30), (BOP, "dryland", 22)]),
    "desert": (["desert"], 0.55, [
        (BOP, "lush_desert", 35), (BOP, "dryland", 10), (BOP, "wasteland_steppe", 20), (BOP, "wasteland", 17), (BOP, "volcanic_plains", 18)]),
    "jungle": (["jungle"], 0.6, [
        (BOP, "rainforest", 38), (BOP, "rocky_rainforest", 30), (BOP, "fungal_jungle", 32)]),
    "sparse_jungle": (["sparse_jungle"], 0.65, [
        (BOP, "subtropics", 30), (BOP, "tropics", 35), (BOP, "floodplain", 35)]),
    "swamp": (["swamp"], 0.75, [
        (BOP, "moor", 14), (BOP, "bog", 16), (BOP, "marsh", 18), (BOP, "wetland", 18), (BOP, "bayou", 18), (NYCTO, "haunted_lakes", 16)]),
    "mangrove_swamp": (["mangrove_swamp"], 0.6, [
        (BOP, "floodplain", 30), (BOP, "bayou", 40), (NYCTO, "marshlands", 30)]),
    "hills": (["windswept_hills", "windswept_gravelly_hills"], 0.7, [
        (BOP, "jade_cliffs", 26), (BOP, "highland", 40), (BOP, "crag", 22), (NYCTO, "burnt_forest", 12)]),
    "windswept_forest": (["windswept_forest"], 0.5, [
        (BOP, "jade_cliffs", 50), (NYCTO, "haunted_forest", 50)]),
    "meadow": (["meadow"], 0.45, [
        (BOP, "lavender_field", 25), (BOP, "highland", 35), (BOP, "jade_cliffs", 20), (NYCTO, "eroded_haunted_forest", 20)]),
    "stony_peaks": (["stony_peaks"], 0.35, [(BOP, "volcano", 1)]),
    "beach": (["beach"], 0.6, [
        (BOP, "dune_beach", 45), (BOP, "gravel_beach", 40), (NYCTO, "ancient_dead_coral_reef", 15)]),
    "lush_caves": (["lush_caves"], 0.35, [(BOP, "glowing_grotto", 1)]),
    "dripstone_caves": (["dripstone_caves"], 0.35, [(BOP, "spider_nest", 1)]),
}

# ---------------------------------------------------------------------------------------------------------------------
# How many of each place a square kilometre may hold, at most (dev.awaken.variety.Places). Left alone these mods would put
# several hundred small things in every square kilometre of plains; the world has to keep its quiet stretches, so a kind of
# place is rare and the variety comes from how many kinds there are. A number per structure set; a namespace's own is for
# the sets not named. Nothing is ever made denser than its mod has it, and 0 is never.

PER_KM2 = {
    # Moog's Bountiful: props and cottages that stand in every open biome, then each Biomes O' Plenty land's own
    "mbs": 0.3,
    **{f"mbs:{n}": 0.05 for n in (
        "arch_remains big_pale_house_1 big_pool bone_remains building_remains cobweb_stilt_house fire_camp_1 gateway_to_somewhere "
        "leafy_column leafy_fallen_branch libraray lodestone_circle lonely_tower mini_watch_tower pirate_stash_1 stable stone_archway "
        "stone_pillar watch_tower wheat_feild_tall_1 rock_pile").split()},
    "mbs:dead_forest_buildings": 1.5,
    **{f"mbs:{n}": 0.2 for n in "plainsandgrass_campfire plainsandgrass_gold_pile plainsandgrass_house_2 plainsandgrass_pine_cart plainsandgrass_pine_cart_2".split()},
    # Moog's Voyager: about sixty kinds stand anywhere in the overworld
    "mvs": 0.06,
    "mvs:floating_islands": 0, "mvs:large_floating_island": 0,
    **{f"mvs:{n}": 0.03 for n in "bench haystack pile horse_campsite small_oak_lantern dead_tree_oak small_tower_well other_wells".split()},
    **{f"mvs:{n}": 0.25 for n in (
        "ocean_tower small_ship beach_bar desert_house desert_pump jungle_tower medium_igloo_1 medium_igloo_2 small_igloo snowy_dog_hut "
        "snowy_fossil small_swamp_house mud_brick_house_1 mushroom_statue mushroom_well large_mushroom bee_dome big_oak_tree flower_hole "
        "fox_hut lecturn_garden small_pillager_tower red_tower nether_devil nether_well").split()},
    # Moog's Ocean and Nether
    "mos": 0.35,
    "mns": 0.35,
    # Explorify: real places, each spaced like a village
    "explorify": 0.45, "explorify:supply_caches": 0.6, "explorify:end_shipwrecks": 3.4, "explorify:black_spirals": 1.0, "explorify:ruins": 0.8,
    # The Graveyard
    "graveyard": 0.5, "graveyard:small_grave_structure": 0.6, "graveyard:overrun_villages": 0.25, "graveyard:medium_graveyard_structure": 0.35,
    "graveyard:ruins_structure": 0.4, "graveyard:small_graveyard_structure": 0.35, "graveyard:crypt_structure": 4.0,
    "graveyard:memorial_tree_structure": 1.5,
    # Formations: its small set holds twenty-seven kinds
    "formationsoverworld:uncommon": 1.2, "formationsoverworld:rare": 0.4, "formationsoverworld:rafts": 0.6,
    # Better Archeology: dig sites and bones under the grass
    "betterarcheology:archeology_sites": 0.5, "betterarcheology:fossil_sites": 1.0, "betterarcheology:underwater_ruins": 3.0,
    # Ecologics, Crop & Kettle, HopoBetter
    "ecologics:desert_ruins": 1.0,
    "cnk": 0.6,
    "hopo:underwater_small_ruins": 8.0, "hopo:underwater_warm_small_ruins": 8.0, "hopo:underwater_fossils": 3.0, "hopo:underwater_city": 0.5,
    "hopo:piglin_ruin": 1.0,
    # Underground, where a place has to be dug or walked to: these may be closer together
    "decubed_dungeons:dungeons": 24.0, "decubed_dungeons:ruins": 3.0,
    "notenoughtrials:trial_safehouse": 4.0, "notenoughtrials:trial_safehouse_nether": 2.0,
    "alexscaves:underground_cabin": 12.0,
    # BetterNether
    "betternether": 1.2, "betternether:pillars": 4.0, "betternether:mega_lava_lake": 3.0,
}

# ---------------------------------------------------------------------------------------------------------------------
# The creatures that stay out: doubles of ours (Naturalist's deer, bears, boar, duck and insects, Little Joys' fallen stars)
# and the ones that don't move like the rest of the world (SPEC §14.2, the animation bar).

OFF = {
    "naturalist": "bear black_bear boar butterfly caterpillar deer dragonfly duck firefly",
    "ecologics": "coconut_crab penguin squirrel",
    "betternether": "firefly flying_pig hydrogen_jellyfish jungle_skeleton naga",
    "graveyard": "nightmare reaper wraith",
    "littlejoys": "fallen_star",
}


def quantile(q):
    """The noise value that a share q of the world lies under."""
    x = min(max(q, 0.0), 1.0) * 20
    i = min(int(x), 19)
    return round(QUANTILE[i] + (QUANTILE[i + 1] - QUANTILE[i]) * (x - i), 3)


def need(mod):
    return [{"type": "neoforge:mod_loaded", "modid": mod}]


def meta(text, flag=None):
    out = {"features": {"enabled": [f"awaken:{flag}"]}} if flag else {}
    return {**out, "pack": {"description": text, "max_format": 121, "min_format": 121}}


def density(noise):
    return {"type": "minecraft:cache", "input": {"type": "minecraft:noise", "noise": f"awaken:variety/{noise}", "shift_x": "minecraft:shift_x",
                                                 "shift_z": "minecraft:shift_z", "xz_scale": 1.0, "y_scale": 0.0}}


def outputs():
    """Every file this script writes: path under datapacks/ -> JSON."""
    out = {f"{ALWAYS}/pack.mcmeta": meta("Awaken's side of the variety mods: creatures, places and biome tags"),
           f"{NEW}/pack.mcmeta": meta("Awakened Variety: the variety mods' lands among Awaken's (new worlds only)", NEW)}
    for noise in ("land", "pick"):
        out[f"{NEW}/data/awaken/worldgen/noise/variety/{noise}.json"] = NOISE
        out[f"{NEW}/data/awaken/worldgen/density_function/variety/{noise}.json"] = density(noise)
    for host, (biomes, share, choices) in LANDS.items():
        total, at = sum(w for _, _, w in choices), 0
        for k, (mod, biome, w) in enumerate(choices):
            lo, hi = at / total, (at + w) / total
            at += w
            params = {"awaken:variety/land": {"min_inclusive": quantile(1 - share)}}
            pick = {}
            if k > 0:
                pick["min_inclusive"] = quantile(lo)
            if k < len(choices) - 1:
                pick["max_inclusive"] = quantile(hi)
            if pick:
                params["awaken:variety/pick"] = pick
            targets = [f"minecraft:{b}" for b in biomes]
            out[f"{NEW}/data/awaken/lithostitched/biome_injector/variety/{host}/{biome}.json"] = {
                "neoforge:conditions": need(mod), "type": "lithostitched:replace_partially", "dimension": "minecraft:overworld",
                "priority": PRIORITY, "targets": targets if len(targets) > 1 else targets[0], "replacement": f"{mod}:{biome}", "parameters": params}
    out[f"{ALWAYS}/data/awaken/tags/entity_type/variety/off.json"] = {
        "values": [{"id": f"{mod}:{n}", "required": False} for mod, names in OFF.items() for n in names.split()]}
    out[f"{ALWAYS}/data/awaken/neoforge/biome_modifier/variety/off.json"] = {
        "type": "neoforge:remove_spawns", "biomes": {"type": "neoforge:any"}, "entity_types": "#awaken:variety/off"}
    out[f"{ALWAYS}/data/awaken/variety/places.json"] = {"per_km2": dict(sorted(PER_KM2.items()))}
    return out


def owned(rel):
    """Files this script owns: both packs but the biome table's tags."""
    return rel.startswith((ALWAYS + "/", NEW + "/")) and "/tags/worldgen/biome/" not in rel


def problems():
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import biomes
    rows = {r.id for r in biomes.MODDED}
    placed = {f"{mod}:{b}" for _, _, choices in LANDS.values() for mod, b, _ in choices}
    errs = [f"{b} is placed but has no row in biomes.py MODDED" for b in sorted(placed - rows)]
    errs += [f"{b} has a row in biomes.py MODDED but is placed nowhere" for b in sorted(rows - placed) if b.startswith((BOP, NYCTO))]
    hosts = [b for biomes_, _, _ in LANDS.values() for b in biomes_]
    errs += [f"host {b} is in two groups" for b in sorted(set(hosts)) if hosts.count(b) > 1]
    errs += [f"host {b} is no vanilla overworld biome" for b in hosts if b not in biomes.VANILLA]
    return errs


def main(mode):
    if mode == "shares":
        for host, (biomes, share, choices) in LANDS.items():
            total = sum(w for _, _, w in choices)
            print(f"{host:16} {share:4.0%}  " + ", ".join(f"{b} {share * w / total:.1%}" for _, b, w in choices))
        return
    errs = problems()
    want = {p: json.dumps(v, indent=2) + "\n" for p, v in outputs().items()}
    have = {os.path.relpath(os.path.join(dp, f), PACKS) for pack in (ALWAYS, NEW) for dp, dn, fn in os.walk(os.path.join(PACKS, pack)) for f in fn}
    extra = sorted(p for p in have if owned(p) and p not in want)
    stale = sorted(p for p, t in want.items() if p not in have or open(os.path.join(PACKS, p)).read() != t)
    if mode == "write":
        for p in stale:
            os.makedirs(os.path.dirname(os.path.join(PACKS, p)), exist_ok=True)
            with open(os.path.join(PACKS, p), "w") as f:
                f.write(want[p])
        for p in extra:
            os.remove(os.path.join(PACKS, p))
        print(f"variety: {len(want)} files ({len(stale)} written, {len(extra)} removed)")
    else:
        errs += [f"stale: {p} (run tools/terrain/variety.py write)" for p in stale] + [f"not the table's: {p}" for p in extra]
        if not errs:
            print(f"variety: {len(want)} files up to date")
    for e in errs:
        print("variety.py: " + e, file=sys.stderr)
    if errs:
        sys.exit(1)


if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] not in ("write", "check", "shares"):
        sys.exit(__doc__)
    main(sys.argv[1])
