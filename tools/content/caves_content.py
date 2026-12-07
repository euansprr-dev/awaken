#!/usr/bin/env python3
"""The Living Deep's data pack (SPEC §42): writes src/main/resources/datapacks/awakened_caves from the tables below.

The region rules mirror dev.awaken.caves.CaveRegion (band, priority, field slot, climate box); the GameTest
caves_region_shares holds the injectors written here to that class. Run from the repo root:
    python3 tools/content/caves_content.py
"""
import json
import os
import sys

ROOT = os.path.join(os.path.dirname(__file__), '..', '..')
PACK = os.path.join(ROOT, 'src/main/resources/datapacks/awakened_caves')
REF = '/Volumes/MEDIA/Awaken/.ref/assets/data/minecraft'

# CaveRegion.Fields: field values at quantiles 0, 0.1 .. 1 per band, and each band's cover
QUANTILES = {
    'shallows': [-9, -0.360, -0.240, -0.151, -0.078, -0.007, 0.064, 0.141, 0.230, 0.349, 9],
    'middle': [-9, -0.354, -0.238, -0.149, -0.070, 0.003, 0.078, 0.156, 0.250, 0.371, 9],
    'deep': [-9, -0.374, -0.256, -0.168, -0.087, -0.018, 0.058, 0.137, 0.231, 0.364, 9],
}
COVER = {'shallows': 0.66, 'middle': 0.66, 'deep': 0.5}
MIN_DEPTH, SHALLOWS_TO, MAX_Y = 0.16, 0.34, 59


def box(humidity=None, temperature=None, continentalness=None, erosion=None):
    """A climate box (CaveRegion.Box) as Lithostitched parameters: each axis (lo, hi), None for open."""
    out = {}
    for k, v in (('humidity', humidity), ('temperature', temperature), ('continentalness', continentalness), ('erosion', erosion)):
        if v is None: continue
        r = {}
        if v[0] is not None: r['min_inclusive'] = v[0]
        if v[1] is not None: r['max_inclusive'] = v[1]
        out[k] = r
    return out


# CaveRegion.Box
ROOTED = box(humidity=(-0.1, None), temperature=(-0.45, 0.55), continentalness=(-0.11, None))
TEMPERATE = box(temperature=(-0.45, 0.2), continentalness=(-0.19, None))
WARM_WET = box(humidity=(-0.1, None), temperature=(0.2, 0.55), continentalness=(-0.19, None))
HIGHLAND = box(continentalness=(-0.11, None), erosion=(None, -0.375))
DRY = box(humidity=(None, -0.1), temperature=(-0.45, 0.55), continentalness=(-0.11, None))
SHORE = box(temperature=(-0.45, 0.55), continentalness=(-0.19, -0.11))
MARSH = box(temperature=(-0.45, 0.55), continentalness=(-0.11, None), erosion=(0.55, None))
FROZEN = box(temperature=(None, -0.45), continentalness=(-0.19, None))
HOT = box(temperature=(0.55, None), continentalness=(-0.19, None))
WARM_DRY = box(humidity=(None, -0.1), temperature=(0.2, 0.55), continentalness=(-0.19, None))
LAND = box(continentalness=(-0.19, None))

