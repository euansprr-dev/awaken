#!/usr/bin/env python3
"""The variety mods' data (docs/SPEC.md §14.2): where their lands lie, how many of their places a square kilometre holds,
and which of their creatures stay out.

    python3 -I tools/terrain/variety.py write    writes every file below from the tables (and removes stale ones)
    python3 -I tools/terrain/variety.py check    exits 1 if a written file is stale
    python3 -I tools/terrain/variety.py shares   prints the share of each host land that each new biome takes

Two packs:
    datapacks/variety           always on (dev.awaken.variety.VarietyModule registers it; a line for a mod that
                                isn't there does nothing):
                                the creatures that stay out and the places' densities. Its biome tags are the biome
                                table's (tools/terrain/biomes.py, MODDED).
    datapacks/awakened_variety  behind the flag awaken:awakened_variety, so only new worlds change: Lithostitched biome
                                injectors that lay Biomes O' Plenty's and Nyctophobia's lands inside the vanilla land the
                                Awakened Lands leave. Both mods' own placement is off (pack/variety), so the Awakened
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

# The Graveyard's dead haunt its own places and nowhere else: the wild's nights are ours (the Hollowed, the forms).
PLACES_ONLY = {"graveyard": "acolyte corrupted_evoker corrupted_pillager corrupted_vindicator ghoul revenant skeleton_creeper tormented_villager"}

# Grazers that run in the wild's herds where their land has them (SPEC §41.2, Herds), and the very big ones among them, which
# stand a few together.
HERDS = {"naturalist": "capybara elephant giraffe mammoth ostrich rhino zebra"}
HERDS_LARGE = {"naturalist": "elephant giraffe mammoth rhino"}
# Hunters that trail a herd in their own land, where ours and wolves would have (SPEC §41.2), and the animals that carry their
# land's level like our own wild kin (SPEC §21.10): they keep their own way of fighting.
PACK_HUNTERS = {"naturalist": "lion"}
LEVELLED = {"naturalist": HERDS["naturalist"] + " alligator hippo komodo_dragon lion tiger"}

# ---------------------------------------------------------------------------------------------------------------------
# The haunted lands' mist. Nyctophobia draws its own over the near chunks only (off in pack/variety), so Far Sight's land stood
# clear behind it. As the biome's own fog it blends at the edges, and Lens and Far Sight both know it: under about 200 blocks
# Far Sight never thins it. Shares of the plain distances (1024 for fog).

MIST = {"haunted_forest": 0.13, "eroded_haunted_forest": 0.16, "haunted_lakes": 0.12, "marshlands": 0.18, "burnt_forest": 0.3}

# ---------------------------------------------------------------------------------------------------------------------
# A home furnished from these mods (SPEC §14.2, §28: RoomScanner): Dawn of Time's furniture, Better Archeology's fossils and
# vases, and Macaw's furniture cut from Biomes O' Plenty's woods. Blocks, by what the room reading takes them for.

DOT, ARCH, MCWBOP = "dawnoftimebuilder", "betterarcheology", "mcwbiomesoplenty"
MCW_WOODS = "dead empyreal fir hellbark jacaranda magic mahogany maple palm pine redwood umbran willow".split()


def mcw(*pieces):
    return " ".join(f"{s}{w}_{p}" for w in MCW_WOODS for s in ("", "stripped_") for p in pieces)


HOME = {
    "seats": {DOT: "birch_couch birch_footstool spruce_legless_chair waxed_oak_chair white_cushion",
              MCWBOP: mcw("chair", "modern_chair", "stool_chair", "striped_chair")},
    "tables": {DOT: "spruce_low_table waxed_oak_table",
               MCWBOP: mcw("coffee_table", "covered_desk", "desk", "end_table", "glass_table", "modern_desk", "table")},
    "lights": {DOT: "candlestick iron_fancy_lantern paper_lamp plastered_stone_cresset red_paper_lantern red_round_paper_lantern "
                    "stone_lantern waxed_oak_chandelier"},
    "fires": {DOT: "fireplace irori_fireplace limestone_fireplace stone_bricks_fireplace stone_oven"},
    "rugs": {DOT: "persian_carpet_delicate_red persian_carpet_red small_tatami_mat tatami_mat"},
    "planters": {DOT: "big_flower_pot ikebana_flower_pot marble_big_flower_pot"},
    "keepsakes": {DOT: "feathered_serpent_sculpture limestone_gargoyle marble_statue_mars paper_folding_screen",
                  ARCH: "chicken_fossil creeper_fossil growth_totem guardian_fossil ocelot_fossil radiance_totem sheep_fossil "
                        "vase vase_creeper vase_green villager_fossil wolf_fossil"},
}

# ---------------------------------------------------------------------------------------------------------------------
# The kinds of place (SPEC §14.2): several hundred structures, told apart the way a person would. The first of each kind a
# player walks up to is a discovery. First match wins, over "namespace:path"; a place with no kind (a lamp post, a log pile,
# a single tree) is just part of the land.

PLAIN = ("mbs:*_patch* mbs:log_pile_* mbs:*_lamp* mbs:dead_wood_logs mbs:dead_tree* mbs:*stumps mbs:pine_tree mbs:rock_pile mbs:leafy_* "
         "mbs:fallen_dead_tree mbs:stone_pillar mbs:big_pool mvs:*_lantern mvs:*_log_pile mvs:dead_tree_* mvs:oak_tree mvs:birch_tree mvs:spruce_tree "
         "mvs:acacia_tree mvs:cherry_tree mvs:dark_oak_tree mvs:jungle_tree mvs:jungle_palm_tree mvs:boulder mvs:stone_rock mvs:bench mvs:pile mvs:paths "
         "mvs:haystack mvs:small_oak_pond mvs:mushroom_pond mvs:flower_hole mvs:duck mvs:floating_islands mvs:large_floating_island mvs:lamp_chest "
         "mvs:out_house mos:ocean_decor mos:magma_block_ravine formationsoverworld:cobble_hole formationsoverworld:log_spikes "
         "formationsoverworld:stone_ore_spikes formationsoverworld:ice_spire graveyard:dead_tree explorify:guide_post_* mns:lava_pool mns:warped_pool "
         "mns:leafy_rubble mns:very_small_* mns:soul_fire betternether:mega_lava_lake betternether:pillars alexscaves:acid_pit alexscaves:cake_cave "
         "alexscaves:dino_bowl alexscaves:ferrocave alexscaves:ocean_trench alexscaves:forlorn_canyon alexscaves:volcano alexscaves:donut_arch "
         "alexscaves:soda_bottle hopo:underwater/underwater_fossils").split()

KINDS = [
    # the Nether's and the End's first, since their names are like the overworld's
    ("nether_fortress", "A fortress in the Nether", "Whoever held it is long gone. What they were guarding may not be",
     "mns:mega_fortress mns:*_arena mns:nether_tower mns:copper_tower betternether:nether_city betternether:pyramid betternether:jungle_temples mns:warped_dome"),
    ("nether_house", "A house in the Nether", "Someone tried to live down here",
     "mns:*house* mvs:warped_house mvs:large_warped_tower mns:crimson_forge mns:nether_wart_farm mns:train mns:grave_yard betternether:gardens"),
    ("nether_ruin", "A ruin in the Nether", "Old brick and blackstone. Look for what's left in the corners",
     "mns:* betternether:* hopo:portal/nether/* mvs:nether_devil mvs:nether_well mvs:crimson_enchanting_table notenoughtrials:trial_safehouse_nether"),
    ("end_ship", "A ship in the End", "It sailed a long way past the edge of the map", "explorify:end_shipwreck"),
    # under the water
    ("sunken_ship", "A sunken ship", "Her hold may still be shut. Bring a way to breathe", "mos:ship_wreck_* mos:sunken_ship"),
    ("drowned_city", "A drowned city", "Whole streets of it, under the water", "mos:ruins_atlantis mos:atlantis_tribune hopo:underwater/underwater_city mos:ruined_castle"),
    ("sea_bones", "Bones on the sea floor", "Whatever it was, it was bigger than a ship", "mos:*skeleton"),
    ("drowned_ruin", "A drowned ruin", "The sea came up, or the land went down", "mos:ruined_* mos:*temple mos:*archway mos:conduit_arch mos:underwater_* mos:prismarine_dog_statue "
     "hopo:underwater/* betterarcheology:underwater_* alexscaves:abyssal_ruins mvs:prismarine_house_*"),
    ("drifting_ship", "A ship with nobody aboard", "The sails are up and nobody's at the wheel", "mos:long_ship mos:*_ship mos:hauling_ship_1 mos:ship_small mvs:small_ship"),
    ("raft", "An empty raft", "Somebody got this far and no further", "mos:wanderer_raft formationsoverworld:raft"),
    # under the ground
    ("tomb", "A sealed tomb", "The door was meant to stay shut", "decubed_dungeons:*_tomb betterarcheology:catacombs graveyard:crypt graveyard:lich_prison betterarcheology:tumulus_grassy"),
    ("dungeon", "A buried dungeon", "Somebody built this down here and filled it", "decubed_dungeons:* explorify:black_spiral notenoughtrials:vertical_trial_chambers"),
    ("safehouse", "A safehouse under the ground", "A door, a bed and a chest. Somebody meant to come back", "notenoughtrials:trial_safehouse alexscaves:underground_cabin"),
    ("sweet_town", "A gingerbread town", "It's all real gingerbread. Somebody baked the houses", "alexscaves:gingerbread_town alexscaves:licowitch_tower"),
    ("forlorn_bridge", "A bridge in the dark", "It's a long way across, and a longer way down", "alexscaves:forlorn_bridge"),
    # the dead's
    ("dead_village", "An overrun village", "The people who lived here died, and then got up again", "graveyard:overrun_* mbs:dead_house_* mbs:dead_wood_church mbs:dead_wood_smiths mbs:dead_big_house_1"),
    ("haunted_house", "A haunted house", "The lamps are lit and nobody lives here", "graveyard:haunted_house mbs:cobweb_stilt_house"),
    ("graveyard", "A graveyard", "Somebody looked after these once", "graveyard:*graveyard* graveyard:*_grave graveyard:ruins graveyard:altar graveyard:memorial_tree mbs:grave_yard "
     "mbs:sacrafice_grounds formationsoverworld:graveyard explorify:mausoleum betterarcheology:villager_grave graveyard:giant_mushroom mvs:gallows"),
    # the overworld's
    ("railway", "A railway going nowhere", "The rails just stop", "mvs:railway mvs:mine_with_campsite mbs:dead_wood_train_tracks mbs:dead_wood_ghost_train"),
    ("well", "An old well", "The water's still good. Look down before you lean on it", "mvs:*well* mbs:*well* formationsoverworld:well mvs:desert_pump"),
    ("fountain", "A dry fountain", "Water ran here once", "mvs:stone_fountain formationsoverworld:fountain"),
    ("cache", "A hidden stash", "Somebody meant to come back for it", "explorify:supply_cache/* mbs:*gold_pile* mbs:pirate_stash_1 mos:buried_treasure"),
    ("camp", "An empty camp", "The ashes are cold, but they left in a hurry", "*:*camp* *:*archeologist_camp*"),
    ("cart", "A cart left on the road", "One wheel's off. Check the back", "mvs:cart mvs:*_cart mvs:large_cart_* mbs:*cart* formationsoverworld:wagon"),
    ("stall", "An empty market stall", "The awning's still up", "mvs:*_stall mvs:beach_bar explorify:tavern"),
    ("farm", "A farm gone wild", "The fields are still growing on their own", "explorify:farmstead mvs:barn mvs:windmill mvs:wooden_wheat_farm mvs:wheat_grain_bin mvs:horse_pen mvs:shed mvs:fox_hut "
     "mvs:bee_dome mbs:stable mbs:*wheat* formationsoverworld:farmland_field"),
    ("fizz_hut", "Fizz's hut", "Fizz is a frog in a fez, and he'll trade with you", "cnk:fizz_hut_*"),
    ("witch_hut", "A witch's hut", "Something in the pot is still warm", "formationsoverworld:witch_tower formationsoverworld:mushroom_hut explorify:mangrove_hut mvs:small_swamp_house mvs:mushroom_* "
     "mvs:large_mushroom nyctophobia:mushroom_structure"),
    ("igloo", "An igloo", "It's warmer inside than you'd think", "mvs:*igloo* formationsoverworld:igloo mvs:snowy_dog_hut"),
    ("ice_castle", "A castle made of ice", "Somebody cut every block of it by hand", "formationsoverworld:ice_castle"),
    ("castle", "A ruined castle", "The walls came down a long time ago", "mvs:castle_ruins mvs:cathedral betterarcheology:mott mvs:sunzi_gate"),
    ("tower", "A lonely tower", "You can see a long way from the top", "mvs:*tower* mbs:*tower* explorify:watchtower/* formationsoverworld:stone_tower formationsoverworld:tower_remnant"),
    ("temple", "A forgotten temple", "Mind the floor. They didn't like visitors", "*:*temple* explorify:badlands_pyramid explorify:desert_shrine betterarcheology:desert_obelisk"),
    ("stone_circle", "A ring of standing stones", "Nobody remembers who put them up", "betterarcheology:stonehenge_grassy mbs:lodestone_circle mvs:stone_pillars mbs:gateway_to_somewhere"),
    ("shrine", "A small shrine", "Somebody still leaves things here", "cnk:shrine formationsoverworld:offering formationsoverworld:small_statue mvs:*statue* mvs:tree_monument mvs:lecturn_garden mvs:ruined_beacon"),
    ("bones", "Old bones", "Dig carefully and you might get the whole animal out", "betterarcheology:fossil_* mbs:bone_remains mvs:snowy_fossil cnk:skull"),
    ("sky_stone", "A stone from the sky", "It came down hard enough to leave a hole", "formationsoverworld:meteor mvs:crystal formationsoverworld:copper_spire"),
    ("portal", "A broken portal", "It went somewhere once", "hopo:portal/*"),
    ("house", "An empty house", "The door's open and nobody's home", "*:*house* *:*hut* mbs:libraray mbs:building_remains formationsoverworld:hobbit_hole formationsoverworld:log_shelter "
     "explorify:dark_forest_settlement mvs:big_oak_tree"),
    ("ruin", "An old ruin", "There's not much standing, but somebody lived here", "*:*ruin* mbs:*arch* mvs:log_ruin"),
]

# What stands for each kind on the Journal's wall: an item of Minecraft's
ICONS = {
    "nether_fortress": "nether_brick_fence", "nether_house": "warped_door", "nether_ruin": "gilded_blackstone", "end_ship": "end_rod",
    "sunken_ship": "oak_boat", "drowned_city": "conduit", "sea_bones": "nautilus_shell", "drowned_ruin": "prismarine_bricks", "drifting_ship": "spruce_boat",
    "raft": "bamboo_raft", "tomb": "chiseled_sandstone", "dungeon": "mossy_cobblestone", "safehouse": "iron_door", "sweet_town": "cookie",
    "forlorn_bridge": "iron_chain", "dead_village": "rotten_flesh", "haunted_house": "cobweb", "graveyard": "wither_rose", "railway": "rail", "well": "water_bucket",
    "fountain": "stone_brick_wall", "cache": "chest", "camp": "campfire", "cart": "chest_minecart", "stall": "emerald", "farm": "wheat", "fizz_hut": "lily_pad",
    "witch_hut": "cauldron", "igloo": "snow_block", "ice_castle": "packed_ice", "castle": "cracked_stone_bricks", "tower": "ladder", "temple": "decorated_pot",
    "stone_circle": "lodestone", "shrine": "candle", "bones": "bone_block", "sky_stone": "amethyst_shard", "portal": "crying_obsidian", "house": "oak_door",
    "ruin": "mossy_stone_bricks",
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


def our_structures():
    """Every structure of ours, by path under its worldgen/structure folder."""
    out, res = set(), os.path.dirname(PACKS)
    for dp, _, names in os.walk(res):
        i = dp.replace(os.sep, "/").find("/data/awaken/worldgen/structure")
        if i < 0 or dp[i:].startswith("/data/awaken/worldgen/structure_set"):
            continue
        sub = dp[i + len("/data/awaken/worldgen/structure"):].strip("/")
        out.update((sub + "/" if sub else "") + n[:-5] for n in names if n.endswith(".json"))
    return sorted(out)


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
    for name, table in (("off", OFF), ("places_only", PLACES_ONLY), ("herds", HERDS), ("herds_large", HERDS_LARGE),
                        ("packs", PACK_HUNTERS), ("levelled", LEVELLED)):
        out[f"{ALWAYS}/data/awaken/tags/entity_type/variety/{name}.json"] = {
            "values": [{"id": f"{mod}:{n}", "required": False} for mod, names in table.items() for n in names.split()]}
    for name in ("off", "places_only"):
        out[f"{ALWAYS}/data/awaken/neoforge/biome_modifier/variety/{name}.json"] = {
            "type": "neoforge:remove_spawns", "biomes": {"type": "neoforge:any"}, "entity_types": f"#awaken:variety/{name}"}
    for name, share in MIST.items():
        out[f"{ALWAYS}/data/awaken/neoforge/biome_modifier/variety/mist_{name}.json"] = {
            "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": NYCTO}],
            "type": "awaken:biome_air", "biomes": f"{NYCTO}:{name}",
            "attributes": {f"minecraft:visual/{a}": {"modifier": "multiply", "argument": round(s, 3)} for a, s in (
                ("fog_end_distance", share), ("sky_fog_end_distance", min(1, share * 2)), ("cloud_fog_end_distance", min(1, share * 2)))}}
    for name, table in HOME.items():
        out[f"{ALWAYS}/data/awaken/tags/block/hearth/{name}.json"] = {
            "values": [{"id": f"{mod}:{n}", "required": False} for mod, names in table.items() for n in names.split()]}
    # Lootr gives every player their own copy of a chest's find; ours are told once (a relic, a left pattern, a lair's hoard)
    out[f"{ALWAYS}/data/lootr/tags/worldgen/structure/blacklist.json"] = {
        "values": [{"id": f"awaken:{s}", "required": False} for s in our_structures()]}
    out[f"{ALWAYS}/data/awaken/variety/places.json"] = {"per_km2": dict(sorted(PER_KM2.items()))}
    out[f"{ALWAYS}/data/awaken/variety/kinds.json"] = {
        "plain": PLAIN, "kinds": [{"id": i, "name": n, "found": f, "icon": "minecraft:" + ICONS[i], "places": p.split()} for i, n, f, p in KINDS]}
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
    ids = [k[0] for k in KINDS]
    errs += [f"kind {i} is written twice" for i in sorted(set(ids)) if ids.count(i) > 1]
    errs += [f"icon for {i}, which is no kind" for i in sorted(set(ICONS) - set(ids))]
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
