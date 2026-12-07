"""The five graded chests and the Fittings (docs/loot/PLAN.md §4.1, SPEC §73.2): Worn, Banded, Gilded, Horned, Crowned.
Each step up the ladder is taller and gains parts, so a chest is known by its outline before its colour: a low grey box
with a latch; two bronze bands and a round lock; an arched lid with gold corners and a lit seam; two horns; a crown of
five tines on its own plinth with a seal shard above. Every part is a box on the texel grid, no bevels.

The body is the block's model. The lid, the lit seam, a horn, a tine and the shard are part models the renderer moves
(`loot/client/GradedChestRenderer`): they are written in the chest's own block space (a horn, a tine and the shard round
the block's centre), so the numbers here and the renderer's hinge and base constants are the same texels.

    python3 tools/art/build_all.py loot_chests        textures
    python3 tools/art/specs/loot_chests.py content    blockstate, models, item models, names, sounds
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
from pixelart import Canvas, hex_rgba, rng_for  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, "../../.."))
RES = os.path.join(ROOT, "src/main/resources")
ASSETS = os.path.join(RES, "assets/awaken")
MERGE = os.path.join(ROOT, "src/main/merge/loot")
GRADES = ("worn", "banded", "gilded", "horned", "crowned")


def pal(*hexes):
    return [hex_rgba(h) for h in hexes]


WOOD = {
    1: pal("#3a322b", "#4a4037", "#5b4f44", "#6d6053", "#7f7163"),
    2: pal("#3a2413", "#4e3219", "#644221", "#7a532b", "#8f6536"),
    3: pal("#2c1210", "#431b16", "#5a261d", "#723225", "#8a4130"),
    4: pal("#16131f", "#201c2c", "#2c263b", "#3a324c", "#4a4060"),
    5: pal("#0e0c0c", "#181414", "#231c1b", "#2f2523", "#3c2f2b"),
}
METAL = {
    1: pal("#2c2f33", "#43474d", "#5d6269", "#7b8188", "#9aa0a6"),
    2: pal("#4a2c14", "#6e431f", "#96602d", "#bd8240", "#dba75c"),
    3: pal("#6b4a0e", "#a07314", "#d19c1f", "#f2c94c", "#ffe58a"),
    4: pal("#1c1a26", "#2d2a3c", "#423e57", "#5b5675", "#787397"),
    5: pal("#7a3d0c", "#b3611a", "#e08a2c", "#ffb454", "#ffd98a"),
}
SEAM = {
    3: pal("#f2c94c", "#ffe58a", "#fff6c8"),
    4: pal("#9a6cf0", "#b98cff", "#e2d1ff"),
    5: pal("#ff6a3c", "#ff8a5c", "#ffd0a8"),
}
BONE = pal("#5a5148", "#857a6c", "#b3a792", "#d9cfb8", "#f2ead6")
STONE = pal("#2a2b30", "#3a3c43", "#4c4f58", "#61656f", "#7a7f8a")
DARK = pal("#060507", "#0c0a0d", "#141116")
SHARD = pal("#ff6a3c", "#ff9d6e", "#ffd9bd", "#ffffff")


# ---- textures --------------------------------------------------------------------------------------------------------

def wood(p, seed):
    """Boards four texels tall that run the chest's whole width: a shadow line under each, and grain in short streaks."""
    rng = rng_for("loot_wood", seed)
    c = Canvas()
    for y in range(16):
        x = 0
        while x < 16:
            run = rng.randint(2, 5)
            r = rng.random()
            k = 3 if r < 0.2 else 1 if r < 0.34 else 2
            for i in range(run):
                if x + i < 16:
                    c.set(x + i, y, p[1 if y % 4 == 3 else k])
            x += run
    return c