# id: band, priority, slot (quantiles of the cover), land (any of these boxes), archetype, water colour, music, the cave air
# (the biome's fog colour: delve's Depths draws the air in close underground and leans it this way, SPEC §42.7)
REGIONS = {
    'rootways': dict(name='The Rootways', band='shallows', priority=-10, slot=(0, 1), boxes=[ROOTED],
                     archetype='lush_caves', water='#3b6f62', music='minecraft:music.overworld.lush_caves', air='#6f9a84',
                     words='where the forest\'s roots come down'),
    'ochre_deep': dict(name='The Ochre Deep', band='middle', priority=-10, slot=(0, 1), boxes=[TEMPERATE, WARM_WET],
                       archetype='dripstone_caves', water='#a8622c', music='minecraft:music.overworld.dripstone_caves', air='#c08050',
                       words='iron country'),
    # P3 (SPEC §42.8): each joins the pack (injected) once its shape and kit are in
    'pale_halls': dict(name='The Pale Halls', band='shallows', priority=-9, slot=(0, 1), boxes=[DRY, SHORE],
                       archetype='dripstone_caves', water='#6f9fae', music='minecraft:music.overworld.dripstone_caves', air='#b9b4a0',
                       words='limestone halls under the open country'),
    'windcleft': dict(name='The Windcleft', band='middle', priority=-13, slot=(0, 1), boxes=[HIGHLAND],
                      archetype='dripstone_caves', water='#4a6072', music='minecraft:music.overworld.dripstone_caves', air='#7c8896',
                      words='where the mountains split open'),
    'drowned_galleries': dict(name='The Drowned Galleries', band='middle', priority=-12, slot=(0, 1), boxes=[SHORE, MARSH],
                              archetype='lush_caves', water='#2f6a66', music='minecraft:music.overworld.lush_caves', air='#4f807a',
                              words='flooded caves under the wetlands and the shore'),
    'glimmer_hollows': dict(name='The Glimmer Hollows', band='middle', priority=-11, slot=(0, 1), boxes=[FROZEN, HOT, WARM_DRY],
                            archetype='dripstone_caves', water='#6a8aa8', music='minecraft:music.overworld.dripstone_caves', air='#a99a72',
                            words='crystal caves under the hard lands'),
    'black_vaults': dict(name='The Black Vaults', band='deep', priority=-10, slot=(0, 0.55), boxes=[LAND],
                         archetype='dripstone_caves', water='#3a3232', music='minecraft:music.overworld.deep_dark', air='#3d3636',
                         words='the great halls at the bottom of the world'),
    'violet_deep': dict(name='The Violet Deep', band='deep', priority=-10, slot=(0.55, 1), boxes=[LAND],
                        archetype='dripstone_caves', water='#4a3a6a', music='minecraft:music.overworld.deep_dark', air='#5b4b7c',
                        words='where the Hollows nest'),
}
# the regions in the pack now
INJECTED = {rid: r for rid, r in REGIONS.items() if r.get('injected', True)}
# vanilla tags that list its cave biomes, so a structure starting underground (mineshafts, trial chambers, ruined
# portals) or a stronghold ring still finds a region biome good
STRUCTURE_TAGS = ['has_structure/mineshaft', 'has_structure/trial_chambers', 'has_structure/ruined_portal_standard',
                  'stronghold_biased_to']

CAVE_BIOMES = {'minecraft:deep_dark', 'minecraft:dripstone_caves', 'minecraft:lush_caves', 'minecraft:sulfur_caves'}


def value(band, q):
    table = QUANTILES[band]
    t = min(max(q * COVER[band], 0), 1) * 10
    i = min(9, int(t))
    return round(table[i] + (table[i + 1] - table[i]) * (t - i), 4)


def write(rel, data):
    import sys as _sys; _sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../loot'))
    from loot_grammar import loot26; data = loot26(rel, data)  # loot tables in the 26.3 grammar (SPEC §73.1)
    path = os.path.join(PACK, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        json.dump(data, f, indent=2)
        f.write('\n')


def expand(tag):
    d = json.load(open(f'{REF}/tags/worldgen/biome/{tag}.json'))
    out = []
    for v in d['values']:
        v = v if isinstance(v, str) else v['id']
        out += expand(v[1:].split(':')[1]) if v.startswith('#') else [v]
    return out


def biome(rid, r):
    """A cave biome from vanilla's dripstone caves: the same ores, lakes, rooms, springs and carvers, none of the
    dripstone or the surface plants (a cave biome never reaches the surface), the region's water and music."""
    d = json.load(open(f'{REF}/worldgen/biome/dripstone_caves.json'))
    drop = {'minecraft:large_dripstone', 'minecraft:dripstone_cluster', 'minecraft:pointed_dripstone',
            'minecraft:patch_tall_grass_2', 'minecraft:trees_plains', 'minecraft:flower_plains', 'minecraft:patch_grass_plain',
            'minecraft:brown_mushroom_normal', 'minecraft:red_mushroom_normal', 'minecraft:patch_pumpkin'}
    d['features'] = [[f for f in step if f not in drop] for step in d['features']]
    d['effects'] = {'water_color': r['water']}
    d['attributes']['minecraft:audio/background_music'] = {'default': {'max_delay': 24000, 'min_delay': 12000, 'sound': r['music']}}
    d['attributes']['minecraft:visual/fog_color'] = r['air']
    return d


# ---- the skin (SPEC §42.4): its blocks' assets, loot, tags and lang, and the feature that lays it -------------------------
RES = os.path.join(ROOT, 'src/main/resources')
MERGE = os.path.join(ROOT, 'src/main/merge/caves')
SKIN_ROCKS = ('stone', 'deepslate', 'tuff', 'rootstone', 'ochre', 'limestone', 'slate', 'siltstone', 'glimmer', 'basalt', 'seepstone')
NICE = {'glimmer': 'Glimmerstone'}
# the regions' own rock (P2 two, P3 six), and their ore twins: (block, the vanilla ore it stands in for, its tags, the tool it needs)
REGION_ROCKS = {'rootstone': 'Rootstone', 'ochre_stone': 'Ochre Stone', 'limestone': 'Limestone', 'banded_slate': 'Banded Slate',
                'siltstone': 'Siltstone', 'glimmerstone': 'Glimmerstone', 'column_basalt': 'Column Basalt', 'seepstone': 'Seepstone'}
TWINS = {'rootstone_coal_ore': ('coal_ore', 'Rootstone Coal Ore', 'coal', None),
         'rootstone_copper_ore': ('copper_ore', 'Rootstone Copper Ore', 'copper', 'stone'),
         'ochre_iron_ore': ('iron_ore', 'Ochre Iron Ore', 'iron', 'stone'),
         'limestone_iron_ore': ('iron_ore', 'Limestone Iron Ore', 'iron', 'stone'),
         'banded_slate_gold_ore': ('gold_ore', 'Banded Slate Gold Ore', 'gold', 'iron'),
         'siltstone_lapis_ore': ('lapis_ore', 'Siltstone Lapis Ore', 'lapis', 'stone'),
         'siltstone_copper_ore': ('copper_ore', 'Siltstone Copper Ore', 'copper', 'stone'),
         'glimmerstone_redstone_ore': ('redstone_ore', 'Glimmerstone Redstone Ore', 'redstone', 'iron'),
         'column_basalt_diamond_ore': ('deepslate_diamond_ore', 'Column Basalt Diamond Ore', 'diamond', 'iron')}
OVERLAYS = {'cave_lichen_shallows': ('lichen_shallows', 'Grey-Green Cave Lichen'), 'cave_lichen_middle': ('lichen_middle', 'Gold Cave Lichen'),
            'cave_lichen_deep': ('lichen_deep', 'Blue Cave Lichen'), 'mineral_crust': ('mineral_crust', 'Mineral Crust'),
            'wet_streaks': ('wet_streaks', 'Wet Streaks'), 'rust_crust': ('rust_crust', 'Rust Crust'),
            'rust_flowstone': ('rust_flowstone', 'Rust Flowstone'), 'ember_lichen': ('ember_lichen', 'Ember Lichen'),
            'rime': ('rime', 'Rime'), 'glow_algae': ('glow_algae', 'Glow Algae')}
# the six P3 regions' dressing (SPEC §42.8): name, and how it's mined
DRIFTS = {'rimstone': ('Rimstone', 'pickaxe'), 'silt': ('Silt', 'shovel'), 'ash': ('Ash', 'shovel')}
BITS = {'cave_pearls': 'Cave Pearls', 'shed_chitin': 'Shed Chitin', 'root_amber': 'Root Amber'}
CRYSTALS = {'amber_crystal': 'Amber Crystal', 'glacial_crystal': 'Glacial Crystal'}
# the other modules' natural rock and ground, for the motion tag (SPEC §42.8)
OTHERS_ROCK = ('frostspar', 'sunshard', 'fused_glass', 'scorched_glass', 'faultstone', 'fault_seam', 'riven_shale', 'salt_lick',
               'wallow', 'deepglass')


def put(root, rel, data):
    import sys as _sys; _sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../loot'))
    from loot_grammar import loot26; data = loot26(rel, data)  # loot tables in the 26.3 grammar (SPEC §73.1)
    path = os.path.join(root, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f:
        json.dump(data, f, indent=2)
        f.write('\n')


def turns(model, **extra):
    return [{'model': model, 'y': y, **extra} if y else {'model': model, **extra} for y in (0, 90, 180, 270)]


def self_loot(bid, condition=None):
    entry = {'type': 'minecraft:item', 'name': f'awaken:{bid}'}
    if condition:
        entry['conditions'] = [condition]
    return {'type': 'minecraft:block', 'random_sequence': f'awaken:blocks/{bid}',
            'pools': [{'rolls': 1, 'entries': [entry], 'conditions': [{'condition': 'minecraft:survives_explosion'}]}]}


def skin():
    sys.path.insert(0, os.path.join(ROOT, 'tools/art/specs'))
    sys.path.insert(0, os.path.join(ROOT, 'tools/art'))
    import deep_skin
    import deep_skin_growth as growth
    models = deep_skin.model_dict()
    models.update(growth.model_dict())
    A = 'assets/awaken'
    old = os.path.join(RES, A, 'models/block/caves')
    for f in os.listdir(old) if os.path.isdir(old) else []:
        os.remove(os.path.join(old, f))
    for name, m in models.items():
        put(RES, f'{A}/models/block/caves/{name}.json', m)
    lang, pickaxe = {}, []
    facing = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
    for rock in SKIN_ROCKS:
        nice = NICE.get(rock, rock.capitalize())
        bid = f'{rock}_rubble'
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {
            f'facing={f},variant={v}': {'model': f'awaken:block/caves/{rock}_rubble_{v}', **({'y': y} if y else {})}
            for f, y in facing.items() for v in range(3)}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{rock}_rubble_0'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = f'{nice} Rubble'
        pickaxe.append(f'awaken:{bid}')
        bid = f'{rock}_pebbles'
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {f'variant={v}': turns(f'awaken:block/caves/{rock}_pebbles_{v}') for v in range(3)}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{rock}_pebbles_2'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = f'{nice} Pebbles'
        bid = f'pointed_{rock}'
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {
            f'thickness={t},vertical_direction={d}': turns(f'awaken:block/caves/{rock}_formation_{d}_{t}')
            for d in ('up', 'down') for t in ('tip', 'frustum', 'middle', 'base')}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{rock}_formation_up_frustum'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = f'Pointed {nice}'
        pickaxe.append(f'awaken:{bid}')
    for bid, (model, nice) in OVERLAYS.items():
        parts = []
        for face, rot in (('north', {}), ('east', {'y': 90}), ('south', {'y': 180}), ('west', {'y': 270}), ('up', {'x': 270}), ('down', {'x': 90})):
            # several cuts where the spec draws them: a part picks one by the block's position, so no two neighbours need match
            cuts = growth.OVERLAY_CUTS.get(model)
            names = [f'{model}_{v}' for v in range(cuts)] if cuts else [model]
            apply = [{'model': f'awaken:block/caves/{n}', **rot, **({'uvlock': True} if rot else {})} for n in names]
            parts.append({'when': {face: 'true'}, 'apply': apply if len(apply) > 1 else apply[0]})
        put(RES, f'{A}/blockstates/{bid}.json', {'multipart': parts})
        put(RES, f'{A}/models/item/caves/{model}.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'awaken:block/caves/{model}'}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:item/caves/{model}'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid, {'condition': 'minecraft:match_tool', 'predicate': {'items': 'minecraft:shears'}}))
        lang[f'block.awaken.{bid}'] = nice
    # the game's sculk vein in our own cuts (SPEC §42.10): each face picks a cut by position; a state with no faces draws all six, as the game's does
    veins = []
    none = {f: 'false' for f in ('north', 'east', 'south', 'west', 'up', 'down')}
    for face, rot in (('north', {}), ('east', {'y': 90}), ('south', {'y': 180}), ('west', {'y': 270}), ('up', {'x': 270}), ('down', {'x': 90})):
        apply = [{'model': f'awaken:block/caves/sculk_vein_{v}', **rot, **({'uvlock': True} if rot else {})} for v in range(growth.OVERLAY_CUTS['sculk_vein'])]
        veins.append({'when': {face: 'true'}, 'apply': apply})
        veins.append({'when': none, 'apply': apply})
    put(RES, 'assets/minecraft/blockstates/sculk_vein.json', {'multipart': veins})
    # the Ochre Deep's grown walls (SPEC §42.10): a run of connected tiles in several cuts, blooms laid over them; drapes in folds
    vine = []
    for f, y in facing.items():
        rot = {'y': y} if y else {}
        for mask in range(16):
            when = {'facing': f, 'up': str(bool(mask & growth.U)).lower(), 'down': str(bool(mask & growth.D)).lower(),
                    'left': str(bool(mask & growth.L)).lower(), 'right': str(bool(mask & growth.R)).lower()}
            vine.append({'when': when, 'apply': [{'model': f'awaken:block/caves/ember_vine_{m}_{v}', **rot} for m, v in growth.TILES if m == mask]})
        vine.append({'when': {'facing': f, 'bloom': 'true'}, 'apply': [{'model': f'awaken:block/caves/ember_bloom_{v}', **rot} for v in range(3)]})
    put(RES, f'{A}/blockstates/ember_vine.json', {'multipart': vine})
    put(RES, f'{A}/blockstates/rust_drape.json', {'variants': {
        f'facing={f},tip={str(tip).lower()}': [{'model': f"awaken:block/caves/rust_drape{'_tip' if tip else ''}_{v}", **({'y': y} if y else {})} for v in range(growth.DRAPE_CUTS)]
        for f, y in facing.items() for tip in (False, True)}})
    sheared = {'condition': 'minecraft:match_tool', 'predicate': {'items': 'minecraft:shears'}}
    for bid, nice, icon in (('ember_vine', 'Ember Vine', 'ember_vine_icon'), ('rust_drape', 'Rust Drape', 'rust_drape_tip_0')):
        put(RES, f'{A}/models/item/caves/{bid}.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'awaken:block/caves/{icon}'}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:item/caves/{bid}'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid, sheared))
        lang[f'block.awaken.{bid}'] = nice
    # lichen cut from caves generated before the vine (and any you still have) can still be grown on
    put(RES, 'data/awaken/recipe/ember_vine.json', {'type': 'minecraft:crafting_shapeless', 'category': 'misc',
                                                    'ingredients': ['awaken:ember_lichen', 'awaken:ember_lichen'], 'result': {'count': 1, 'id': 'awaken:ember_vine'}})
    put(RES, f'{A}/blockstates/cave_puddle.json', {'variants': {'': turns('awaken:block/caves/puddle')}})
    put(RES, f'{A}/models/item/caves/puddle.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/puddle'}})
    put(RES, f'{A}/items/cave_puddle.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/puddle',
                                                       'tints': [{'type': 'minecraft:constant', 'value': -12618012}]}})
    put(RES, 'data/awaken/loot_table/blocks/cave_puddle.json', {'type': 'minecraft:block', 'random_sequence': 'awaken:blocks/cave_puddle', 'pools': []})
    lang['block.awaken.cave_puddle'] = 'Puddle'
    put(RES, f'{A}/blockstates/dusty_web.json', {'variants': {'': {'model': 'awaken:block/caves/dusty_web'}}})
    put(RES, f'{A}/models/item/caves/dusty_web.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/dusty_web'}})
    put(RES, f'{A}/items/dusty_web.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/dusty_web'}})
    put(RES, 'data/awaken/loot_table/blocks/dusty_web.json', {'type': 'minecraft:block', 'random_sequence': 'awaken:blocks/dusty_web', 'pools': [
        {'rolls': 1, 'entries': [{'type': 'minecraft:alternatives', 'children': [
            {'type': 'minecraft:item', 'name': 'awaken:dusty_web', 'condition': {'type': 'minecraft:any_of', 'terms': ['minecraft:tool/can_shear', 'minecraft:tool/can_silk_touch']}},
            {'type': 'minecraft:item', 'name': 'minecraft:string', 'condition': {'type': 'minecraft:survives_explosion'}}]}]}]})
    lang['block.awaken.dusty_web'] = 'Dusty Web'
    # the regions' rock and ores (P2): plain cubes that drop themselves; the twins drop what their vanilla ore drops
    for bid, nice in REGION_ROCKS.items():
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {'': {'model': f'awaken:block/caves/{bid}'}}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{bid}'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = nice
        pickaxe.append(f'awaken:{bid}')
    for bid, (ore, nice, kind, tool) in TWINS.items():
        # the redstone twin glows when touched, as its ore does (the same model lit or not)
        states = {f'lit={v}': {'model': f'awaken:block/caves/{bid}'} for v in ('false', 'true')} if kind == 'redstone' else {'': {'model': f'awaken:block/caves/{bid}'}}
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': states})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{bid}'}})
        loot = json.load(open(os.path.join(REF, f'loot_table/blocks/{ore}.json')))
        loot['random_sequence'] = f'awaken:blocks/{bid}'
        silk = loot['pools'][0]['entries'][0]['children'][0]
        assert silk['name'] == f'minecraft:{ore}'
        silk['name'] = f'awaken:{bid}'
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', loot)
        lang[f'block.awaken.{bid}'] = nice
        pickaxe.append(f'awaken:{bid}')
        for kind_tag in ('block', 'item'):
            put(MERGE, f'data/minecraft/tags/{kind_tag}/{kind}_ores.json', {'replace': False, 'values': [f'awaken:{b}' for b, t in TWINS.items() if t[2] == kind]})
    for tool in ('stone', 'iron'):
        put(MERGE, f'data/minecraft/tags/block/needs_{tool}_tool.json', {'replace': False, 'values': [f'awaken:{b}' for b, t in TWINS.items() if t[3] == tool]})
    put(MERGE, 'data/minecraft/tags/block/base_stone_overworld.json', {'replace': False, 'values': [f'awaken:{b}' for b in REGION_ROCKS]})
    # 26.3 reads motion (heightmaps, suffocation, rain) from tags: the caves' rock and the pieces you can stand on, and the
    # other modules' natural rock and ground the caves meet (P3: their logs, planks, dirt and slabs are in through vanilla's tags)
    put(MERGE, 'data/minecraft/tags/block/blocks_motion_no_leaves.json', {'replace': False, 'values':
        [f'awaken:{b}' for b in REGION_ROCKS] + [f'awaken:{r}_rubble' for r in SKIN_ROCKS] + [f'awaken:pointed_{r}' for r in SKIN_ROCKS]
        + [f'awaken:{b}' for b in DRIFTS] + ['awaken:driftwood'] + [f'awaken:{b}' for b in OTHERS_ROCK]})
    for t in ('stone_tool_materials', 'stone_crafting_materials'):
        put(MERGE, f'data/minecraft/tags/item/{t}.json', {'replace': False, 'values': [f'awaken:{b}' for b in REGION_ROCKS]})
    # the Rootways' growth: glowcaps on the floor, root curtains from the roof
    put(RES, f'{A}/blockstates/glowcap.json', {'variants': {f'variant={v}': {'model': f'awaken:block/caves/glowcap_{v}'} for v in range(3)}})
    put(RES, f'{A}/models/item/caves/glowcap.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/glowcap_1'}})
    put(RES, f'{A}/items/glowcap.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/glowcap'}})
    put(RES, 'data/awaken/loot_table/blocks/glowcap.json', self_loot('glowcap'))
    lang['block.awaken.glowcap'] = 'Glowcap'
    put(RES, f'{A}/blockstates/root_curtain.json', {'variants': {'tip=false': turns('awaken:block/caves/root_curtain'),
                                                                  'tip=true': turns('awaken:block/caves/root_curtain_tip')}})
    put(RES, f'{A}/models/item/caves/root_curtain.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/root_curtain_tip'}})
    put(RES, f'{A}/items/root_curtain.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/root_curtain'}})
    put(RES, 'data/awaken/loot_table/blocks/root_curtain.json', self_loot('root_curtain', {'condition': 'minecraft:match_tool', 'predicate': {'items': 'minecraft:shears'}}))
    lang['block.awaken.root_curtain'] = 'Root Curtain'
    # the six P3 regions' dressing (SPEC §42.8)
    shovel, axe = [], []
    for bid, (nice, tool) in DRIFTS.items():
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {f'variant={v}': turns(f'awaken:block/caves/{bid}_{v}') for v in range(3)}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{bid}_0'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = nice
        (pickaxe if tool == 'pickaxe' else shovel).append(f'awaken:{bid}')
    for bid, nice in BITS.items():
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {f'variant={v}': turns(f'awaken:block/caves/{bid}_{v}') for v in range(3)}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:block/caves/{bid}_2'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = nice
    cluster = {'up': {}, 'down': {'x': 180}, 'north': {'x': 90}, 'south': {'x': 90, 'y': 180}, 'east': {'x': 90, 'y': 90}, 'west': {'x': 90, 'y': 270}}
    for bid, nice in CRYSTALS.items():
        put(RES, f'{A}/blockstates/{bid}.json', {'variants': {f'facing={f},waterlogged={w}': {'model': f'awaken:block/caves/{bid}', **rot}
                                                              for f, rot in cluster.items() for w in ('false', 'true')}})
        put(RES, f'{A}/models/item/caves/{bid}.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'awaken:block/caves/{bid}'}})
        put(RES, f'{A}/items/{bid}.json', {'model': {'type': 'minecraft:model', 'model': f'awaken:item/caves/{bid}'}})
        put(RES, f'data/awaken/loot_table/blocks/{bid}.json', self_loot(bid))
        lang[f'block.awaken.{bid}'] = nice
        pickaxe.append(f'awaken:{bid}')
    put(RES, f'{A}/blockstates/old_rope.json', {'variants': {'tip=false': turns('awaken:block/caves/old_rope'), 'tip=true': turns('awaken:block/caves/old_rope_tip')}})
    put(RES, f'{A}/models/item/caves/old_rope.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/old_rope_tip'}})
    put(RES, f'{A}/items/old_rope.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/old_rope'}})
    put(RES, 'data/awaken/loot_table/blocks/old_rope.json', self_loot('old_rope'))
    lang['block.awaken.old_rope'] = 'Old Rope'
    put(RES, f'{A}/blockstates/driftwood.json', {'variants': {'axis=x': {'model': 'awaken:block/caves/driftwood', 'y': 90},
                                                               'axis=z': {'model': 'awaken:block/caves/driftwood'}}})
    put(RES, f'{A}/items/driftwood.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:block/caves/driftwood'}})
    put(RES, 'data/awaken/loot_table/blocks/driftwood.json', self_loot('driftwood'))
    lang['block.awaken.driftwood'] = 'Driftwood'
    axe.append('awaken:driftwood')
    put(RES, f'{A}/blockstates/cave_weed.json', {'variants': {'': {'model': 'awaken:block/caves/cave_weed'}}})
    put(RES, f'{A}/models/item/caves/cave_weed.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/cave_weed'}})
    put(RES, f'{A}/items/cave_weed.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/cave_weed'}})
    put(RES, 'data/awaken/loot_table/blocks/cave_weed.json', self_loot('cave_weed', {'condition': 'minecraft:match_tool', 'predicate': {'items': 'minecraft:shears'}}))
    lang['block.awaken.cave_weed'] = 'Cave Weed'
    put(RES, f'{A}/blockstates/violet_growth.json', {'variants': {f'variant={v}': {'model': f'awaken:block/caves/violet_growth_{v}'} for v in range(3)}})
    put(RES, f'{A}/models/item/caves/violet_growth.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'awaken:block/caves/violet_growth_1'}})
    put(RES, f'{A}/items/violet_growth.json', {'model': {'type': 'minecraft:model', 'model': 'awaken:item/caves/violet_growth'}})
    put(RES, 'data/awaken/loot_table/blocks/violet_growth.json', self_loot('violet_growth'))
    lang['block.awaken.violet_growth'] = 'Violet Growth'
    put(MERGE, 'data/minecraft/tags/block/mineable/shovel.json', {'replace': False, 'values': shovel})
    put(MERGE, 'data/minecraft/tags/block/mineable/axe.json', {'replace': False, 'values': axe})
    put(MERGE, 'data/minecraft/tags/block/climbable.json', {'replace': False, 'values': ['awaken:old_rope']})
    for p, n in (('cave_drip', 4), ('cave_splash', 4), ('cave_spore', 3), ('cave_pollen', 3), ('cave_warm_dust', 2)):
        put(RES, f'{A}/particles/{p}.json', {'textures': [f'awaken:caves/{p[5:]}_{i}' for i in range(n)]})
    put(RES, f'{A}/particles/cave_ember.json', {'textures': ['awaken:caves/ash_0']})          # the ash sprite that still glows
    put(MERGE, 'data/minecraft/tags/block/mineable/pickaxe.json', {'replace': False, 'values': pickaxe})
    put(MERGE, 'data/minecraft/tags/block/mineable/hoe.json', {'replace': False, 'values': [f'awaken:{b}' for b in OVERLAYS] + ['awaken:ember_vine', 'awaken:rust_drape']})
    put(MERGE, 'data/minecraft/tags/block/sword_efficient.json', {'replace': False, 'values': ['awaken:dusty_web', 'awaken:glowcap', 'awaken:root_curtain',
                                                                                             'awaken:violet_growth', 'awaken:old_rope']})
    for rid, r in REGIONS.items():
        lang[f'biome.awaken.{rid}'] = r['name']
        lang[f'caves.region.awaken.{rid}'] = r['words']
    lang_path = os.path.join(MERGE, f'{A}/lang/en_us.json')
    have = json.load(open(lang_path)) if os.path.exists(lang_path) else {}
    have.update(lang)
    put(MERGE, f'{A}/lang/en_us.json', dict(sorted(have.items())))
    # the feature, last of all in every overworld biome (the region biomes are in is_overworld)
    write('data/awaken/worldgen/feature/caves/skin.json', {'type': 'awaken:cave_skin'})
    write('data/awaken/worldgen/placed_feature/caves/skin.json', {'feature': 'awaken:caves/skin', 'placement': []})
    write('data/awaken/neoforge/biome_modifier/caves/skin.json', {'type': 'neoforge:add_features', 'biomes': '#minecraft:is_overworld',
                                                                  'features': 'awaken:caves/skin', 'step': 'top_layer_modification'})


def main():
    skin()
    write('pack.mcmeta', {'features': {'enabled': ['awaken:awakened_caves']},
                          'pack': {'description': 'Awakened Caves: the Living Deep, cave regions with their own shapes, rock and life (new worlds only)',
                                   'max_format': 121, 'min_format': 121}})
    # the bands' region fields (about 500 blocks) and the shapes' noises
    for band in ('shallows', 'middle', 'deep'):
        write(f'data/awaken/worldgen/noise/caves/{band}.json',
              {'amplitude_modifiers': [1.0, 0.5], 'base_amplitude': 1.0, 'base_octave': -9, 'octave_count': 2})
        write(f'data/awaken/worldgen/density_function/caves/{band}.json',
              {'type': 'minecraft:cache', 'input': {'type': 'minecraft:noise', 'noise': f'awaken:caves/{band}',
                                                    'shift_x': 'minecraft:shift_x', 'shift_z': 'minecraft:shift_z',
                                                    'xz_scale': 1.0, 'y_scale': 0.0}})
    for n, octave in (('shape_a', -7), ('shape_b', -7), ('shape_flat', -8)):
        write(f'data/awaken/worldgen/noise/caves/{n}.json',
              {'amplitude_modifiers': [1.0, 0.4], 'base_amplitude': 1.0, 'base_octave': octave, 'octave_count': 2})
    write('data/awaken/worldgen/density_function/caves/y.json',
          {'type': 'minecraft:gradient', 'axis': 'y', 'from_coordinate': -64, 'to_coordinate': 320, 'from_value': -64.0, 'to_value': 320.0})

    # the hosts: every vanilla overworld biome but the vanilla cave biomes (the deep dark keeps its ancient cities)
    hosts = sorted(set(expand('is_overworld')) - CAVE_BIOMES)
    write('data/awaken/tags/worldgen/biome/caves/hosts.json', {'replace': False, 'values': hosts})
    write('data/awaken/tags/worldgen/biome/caves/regions.json', {'replace': False, 'values': [f'awaken:{r}' for r in INJECTED]})
    # in the overworld (lodes, Deepglass, lamps, ore thinning and the Hollows reach them), not #c:is_underground
    write('data/minecraft/tags/worldgen/biome/is_overworld.json', {'replace': False, 'values': [f'awaken:{r}' for r in INJECTED]})
    # the cave sound family, with the vanilla cave biomes (every overworld biome is in exactly one)
    write('data/awaken/tags/worldgen/biome/soundscape/hollows.json', {'replace': False, 'values': [f'awaken:{r}' for r in INJECTED]})
    for tag in STRUCTURE_TAGS:
        write(f'data/minecraft/tags/worldgen/biome/{tag}.json', {'replace': False, 'values': [f'awaken:{r}' for r in INJECTED]})
    by_arch = {}
    for rid, r in INJECTED.items():
        by_arch.setdefault(r['archetype'], []).append(f'awaken:{rid}')
    for arch, ids in by_arch.items():
        write(f'data/awaken/tags/worldgen/biome/archetype/{arch}.json', {'replace': False, 'values': ids})

    old = os.path.join(PACK, 'data/awaken/lithostitched/biome_injector/caves')
    for f in os.listdir(old) if os.path.isdir(old) else []:
        os.remove(os.path.join(old, f))
    for rid, r in INJECTED.items():
        band = r['band']
        params = {}
        if band == 'deep':
            params['awaken:caves/y'] = {'max_inclusive': -0.5}
            params['depth'] = {'min_inclusive': MIN_DEPTH}
        else:
            params['awaken:caves/y'] = {'min_inclusive': 0.0, 'max_inclusive': float(MAX_Y)}
            # the Shallows end just short of SHALLOWS_TO: the Middle starts there (CaveRegion.Band.at)
            params['depth'] = {'min_inclusive': MIN_DEPTH, 'max_inclusive': round(SHALLOWS_TO - 0.0001, 4)} if band == 'shallows' else {'min_inclusive': SHALLOWS_TO}
        lo, hi = r['slot']
        field = {}
        if lo > 0: field['min_inclusive'] = value(band, lo)
        field['max_inclusive'] = value(band, hi)
        params[f'awaken:caves/{band}'] = field
        # one injector per box of land (Lithostitched tries them in turn; the first that holds wins)
        for i, b in enumerate(r['boxes']):
            name = rid if len(r['boxes']) == 1 else f'{rid}_{i + 1}'
            write(f'data/awaken/lithostitched/biome_injector/caves/{name}.json',
                  {'type': 'lithostitched:replace_partially', 'dimension': 'minecraft:overworld', 'priority': r['priority'],
                   'targets': '#awaken:caves/hosts', 'replacement': f'awaken:{rid}', 'parameters': {**params, **b}})
        write(f'data/awaken/worldgen/biome/{rid}.json', biome(rid, r))

    # the shapes, in Tectonic's caves (inside its depth seal and interpolation) or, without Tectonic, vanilla's entrances
    shape = {'type': 'awaken:cave_shape', 'input': {'type': 'lithostitched:wrapped_marker'},
             'depth': 'minecraft:overworld/depth', 'shallows': 'awaken:caves/shallows', 'middle': 'awaken:caves/middle',
             'deep': 'awaken:caves/deep', 'humidity': 'minecraft:overworld/vegetation', 'temperature': 'minecraft:overworld/temperature',
             'continents': 'minecraft:overworld/continents', 'erosion': 'minecraft:overworld/erosion',
             'noise_a': 'awaken:caves/shape_a', 'noise_b': 'awaken:caves/shape_b', 'flat': 'awaken:caves/shape_flat'}
    tectonic = {'type': 'neoforge:mod_loaded', 'modid': 'tectonic'}
    write('data/awaken/lithostitched/worldgen_modifier/caves/shape_tectonic.json',
          {'neoforge:conditions': [tectonic], 'type': 'lithostitched:wrap_density_function',
           'target_function': 'tectonic:caves', 'wrapper_function': shape})
    write('data/awaken/lithostitched/worldgen_modifier/caves/shape_vanilla.json',
          {'neoforge:conditions': [{'type': 'neoforge:not', 'value': tectonic}], 'type': 'lithostitched:wrap_density_function',
           'target_function': 'minecraft:overworld/caves/entrances', 'wrapper_function': shape})
    print('wrote', PACK)


if __name__ == '__main__':
    sys.exit(main())