def metal(p, seed):
    """Plate: mostly one tone, a few brighter and darker flecks, so a two-texel band still reads as one piece."""
    rng = rng_for("loot_metal", seed)
    c = Canvas()
    for y in range(16):
        for x in range(16):
            r = rng.random()
            c.set(x, y, p[3 if r < 0.09 else 1 if r < 0.15 else 2])
    return c


def flat(p, seed, weights=(0.2, 0.6, 0.2)):
    rng = rng_for("loot_flat", seed)
    c = Canvas()
    for y in range(16):
        for x in range(16):
            r, k = rng.random(), 0
            acc = 0.0
            for i, w in enumerate(weights):
                acc += w
                if r < acc:
                    k = i
                    break
            c.set(x, y, p[min(k, len(p) - 1)])
    return c


def stone(seed):
    rng = rng_for("loot_stone", seed)
    c = Canvas()
    for y in range(16):
        for x in range(16):
            k = 2 + (1 if rng.random() < 0.22 else 0) - (1 if rng.random() < 0.2 else 0)
            if y % 8 == 7 or (x + (y // 8) * 5) % 8 == 0:
                k = 1  # courses and joints
            c.set(x, y, STONE[max(0, min(4, k))])
    return c


def locks():
    """One sheet for the five latches: each grade's cell is 4 wide and 5 tall, at x = 3 * (grade - 1) rounded to cells of 4... see LOCK_CELL."""
    c = Canvas()
    for g in range(1, 6):
        m = METAL[g]
        x0 = LOCK_CELL[g][0]
        w, h = LOCK_CELL[g][2], LOCK_CELL[g][3]
        for y in range(h):
            for x in range(w):
                edge = x in (0, w - 1) or y in (0, h - 1)
                c.set(x0 + x, y, m[3] if (y == 0 or x == 0) and edge else m[1] if edge else m[2])
        if g == 2:
            # the round lock: corners knocked off, a keyhole
            for (x, y) in ((0, 0), (3, 0), (0, 3), (3, 3)):
                c.set(x0 + x, y, WOOD[2][1])
            c.set(x0 + 1, 1, m[4])
            c.set(x0 + 2, 2, DARK[0])
            c.set(x0 + 1, 2, DARK[0])
        else:
            c.set(x0, 0, m[4])
            c.set(x0 + w - 1, h - 2, DARK[0])
            c.set(x0, h - 2, DARK[0])
    return c


# where each grade's latch face sits on the lock sheet: x, y, width, height
LOCK_CELL = {1: (0, 0, 2, 4), 2: (2, 0, 4, 4), 3: (6, 0, 2, 4), 4: (8, 0, 2, 4), 5: (10, 0, 2, 4)}


def fitting(kind):
    """A Fitting in the hand: a pommel, a guard or a grip wrap, in worn bronze with one bright edge."""
    m, w = METAL[2], WOOD[2]
    c = Canvas()
    out = hex_rgba("#07080c")

    def px(x, y, col):
        c.set(x, y, col)

    if kind == "pommel":
        for (x, y) in [(x, y) for x in range(5, 11) for y in range(7, 13)]:
            if (x, y) in ((5, 7), (10, 7), (5, 12), (10, 12)):
                continue
            px(x, y, m[2])
        for x in range(6, 10):
            px(x, 7, m[4])
        for y in range(8, 12):
            px(5, y, m[3])
            px(10, y, m[1])
        for x in range(6, 10):
            px(x, 12, m[0])
        px(7, 9, m[4])
        for y in range(3, 7):
            px(7, y, m[3])
            px(8, y, m[1])
    elif kind == "guard":
        for x in range(2, 14):
            px(x, 7, m[4] if x < 12 else m[3])
            px(x, 8, m[2])
            px(x, 9, m[1] if 3 < x < 12 else m[0])
        for y in (6, 10):
            px(2, y, m[3])
            px(13, y, m[1])
        for y in range(5, 12):
            px(7, y, m[2])
            px(8, y, m[1])
        px(7, 5, m[4])
    else:  # wrap: a coil of leather strap
        for i in range(5):
            y = 3 + i * 2
            for x in range(4, 12):
                px(x, y, w[4] if x < 7 else w[3])
                px(x, y + 1, w[2] if x < 10 else w[1])
        for y in range(3, 13):
            px(3, y, w[1])
            px(12, y, w[0])
        px(12, 13, w[3])
        px(13, 14, w[2])
    # an outline, so it reads on any slot
    base = c.copy()
    for y in range(16):
        for x in range(16):
            if base.get(x, y)[3]:
                continue
            if any(base.get(x + dx, y + dy)[3] for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                c.set(x, y, out)
    return c


# The six Heirlooms (SPEC §73.9; ids as in loot/Heirloom.java). Each is a small old thing drawn by hand on the grid: a
# palette and sixteen rows, a letter a colour. The outline is added after, as for a Fitting.
HEIRLOOMS = {
    # a king's key: three crown points over the bow, a red stone in it, two teeth
    "old_kings_key": ({"h": "#fff0b8", "g": "#e3b657", "d": "#9a7528", "r": "#e2685a", "R": "#a23a35"}, [
        "................",
        "....h..h..g.....",
        "....g..g..d.....",
        "....hggggdd.....",
        "...hg.....gd....",
        "...g..rr...d....",
        "...g..rR...d....",
        "...gg.....dd....",
        "....gggdddd.....",
        ".......gd.......",
        ".......gd.......",
        ".......gdgd.....",
        ".......gd.......",
        ".......gdgdd....",
        ".......gd.......",
        "................"]),
    # a satchel's second strap: its buckle, three punched holes, a cut tip
    "second_strap": ({"t": "#a9744a", "l": "#8a5a34", "b": "#3a2718", "k": "#1a120b", "y": "#e3b657", "h": "#fff0b8"}, [
        "................",
        "..yyyy..........",
        "..yhly..........",
        "..ylbyt.........",
        "..yyyytl........",
        "....tllb........",
        ".....tllb.......",
        "......tlkb......",
        ".......tllb.....",
        "........tlkb....",
        ".........tllb...",
        "..........tlkb..",
        "...........tllb.",
        "............tlb.",
        ".............b..",
        "................"]),
    # an ear trumpet of bell bronze: the narrow end to the ear, the mouth wide and dark
    "bellfounders_ear": ({"h": "#f0c890", "o": "#c98a4b", "d": "#7b4f25", "i": "#3b2a1a", "j": "#2a1d12"}, [
        "................",
        "..........hooo..",
        ".........hoiio..",
        "........hoiiio..",
        ".......hoiijid..",
        "......hoiijjid..",
        ".....hoiijjjid..",
        "...hooiijjjjid..",
        "..hodiijjjjjid..",
        "...ddoiijjjjid..",
        ".....doiijjjid..",
        "......doiijjid..",
        ".......doiijid..",
        "........doiiid..",
        ".........doiid..",
        "..........dddd.."]),
    # an awl: a turned wooden grip, a gold ferrule, a long steel point
    "fitters_awl": ({"w": "#a9744a", "v": "#5e3b20", "u": "#8a5a34", "s": "#dfe5ec", "e": "#7c8794", "y": "#e3b657"}, [
        "................",
        "............wu..",
        "...........wuuv.",
        "..........wuuv..",
        ".........yuuv...",
        "........seyv....",
        ".......se.......",
        "......se........",
        ".....se.........",
        "....se..........",
        "...se...........",
        "..se............",
        ".se.............",
        ".e..............",
        "................",
        "................"]),
    # a stick of chalk, worn at the tip, and the cross it leaves
    "surveyors_chalk": ({"c": "#f1ede2", "e": "#b9b3a4", "x": "#f1ede2", "f": "#d8d2c2"}, [
        "................",
        "................",
        "..........ce....",
        ".........ccfe...",
        "........ccfe....",
        ".......ccfe.....",
        "......ccfe......",
        ".....ccfe.......",
        "....ccfe........",
        "...ccfe.........",
        "...cfe.....x.x..",
        "....ee......x...",
        "...........x.x..",
        "................",
        "................",
        "................"]),
    # an old coin with a square hole, bright on one shoulder and worn dark on the other
    "twice_asked_coin": ({"h": "#fff0b8", "y": "#e3b657", "g": "#c4952f", "d": "#9a7528", "k": "#6d5119"}, [
        "................",
        ".....hhhggg.....",
        "...hhyyyyyygg...",
        "..hyyyyyyyyyyg..",
        "..hyyyyyyyyyyd..",
        ".hyyyyddddyyyyd.",
        ".hyyyyd..kyyyyd.",
        ".hyyyyd..kyyyyd.",
        ".gyyyyd..kyyyyd.",
        ".gyyyykkkkyyyyd.",
        "..gyyyyyyyyyyd..",
        "..gyyyyyyyyydd..",
        "...ggyyyyyydd...",
        ".....gggddd.....",
        "................",
        "................"]),
}


def heirloom(hid):
    """An Heirloom as it rises out of its chest and stands in the Journal."""
    palette, rows = HEIRLOOMS[hid]
    assert len(rows) == 16 and all(len(r) == 16 for r in rows), hid
    c = Canvas()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                c.set(x, y, hex_rgba(palette[ch]))
    edge = hex_rgba("#07080c")
    base = c.copy()
    for y in range(16):
        for x in range(16):
            if base.get(x, y)[3]:
                continue
            if any(base.get(x + dx, y + dy)[3] for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                c.set(x, y, edge)
    return c


def build(out):
    for g in range(1, 6):
        out.block(f"loot_wood_{g}", wood(WOOD[g], g))
        out.block(f"loot_metal_{g}", metal(METAL[g], g))
    for g in (3, 4, 5):
        out.block(f"loot_seam_{g}", flat(SEAM[g], g))
    out.block("loot_bone", metal(BONE, "bone"))
    out.block("loot_stone", stone("plinth"))
    out.block("loot_inside", flat(DARK, "inside"))
    out.block("loot_shard", flat(SHARD, "shard", (0.25, 0.4, 0.25, 0.1)))
    out.block("loot_locks", locks())
    for kind in ("pommel", "guard", "wrap"):
        out.item(f"fitting_{kind}", fitting(kind))
    for hid in HEIRLOOMS:
        out.item(f"heirloom_{hid}", heirloom(hid))


# ---- shapes ----------------------------------------------------------------------------------------------------------
# A box is (from, to, texture key, {face: texture key or (key, uv)} overrides). Boxes never share volume, only faces.

def caps(y0, y1, z0, z1, inner):
    """A lid course with metal ends: left cap, wood, right cap."""
    return [([1, y0, z0], [3, y1, z1], "m", {}), ([3, y0, z0], [13, y1, z1], inner, {}), ([13, y0, z0], [15, y1, z1], "m", {})]


def corners(y0, y1):
    """Metal plates round the four corners of a body set in by one texel."""
    out = []
    for x0, x1, sx0, sx1 in ((1, 4, 1, 2), (12, 15, 14, 15)):
        out += [([x0, y0, 2], [x1, y1, 3], "m", {}), ([x0, y0, 13], [x1, y1, 14], "m", {}),
                ([sx0, y0, 3], [sx1, y1, 5], "m", {}), ([sx0, y0, 11], [sx1, y1, 13], "m", {})]
    return out


def rim(y):
    """The dark lip a lit seam sits round; what shows under an opened lid."""
    return [([2, y, 3], [14, y + 1, 4], "i", {}), ([2, y, 12], [14, y + 1, 13], "i", {}),
            ([2, y, 4], [3, y + 1, 12], "i", {}), ([13, y, 4], [14, y + 1, 12], "i", {})]


def seam(y):
    return [([1, y, 2], [15, y + 1, 3], "s", {}), ([1, y, 13], [15, y + 1, 14], "s", {}),
            ([1, y, 3], [2, y + 1, 13], "s", {}), ([14, y, 3], [15, y + 1, 13], "s", {})]


def latch(g, x0, x1, y0, y1):
    cx, cy, cw, ch = LOCK_CELL[g]
    return ([x0, y0, 1], [x1, y1, 2], "m", {"north": ("l", [cx, cy, cx + cw, cy + ch])})


BODY = {
    # the Worn body sits in by a texel, so its lid overhangs the way a chest's does
    1: [([2, 0, 3], [14, 8, 13], "w", {"up": "i"})],
    2: [([1, 0, 2], [15, 9, 14], "w", {"up": "i"})]
       + [([x, 0, z], [x + 2, 9, z + 1], "m", {}) for x in (3, 11) for z in (1, 14)],
    3: [([2, 0, 3], [14, 9, 13], "w", {"up": "i"})] + corners(0, 9) + rim(9),
    4: [([2, 0, 3], [14, 9, 13], "w", {"up": "i"})] + corners(0, 9) + rim(9),
    5: [([0, 0, 0], [16, 3, 16], "p", {}), ([1, 3, 1], [15, 4, 15], "p", {}),
        ([2, 4, 3], [14, 10, 13], "w", {"up": "i"})] + corners(4, 10) + rim(10),
}
LID = {
    1: [([1, 8, 2], [15, 12, 14], "w", {"down": "i"}), latch(1, 7, 9, 6, 10)],
    2: [([1, 9, 2], [15, 13, 14], "w", {"down": "i"})]
       + [([x, 9, z], [x + 2, 13, z + 1], "m", {}) for x in (3, 11) for z in (1, 14)]
       + [([x, 13, 1], [x + 2, 14, 15], "m", {}) for x in (3, 11)]
       + [latch(2, 6, 10, 7, 11)],
    3: caps(10, 12, 2, 14, "w") + caps(12, 14, 3, 13, "w") + caps(14, 15, 5, 11, "w") + [latch(3, 7, 9, 8, 12)],
    # the Horned lid leaves its ends bare: the horns stand there
    4: caps(10, 12, 2, 14, "w") + caps(12, 14, 3, 13, "w") + [([3, 14, 5], [13, 15, 11], "m", {}), latch(4, 7, 9, 8, 12)],
    # the Crowned lid: a gold ridge, and three steps the tines stand on
    5: caps(11, 13, 2, 14, "w") + caps(13, 15, 3, 13, "w") + [([1, 15, 5], [15, 16, 11], "m", {}),
        ([4, 16, 7], [6, 17, 9], "m", {}), ([10, 16, 7], [12, 17, 9], "m", {}), ([7, 16, 7], [9, 18, 9], "m", {}), latch(5, 7, 9, 9, 13)],
}
SEAMS = {3: seam(9), 4: seam(9), 5: seam(10)}
# round the block's centre (8, 8, 8): the renderer sets each at its base and turns or lifts it
HORN = [([7, 8, 7], [9, 11, 9], "b", {}), ([6, 11, 7], [8, 13, 9], "b", {}), ([5, 13, 7], [7, 15, 9], "b", {}), ([5, 15, 7], [6, 17, 9], "b", {})]
TINE = [([7, 8, 7], [9, 12, 9], "m", {}), ([7, 12, 7], [9, 13, 9], "s", {})]
SHARD_BOXES = [([7, 4, 7], [9, 12, 9], "c", {}), ([6, 6, 7], [7, 10, 9], "c", {}), ([9, 6, 7], [10, 10, 9], "c", {}),
               ([7, 6, 6], [9, 10, 7], "c", {}), ([7, 6, 9], [9, 10, 10], "c", {})]


def _fit(a, b):
    """A span of texels moved back onto the 16-texel tile (parts stand above the block)."""
    w = b - a
    a %= 16
    if a + w > 16:
        a = 16 - w
    return a, a + w


def _uv(face, lo, hi):
    x1, y1, z1 = lo
    x2, y2, z2 = hi
    if face == "north":
        u, v = (16 - x2, 16 - x1), (16 - y2, 16 - y1)
    elif face == "south":
        u, v = (x1, x2), (16 - y2, 16 - y1)
    elif face == "west":
        u, v = (z1, z2), (16 - y2, 16 - y1)
    elif face == "east":
        u, v = (16 - z2, 16 - z1), (16 - y2, 16 - y1)
    elif face == "up":
        u, v = (x1, x2), (z1, z2)
    else:
        u, v = (x1, x2), (16 - z2, 16 - z1)
    u, v = _fit(*u), _fit(*v)
    return [u[0], v[0], u[1], v[1]]


def elements(boxes):
    out = []
    for lo, hi, tex, over in boxes:
        faces = {}
        for f in ("down", "up", "north", "south", "west", "east"):
            o = over.get(f)
            if isinstance(o, tuple):
                faces[f] = {"texture": "#" + o[0], "uv": o[1]}
            else:
                faces[f] = {"texture": "#" + (o or tex), "uv": _uv(f, lo, hi)}
        out.append({"from": lo, "to": hi, "faces": faces})
    return out


def textures(g):
    t = {"particle": f"awaken:block/loot_wood_{g}", "w": f"awaken:block/loot_wood_{g}", "m": f"awaken:block/loot_metal_{g}",
         "i": "awaken:block/loot_inside", "l": "awaken:block/loot_locks", "p": "awaken:block/loot_stone", "b": "awaken:block/loot_bone",
         "c": "awaken:block/loot_shard"}
    if g >= 3:
        t["s"] = f"awaken:block/loot_seam_{g}"
    return t


def used(boxes, tex):
    """Only the textures a model's faces name (an unused '#s' on a Worn chest would be a missing reference)."""
    keys = {"particle"}
    for _, _, k, over in boxes:
        keys.add(k)
        for o in over.values():
            keys.add(o[0] if isinstance(o, tuple) else o)
    return {k: v for k, v in tex.items() if k in keys}


# drawn as an item by the renderer, in the chest's own space: no scale, no turn
PART_DISPLAY = {"fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}


def part(boxes, g):
    return {"parent": "minecraft:block/block", "ambientocclusion": False, "textures": used(boxes, textures(g)), "elements": elements(boxes),
            "display": PART_DISPLAY}


def _write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def _merge(path, data):
    cur = {}
    if os.path.exists(path):
        with open(path) as f:
            cur = json.load(f)
    cur.update(data)
    _write(path, cur)


def java_hash(s):
    h = 0
    for ch in s:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    return h - (1 << 32) if h & 0x80000000 else h


FITTING_KINDS = ("pommel", "guard", "wrap")  # FittingItem.KINDS, in the same order


def content():
    variants = {}
    simple = lambda name: {"model": {"type": "minecraft:model", "model": name}}  # noqa: E731
    for g in range(1, 6):
        _write(os.path.join(ASSETS, f"models/block/loot_chest_{g}.json"),
               {"parent": "minecraft:block/block", "textures": used(BODY[g], textures(g)), "elements": elements(BODY[g])})
        _write(os.path.join(ASSETS, f"models/item/loot_lid_{g}.json"), part(LID[g], g))
        _write(os.path.join(ASSETS, f"items/loot_lid_{g}.json"), simple(f"awaken:item/loot_lid_{g}"))
        if g >= 3:
            _write(os.path.join(ASSETS, f"models/item/loot_seam_{g}.json"), part(SEAMS[g], g))
            _write(os.path.join(ASSETS, f"items/loot_seam_{g}.json"), simple(f"awaken:item/loot_seam_{g}"))
        for i, face in enumerate(("north", "east", "south", "west")):
            v = {"model": f"awaken:block/loot_chest_{g}"}
            if i:
                v["y"] = 90 * i
            variants[f"facing={face},grade={g}"] = v
    _write(os.path.join(ASSETS, "blockstates/graded_chest.json"), {"variants": variants})
    for name, boxes, g in (("loot_horn", HORN, 4), ("loot_tine", TINE, 5), ("loot_shard", SHARD_BOXES, 5)):
        _write(os.path.join(ASSETS, f"models/item/{name}.json"), part(boxes, g))
        _write(os.path.join(ASSETS, f"items/{name}.json"), simple(f"awaken:item/{name}"))
    # the chest in a hand or a list: a Gilded one, whole
    whole = BODY[3] + LID[3] + SEAMS[3]
    _write(os.path.join(ASSETS, "models/item/graded_chest.json"),
           {"parent": "minecraft:block/block", "textures": used(whole, textures(3)), "elements": elements(whole)})
    _write(os.path.join(ASSETS, "items/graded_chest.json"), simple("awaken:item/graded_chest"))

    # a Fitting shows its kind: the same rule as FittingItem.kind, over the Marks the forge knows
    with open(os.path.join(RES, "data/awaken/arms/marks.json")) as f:
        marks = [m["id"] for m in json.load(f)["marks"]]
    by_kind = {k: [] for k in FITTING_KINDS}
    for m in marks:
        by_kind[FITTING_KINDS[java_hash(m) % 3]].append(m)
    for k in FITTING_KINDS:
        _write(os.path.join(ASSETS, f"models/item/fitting_{k}.json"), {"parent": "minecraft:item/generated", "textures": {"layer0": f"awaken:item/fitting_{k}"}})
    _write(os.path.join(ASSETS, "items/fitting.json"), {"model": {
        "type": "minecraft:select", "property": "minecraft:component", "component": "awaken:fitting_mark",
        "cases": [{"when": by_kind[k], "model": {"type": "minecraft:model", "model": f"awaken:item/fitting_{k}"}} for k in FITTING_KINDS if by_kind[k]],
        "fallback": {"type": "minecraft:model", "model": "awaken:item/fitting_pommel"}}})

    # an Heirloom shows which it is, by its id; the bare item (the Journal's emblem) is the Key
    for hid in HEIRLOOMS:
        _write(os.path.join(ASSETS, f"models/item/heirloom_{hid}.json"), {"parent": "minecraft:item/generated", "textures": {"layer0": f"awaken:item/heirloom_{hid}"}})
    _write(os.path.join(ASSETS, "items/heirloom.json"), {"model": {
        "type": "minecraft:select", "property": "minecraft:component", "component": "awaken:heirloom_id",
        "cases": [{"when": hid, "model": {"type": "minecraft:model", "model": f"awaken:item/heirloom_{hid}"}} for hid in HEIRLOOMS],
        "fallback": {"type": "minecraft:model", "model": "awaken:item/heirloom_old_kings_key"}}})

    lang = {
        "block.awaken.graded_chest": "Chest",
        "item.awaken.heirloom": "Heirloom",
        "item.awaken.fitting": "Fitting",
        "item.awaken.fitting.pommel": "%s Pommel",
        "item.awaken.fitting.guard": "%s Guard",
        "item.awaken.fitting.wrap": "%s Grip Wrap",
        "item.awaken.loot_horn": "Chest Horn",
        "item.awaken.loot_tine": "Chest Tine",
        "item.awaken.loot_shard": "Seal Shard",
        "awaken.loot.sealed.vault": "Set its runes right first.",
        "awaken.loot.sealed.fight": "Win this room's fight first.",
        "awaken.loot.sealed.guarded": "Something near still guards it.",
        "awaken.loot.sealed.climb": "It opens to a climb.",
        "awaken.loot.sealed.place": "It opens when this place is finished.",
        "awaken.loot.pockets_full": "Your pockets are full. The rest stays in the chest.",
        "awaken.loot.fitting.how": "At a War Anvil: hold this, and a weapon you forged in your other hand.",
        "awaken.loot.fitting.other_hand": "Hold the weapon you forged in your other hand.",
        "awaken.loot.fitting.not_forged": "The %s was not forged plain. It keeps its own Marks and takes no Fitting.",
        "awaken.loot.fitting.same": "The %s already carries %s.",
        "awaken.loot.fitting.replace": "It carries %s. Use the anvil again to fit %s in its place. The old Mark is lost.",
        "awaken.loot.fitting.fitted": "Fitted. The %s carries %s.",
    }
    words = ("Common", "Uncommon", "Rare", "Epic", "Legendary")
    for i, gid in enumerate(GRADES):
        lang[f"awaken.loot.grade.{gid}"] = gid.capitalize() + " Chest"
        lang[f"awaken.loot.word.{gid}"] = words[i]
        lang[f"item.awaken.loot_lid_{i + 1}"] = gid.capitalize() + " Chest Lid"
        if i >= 2:
            lang[f"item.awaken.loot_seam_{i + 1}"] = gid.capitalize() + " Chest Seam"
    subtitles = {"open": "Chest opens", "sealed": "Sealed chest rattles", "gather": "Light gathers in a chest", "horns": "Chest unlocks",
                 "lid": "Heavy lid lifts", "prize": "A prize rises", "take": "Loot stowed", "hoard": "A hoard rises", "hum": "A chest hums",
                 "fit": "A Fitting is fitted", "hum_far": "A chest hums", "key": "An old key turns", "coin": "A coin is asked"}
    for k, v in subtitles.items():
        lang[f"subtitles.awaken.loot.{k}"] = v
    _merge(os.path.join(MERGE, "assets/awaken/lang/en_us.json"), lang)

    # every sound is one of Minecraft's own recordings, named by its event (the no-synthetic-dings rule)
    def ev(name, volume, pitch):
        return {"name": "minecraft:" + name, "type": "event", "volume": volume, "pitch": pitch}

    sounds = {
        "open": [ev("block.chest.open", 0.8, 0.9)],
        "sealed": [ev("block.chest.locked", 0.9, 0.8)],
        "gather": [ev("block.amethyst_block.resonate", 0.7, 0.6)],
        "horns": [ev("block.copper_trapdoor.open", 0.9, 0.7)],
        "lid": [ev("block.ender_chest.open", 0.8, 0.75)],
        "prize": [ev("block.vault.eject_item", 0.9, 0.85)],
        "take": [ev("item.bundle.insert", 0.7, 0.95)],
        "hoard": [ev("block.vault.activate", 1.0, 0.8)],
        "fit": [ev("block.smithing_table.use", 1.0, 0.85)],
        # the hum of a Horned or Crowned chest: the beacon's own loop, pitched down, heard within eight blocks
        "hum": [{"name": "minecraft:block/beacon/ambient", "volume": 0.3, "pitch": 0.5, "attenuation_distance": 8}],
        # the same hum as the Bellfounder's Ear hears it, from sixteen blocks (SPEC §73.9)
        "hum_far": [{"name": "minecraft:block/beacon/ambient", "volume": 0.3, "pitch": 0.5, "attenuation_distance": 16}],
        # the Old King's Key: the trial key going into its vault; the Coin: a chain's link falling, pitched up to a coin's size
        "key": [ev("block.vault.insert_item", 1.0, 0.8)],
        "coin": [ev("block.chain.fall", 0.9, 1.5)],
    }
    _merge(os.path.join(MERGE, "assets/awaken/sounds.json"),
           {f"loot.{k}": {"subtitle": f"subtitles.awaken.loot.{k}", "sounds": v} for k, v in sounds.items()})
    print(f"loot_chests: content written ({len(marks)} marks: " + ", ".join(f"{len(by_kind[k])} {k}" for k in FITTING_KINDS) + ")")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "content":
        content()
    else:
        print(__doc__)
